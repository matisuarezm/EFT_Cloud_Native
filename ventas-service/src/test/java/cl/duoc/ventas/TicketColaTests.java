package cl.duoc.ventas;

import cl.duoc.ventas.client.EventosClient;
import cl.duoc.ventas.dto.TicketMensaje;
import cl.duoc.ventas.exception.AlmacenamientoException;
import cl.duoc.ventas.model.Compra;
import cl.duoc.ventas.model.Ticket;
import cl.duoc.ventas.repository.CompraRepository;
import cl.duoc.ventas.repository.TicketProcesadoRepository;
import cl.duoc.ventas.repository.TicketRepository;
import cl.duoc.ventas.service.AlmacenamientoS3Service;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Envelope;
import com.rabbitmq.client.GetResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.QueueInformation;
import org.springframework.amqp.rabbit.core.ChannelCallback;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.util.FileSystemUtils;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Semana 8: pruebas de las dos colas de tickets (RabbitMQ y S3 simulados con Mockito).
 *   - las operaciones exitosas de tickets envian sus datos a la COLA 1
 *   - una operacion fallida envia el ticket a la COLA 2 con el motivo
 *   - el consumidor guarda en TICKETS_PROCESADOS; si el mensaje es invalido lo rechaza (-> COLA 2)
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@WithMockUser(roles = "gerente")
class TicketColaTests {

    @Autowired
    MockMvc mvc;

    @Autowired
    CompraRepository compraRepository;

    @Autowired
    TicketRepository ticketRepository;

    @Autowired
    TicketProcesadoRepository procesadoRepository;

    @Autowired
    ObjectMapper objectMapper;

    @MockBean
    RabbitTemplate rabbitTemplate;

    @MockBean
    AmqpAdmin amqpAdmin;

    @MockBean
    AlmacenamientoS3Service s3;

    @MockBean
    EventosClient eventosClient;

    @Value("${app.efs.path}")
    String efsPath;

    private Long compraId;

    @BeforeEach
    void preparar() throws Exception {
        procesadoRepository.deleteAll();
        ticketRepository.deleteAll();
        FileSystemUtils.deleteRecursively(Path.of(efsPath));
        Compra c = new Compra();
        c.setEventoId(9L);
        c.setNombreEvento("Festival de Jazz");
        c.setFechaEvento(LocalDateTime.now().plusDays(15));
        c.setNombreCliente("Camila Rojas");
        c.setEmailCliente("camila@correo.cl");
        c.setCantidadEntradas(2);
        c.setPrecioUnitario(18000L);
        c.setPrecioTotal(36000L);
        c.setFechaCompra(LocalDateTime.now());
        compraId = compraRepository.save(c).getId();
    }

    /** Simula un canal de RabbitMQ: la cola indicada entrega estos mensajes y luego queda vacia. */
    private Channel colaCon(String cola, GetResponse... mensajes) throws Exception {
        Channel canal = mock(Channel.class);
        GetResponse[] resto = Arrays.copyOf(mensajes, mensajes.length + 1);   // ultimo = null (vacia)
        when(canal.basicGet(eq(cola), eq(false)))
                .thenReturn(mensajes.length == 0 ? null : mensajes[0], Arrays.copyOfRange(resto, 1, resto.length));
        when(rabbitTemplate.execute(any())).thenAnswer(inv -> {
            ChannelCallback<?> callback = inv.getArgument(0);
            return callback.doInRabbit(canal);
        });
        return canal;
    }

    private GetResponse mensaje(long tag, byte[] cuerpo, Map<String, Object> headers) {
        AMQP.BasicProperties props = new AMQP.BasicProperties.Builder().headers(headers).build();
        return new GetResponse(new Envelope(tag, false, "x", "y"), props, cuerpo, 0);
    }

    private TicketMensaje ticketValido(String operacion) {
        return new TicketMensaje("msg-" + operacion, operacion, 1L, "TK-0001", compraId, 9L, "Festival de Jazz",
                "camila@correo.cl", "Camila Rojas", "General", 1, 2, 18000L, "SUBIDO_S3",
                "tickets/evento-9/camila_correo.cl/ticket-1.pdf", LocalDateTime.now(), null);
    }

    @Test
    void generarTicketsEnviaCadaTicketALaCola1() throws Exception {
        mvc.perform(post("/api/compras/{id}/tickets", compraId).param("subirAutomaticamente", "false"))
                .andExpect(status().isCreated());

        verify(rabbitTemplate, times(2)).convertAndSend(eq("tickets.exchange"), eq("ticket.procesar"),
                argThat((Object o) -> o instanceof TicketMensaje m && "GENERADO".equals(m.operacion())
                        && m.ticketId() != null && m.error() == null));
    }

    @Test
    void falloAlSubirAS3EnviaElTicketALaCola2() throws Exception {
        mvc.perform(post("/api/compras/{id}/tickets", compraId).param("subirAutomaticamente", "false"))
                .andExpect(status().isCreated());
        Ticket ticket = ticketRepository.findAll().get(0);
        doThrow(new AlmacenamientoException("S3 no disponible", null))
                .when(s3).subir(anyString(), any(byte[].class), anyString());

        mvc.perform(post("/api/tickets/{id}/s3", ticket.getId()))
                .andExpect(status().isBadGateway());

        // El ticket que fallo viaja a la cola 2 (dead letter exchange) con el motivo del error
        verify(rabbitTemplate).convertAndSend(eq("tickets.dlx"), eq("ticket.error"),
                argThat((Object o) -> o instanceof TicketMensaje m && "SUBIR_S3".equals(m.operacion())
                        && "S3 no disponible".equals(m.error()) && ticket.getId().equals(m.ticketId())));
    }

    @Test
    void consumirCola1GuardaEnTicketsProcesados() throws Exception {
        Channel canal = colaCon("tickets.queue",
                mensaje(1L, objectMapper.writeValueAsBytes(ticketValido("GENERADO")), null));

        mvc.perform(post("/api/cola-tickets/consumir"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mensajesLeidos").value(1))
                .andExpect(jsonPath("$.guardados").value(1))
                .andExpect(jsonPath("$.enviadosACola2").value(0))
                .andExpect(jsonPath("$.registros[0].codigo").value("TK-0001"))
                .andExpect(jsonPath("$.registros[0].operacion").value("GENERADO"));

        verify(canal).basicAck(1L, false);
        assertThat(procesadoRepository.existsByMensajeId("msg-GENERADO")).isTrue();
    }

    @Test
    void mensajeIncompletoSeRechazaYVaALaCola2() throws Exception {
        TicketMensaje incompleto = new TicketMensaje("msg-malo", "GENERADO", null, "TK-SIMULADO", null, null,
                null, null, null, null, null, null, null, null, null, LocalDateTime.now(), null);
        Channel canal = colaCon("tickets.queue", mensaje(1L, objectMapper.writeValueAsBytes(incompleto), null));

        mvc.perform(post("/api/cola-tickets/consumir"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.guardados").value(0))
                .andExpect(jsonPath("$.enviadosACola2").value(1));

        // requeue=false: con el dead letter exchange de la cola 1, RabbitMQ lo mueve a la cola 2
        verify(canal).basicReject(1L, false);
        verify(canal, never()).basicAck(1L, false);
        assertThat(procesadoRepository.count()).isZero();
    }

    @Test
    void mensajeDuplicadoNoSeGuardaDosVeces() throws Exception {
        byte[] json = objectMapper.writeValueAsBytes(ticketValido("MODIFICADO"));
        colaCon("tickets.queue", mensaje(1L, json, null), mensaje(2L, json, null));

        mvc.perform(post("/api/cola-tickets/consumir"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.guardados").value(1))
                .andExpect(jsonPath("$.duplicados").value(1));
    }

    @Test
    void erroresMuestraLaCola2SinSacarLosMensajes() throws Exception {
        TicketMensaje conError = new TicketMensaje("msg-err", "SUBIR_S3", 5L, "TK-0005", compraId, 9L, "Festival",
                "camila@correo.cl", "Camila", "VIP", 1, 1, 18000L, "GENERADO_EFS", "ruta", LocalDateTime.now(),
                "S3 no disponible");
        byte[] rechazado = objectMapper.writeValueAsBytes(ticketValido("GENERADO"));
        Map<String, Object> xDeath = Map.of("x-death", List.of(Map.of("reason", "rejected", "queue", "tickets.queue")));
        Channel canal = colaCon("tickets.error.queue",
                mensaje(1L, objectMapper.writeValueAsBytes(conError), null),
                mensaje(2L, rechazado, xDeath));

        mvc.perform(get("/api/cola-tickets/errores"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].origen").value("productor"))
                .andExpect(jsonPath("$[0].motivo").value("S3 no disponible"))
                .andExpect(jsonPath("$[1].origen").value("consumidor (dead-letter)"));

        verify(canal).basicNack(2L, true, true);    // todos vuelven a la cola 2
    }

    @Test
    void estadoMuestraLasDosColas() throws Exception {
        when(amqpAdmin.getQueueInfo("tickets.queue")).thenReturn(new QueueInformation("tickets.queue", 3, 0));
        when(amqpAdmin.getQueueInfo("tickets.error.queue")).thenReturn(new QueueInformation("tickets.error.queue", 1, 0));

        mvc.perform(get("/api/cola-tickets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cola1Pendientes").value(3))
                .andExpect(jsonPath("$.cola2Errores").value(1))
                .andExpect(jsonPath("$.deadLetterExchange").value("tickets.dlx"));
    }

    @Test
    void simularErrorEnviaUnMensajeIncompletoALaCola1() throws Exception {
        mvc.perform(post("/api/cola-tickets/simular-error"))
                .andExpect(status().isAccepted());

        verify(rabbitTemplate).convertAndSend(eq("tickets.exchange"), eq("ticket.procesar"),
                argThat((Object o) -> o instanceof TicketMensaje m && m.ticketId() == null));
    }
}
