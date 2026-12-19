package cl.duoc.bff;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.ChannelCallback;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.client.HttpClientErrorException;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Envelope;
import com.rabbitmq.client.GetResponse;

import cl.duoc.bff.client.BackendClient;
import cl.duoc.bff.dto.CompraMensaje;

/**
 * Pruebas UNITARIAS del BFF: productor, consumidor (ack / DLQ) y roles.
 * RabbitMQ y los microservicios se simulan con Mockito; los tokens con jwt().
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BffControllerTests {

    private static final String COMPRA_JSON =
            "{\"eventoId\":1,\"cantidad\":2,\"nombreCliente\":\"Camila Rojas\",\"emailCliente\":\"camila.rojas@correo.cl\"}";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private RabbitTemplate rabbitTemplate;

    @Autowired
    private RabbitAdmin rabbitAdmin;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private BackendClient backendClient;

    private Channel channel;

    @BeforeEach
    void preparar() {
        reset(rabbitTemplate, rabbitAdmin);
        channel = mock(Channel.class);
        // rabbitTemplate.execute(callback) ejecuta el callback con el canal simulado
        when(rabbitTemplate.execute(any(ChannelCallback.class)))
                .thenAnswer(inv -> ((ChannelCallback<?>) inv.getArgument(0)).doInRabbit(channel));
    }

    static RequestPostProcessor gerente() {
        return jwt().jwt(j -> j.claim("emails", List.of("gerente@correo.cl")))
                .authorities(new SimpleGrantedAuthority("ROLE_gerente"));
    }

    static RequestPostProcessor vendedor() {
        return jwt().jwt(j -> j.claim("emails", List.of("vendedor@correo.cl")))
                .authorities(new SimpleGrantedAuthority("ROLE_vendedor"));
    }

    private GetResponse mensajeEnCola(CompraMensaje mensaje) throws Exception {
        return new GetResponse(new Envelope(1L, false, "exchange.compras", "compra.procesar"),
                new AMQP.BasicProperties(), objectMapper.writeValueAsBytes(mensaje), 0);
    }

    private static CompraMensaje mensaje(String id) {
        return new CompraMensaje(id, 1L, 2, "Camila Rojas", "camila.rojas@correo.cl", "gerente@correo.cl", "2026-12-18T10:00:00");
    }

    @Test
    void sinTokenResponde401() throws Exception {
        mvc.perform(post("/api/bff/compras").contentType(MediaType.APPLICATION_JSON).content(COMPRA_JSON))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void vendedorNoPuedeUsarElBff() throws Exception {
        mvc.perform(post("/api/bff/compras").with(vendedor()).contentType(MediaType.APPLICATION_JSON).content(COMPRA_JSON))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/bff/colas").with(vendedor())).andExpect(status().isForbidden());
    }

    @Test
    void gerenteEnviaLaCompraALaCola() throws Exception {
        mvc.perform(post("/api/bff/compras").with(gerente()).contentType(MediaType.APPLICATION_JSON).content(COMPRA_JSON))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.estado").value("PROCESANDO"))
                .andExpect(jsonPath("$.cola").value("cola.compras"))
                .andExpect(jsonPath("$.mensajeId").exists());

        verify(rabbitTemplate).convertAndSend(eq("exchange.compras"), eq("compra.procesar"), any(CompraMensaje.class));
    }

    @Test
    void compraInvalidaResponde400() throws Exception {
        mvc.perform(post("/api/bff/compras").with(gerente()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eventoId\":1,\"cantidad\":0,\"nombreCliente\":\"\",\"emailCliente\":\"x\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void procesarRegistraLaCompraGeneraTicketsYHaceAck() throws Exception {
        when(channel.basicGet("cola.compras", false)).thenReturn(mensajeEnCola(mensaje("m-1")), (GetResponse) null);
        when(backendClient.crearCompra(any())).thenReturn(objectMapper.readTree(
                "{\"idCompra\":10,\"evento\":\"Concierto\",\"cantidadEntradas\":2,\"precioUnitario\":25000,\"precioTotal\":50000}"));
        when(backendClient.generarTickets(anyLong())).thenReturn(objectMapper.readTree(
                "[{\"codigo\":\"TK-10-1\",\"estado\":\"SUBIDO_S3\"},{\"codigo\":\"TK-10-2\",\"estado\":\"SUBIDO_S3\"}]"));

        mvc.perform(post("/api/bff/compras/procesar").with(gerente()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.procesados").value(1))
                .andExpect(jsonPath("$.enviadosADlq").value(0))
                .andExpect(jsonPath("$.compras[0].mensajeId").value("m-1"))
                .andExpect(jsonPath("$.compras[0].compra.precioTotal").value(50000))
                .andExpect(jsonPath("$.compras[0].tickets.length()").value(2));

        verify(backendClient).generarTickets(10L);
        verify(channel).basicAck(1L, false);
    }

    @Test
    void compraConErrorSeEnviaALaDlq() throws Exception {
        when(channel.basicGet("cola.compras", false)).thenReturn(mensajeEnCola(mensaje("m-2")), (GetResponse) null);
        when(backendClient.crearCompra(any())).thenThrow(HttpClientErrorException.create(HttpStatus.NOT_FOUND,
                "Not Found", HttpHeaders.EMPTY,
                "{\"mensaje\":\"No existe el evento 999\"}".getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8));

        mvc.perform(post("/api/bff/compras/procesar").with(gerente()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.procesados").value(0))
                .andExpect(jsonPath("$.enviadosADlq").value(1))
                .andExpect(jsonPath("$.errores[0].mensajeId").value("m-2"))
                .andExpect(jsonPath("$.errores[0].motivo").value("404 - No existe el evento 999"));

        verify(channel).basicNack(1L, false, false);
    }

    @Test
    void gerenteVeElEstadoDeLasColas() throws Exception {
        Properties cola = new Properties();
        cola.put(RabbitAdmin.QUEUE_MESSAGE_COUNT, 3);
        Properties dlq = new Properties();
        dlq.put(RabbitAdmin.QUEUE_MESSAGE_COUNT, 1);
        when(rabbitAdmin.getQueueProperties("cola.compras")).thenReturn(cola);
        when(rabbitAdmin.getQueueProperties("cola.compras.dlq")).thenReturn(dlq);

        mvc.perform(get("/api/bff/colas").with(gerente()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendientes").value(3))
                .andExpect(jsonPath("$.enDlq").value(1));
    }
}
