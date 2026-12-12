package cl.duoc.ventas;

import cl.duoc.ventas.client.EventosClient;
import cl.duoc.ventas.dto.BoletaMensaje;
import cl.duoc.ventas.dto.EventoDto;
import cl.duoc.ventas.model.Compra;
import cl.duoc.ventas.repository.BoletaRepository;
import cl.duoc.ventas.repository.CompraRepository;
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
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Semana 7: pruebas del productor (envio de la boleta a RabbitMQ) y del consumidor
 * (lectura de la cola y guardado en la tabla BOLETAS). RabbitMQ se simula con Mockito.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@WithMockUser(roles = "gerente")
class BoletaControllerTests {

    @Autowired
    MockMvc mvc;

    @Autowired
    CompraRepository compraRepository;

    @Autowired
    BoletaRepository boletaRepository;

    @Autowired
    ObjectMapper objectMapper;

    @MockBean
    RabbitTemplate rabbitTemplate;

    @MockBean
    AmqpAdmin amqpAdmin;

    @MockBean
    EventosClient eventosClient;

    @BeforeEach
    void limpiar() {
        boletaRepository.deleteAll();
    }

    private Compra nuevaCompra() {
        Compra c = new Compra();
        c.setEventoId(1L);
        c.setNombreEvento("Concierto Rock");
        c.setFechaEvento(LocalDateTime.now().plusDays(10));
        c.setNombreCliente("Camila Rojas");
        c.setEmailCliente("camila@correo.cl");
        c.setCantidadEntradas(2);
        c.setPrecioUnitario(25000L);
        c.setPrecioTotal(50000L);
        c.setFechaCompra(LocalDateTime.now());
        return compraRepository.save(c);
    }

    /** Simula un canal de RabbitMQ que entrega los mensajes indicados y luego queda vacio. */
    private Channel colaCon(byte[]... cuerpos) throws Exception {
        Channel canal = mock(Channel.class);
        GetResponse[] respuestas = new GetResponse[cuerpos.length + 1];
        for (int i = 0; i < cuerpos.length; i++) {
            respuestas[i] = new GetResponse(new Envelope(i + 1L, false, "boletas.exchange", "boleta.nueva"),
                    new AMQP.BasicProperties(), cuerpos[i], cuerpos.length - i - 1);
        }
        respuestas[cuerpos.length] = null;   // despues de los mensajes, la cola esta vacia
        when(canal.basicGet(eq("boletas.queue"), eq(false)))
                .thenReturn(respuestas[0], java.util.Arrays.copyOfRange(respuestas, 1, respuestas.length));
        when(rabbitTemplate.execute(any())).thenAnswer(inv -> {
            ChannelCallback<?> callback = inv.getArgument(0);
            return callback.doInRabbit(canal);
        });
        return canal;
    }

    @Test
    void comprarEnviaLaBoletaALaCola() throws Exception {
        when(eventosClient.reservarEntradas(eq(1L), eq(2))).thenReturn(
                new EventoDto(1L, "Concierto Rock", LocalDateTime.now().plusDays(20), 25000L, 98));

        mvc.perform(post("/api/compras").contentType(MediaType.APPLICATION_JSON).content("""
                        {"eventoId":1,"cantidad":2,"nombreCliente":"Camila Rojas","emailCliente":"camila@correo.cl"}
                        """))
                .andExpect(status().isCreated());

        // El productor publico la boleta en el exchange con la routing key correcta
        verify(rabbitTemplate).convertAndSend(eq("boletas.exchange"), eq("boleta.nueva"),
                argThat((Object o) -> o instanceof BoletaMensaje b
                        && b.precioTotal() == 50000L && b.cantidadEntradas() == 2));
    }

    @Test
    void enviarBoletaManualRespondeAccepted() throws Exception {
        Compra compra = nuevaCompra();

        mvc.perform(post("/api/boletas/enviar/{id}", compra.getId()))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.compraId").value(compra.getId()))
                .andExpect(jsonPath("$.boleta.precioTotal").value(50000));

        verify(rabbitTemplate).convertAndSend(eq("boletas.exchange"), eq("boleta.nueva"), any(BoletaMensaje.class));
    }

    @Test
    void enviarBoletaDeCompraInexistenteRetorna404() throws Exception {
        mvc.perform(post("/api/boletas/enviar/{id}", 999999))
                .andExpect(status().isNotFound());
    }

    @Test
    void consumirGuardaLaBoletaEnOracleYConfirmaElMensaje() throws Exception {
        Compra compra = nuevaCompra();
        Channel canal = colaCon(objectMapper.writeValueAsBytes(BoletaMensaje.desde(compra)));

        mvc.perform(post("/api/boletas/consumir"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mensajesLeidos").value(1))
                .andExpect(jsonPath("$.guardadas").value(1))
                .andExpect(jsonPath("$.boletas[0].compraId").value(compra.getId()))
                .andExpect(jsonPath("$.boletas[0].precioTotal").value(50000));

        verify(canal).basicAck(1L, false);          // el mensaje se borra de la cola solo despues de guardar
        assertThat(boletaRepository.existsByCompraId(compra.getId())).isTrue();

        mvc.perform(get("/api/boletas"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].compraId").value(compra.getId()));
    }

    @Test
    void consumirMensajeDuplicadoNoRepiteLaBoleta() throws Exception {
        byte[] json = objectMapper.writeValueAsBytes(BoletaMensaje.desde(nuevaCompra()));
        colaCon(json, json);

        mvc.perform(post("/api/boletas/consumir"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mensajesLeidos").value(2))
                .andExpect(jsonPath("$.guardadas").value(1))
                .andExpect(jsonPath("$.duplicadas").value(1));

        assertThat(boletaRepository.count()).isEqualTo(1);
    }

    @Test
    void mensajeInvalidoSeDescarta() throws Exception {
        Channel canal = colaCon("esto no es json".getBytes(StandardCharsets.UTF_8));

        mvc.perform(post("/api/boletas/consumir"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.invalidas").value(1))
                .andExpect(jsonPath("$.guardadas").value(0));

        verify(canal).basicReject(1L, false);
        verify(canal, never()).basicAck(1L, false);
    }

    @Test
    void estadoDeLaColaMuestraMensajesPendientes() throws Exception {
        when(amqpAdmin.getQueueInfo("boletas.queue")).thenReturn(new QueueInformation("boletas.queue", 3, 0));

        mvc.perform(get("/api/boletas/cola"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cola").value("boletas.queue"))
                .andExpect(jsonPath("$.exchange").value("boletas.exchange"))
                .andExpect(jsonPath("$.mensajesPendientes").value(3));
    }

    @Test
    @WithMockUser(roles = "vendedor")
    void vendedorNoPuedeVerNiConsumirBoletas() throws Exception {
        // Semana 8: el vendedor solo puede descargar tickets
        mvc.perform(get("/api/boletas")).andExpect(status().isForbidden());
        mvc.perform(post("/api/boletas/consumir")).andExpect(status().isForbidden());
    }
}
