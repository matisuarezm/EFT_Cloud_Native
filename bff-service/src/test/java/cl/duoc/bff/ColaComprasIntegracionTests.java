package cl.duoc.bff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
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
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.client.HttpClientErrorException;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.fasterxml.jackson.databind.ObjectMapper;

import cl.duoc.bff.client.BackendClient;

/**
 * Prueba de INTEGRACION con un RabbitMQ REAL (contenedor Docker levantado por Testcontainers).
 *
 * A diferencia de las pruebas unitarias, aqui NO se simula RabbitMQ: se comprueba de punta a punta que
 *   - RabbitMQConfig crea exchange.compras, cola.compras, exchange.dlx y cola.compras.dlq,
 *   - el productor deja el mensaje en cola.compras,
 *   - el consumidor hace ack cuando la compra sale bien (la cola queda vacia), y
 *   - cuando falla, basicNack + dead letter exchange mueven el mensaje a cola.compras.dlq.
 * Solo los microservicios de ventas/eventos se simulan (BackendClient).
 *
 * En el pipeline (GitHub Actions) siempre hay Docker. En un PC sin Docker la prueba se omite.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class ColaComprasIntegracionTests {

    @Container
    @ServiceConnection
    static RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3.13-management");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private RabbitAdmin rabbitAdmin;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private BackendClient backendClient;

    @BeforeEach
    void vaciarColas() {
        rabbitAdmin.purgeQueue("cola.compras", false);
        rabbitAdmin.purgeQueue("cola.compras.dlq", false);
    }

    static RequestPostProcessor gerente() {
        return jwt().jwt(j -> j.claim("emails", List.of("gerente@correo.cl")))
                .authorities(new SimpleGrantedAuthority("ROLE_gerente"));
    }

    private void comprar() throws Exception {
        mvc.perform(post("/api/bff/compras").with(gerente()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eventoId\":1,\"cantidad\":2,\"nombreCliente\":\"Camila Rojas\",\"emailCliente\":\"camila.rojas@correo.cl\"}"))
                .andExpect(status().isAccepted());
    }

    /** Espera (max. 5 s) a que la cola tenga la cantidad esperada de mensajes. */
    private long esperarMensajes(String cola, long esperado) throws InterruptedException {
        long cantidad = -1;
        for (int i = 0; i < 50; i++) {
            Properties info = rabbitAdmin.getQueueProperties(cola);
            cantidad = info == null ? -1 : Long.parseLong(info.get(RabbitAdmin.QUEUE_MESSAGE_COUNT).toString());
            if (cantidad == esperado) {
                break;
            }
            Thread.sleep(100);
        }
        return cantidad;
    }

    @Test
    void compraExitosaPasaPorLaColaYSeConfirma() throws Exception {
        when(backendClient.crearCompra(any())).thenReturn(objectMapper.readTree(
                "{\"idCompra\":7,\"cantidadEntradas\":2,\"precioUnitario\":25000,\"precioTotal\":50000}"));
        when(backendClient.generarTickets(anyLong())).thenReturn(objectMapper.readTree("[{\"codigo\":\"TK-7-1\"},{\"codigo\":\"TK-7-2\"}]"));

        // PRODUCE: el mensaje queda en la cola real
        comprar();
        assertThat(esperarMensajes("cola.compras", 1)).isEqualTo(1);

        // CONSUME: se procesa, se confirma (ack) y la cola queda vacia
        mvc.perform(post("/api/bff/compras/procesar").with(gerente()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.procesados").value(1))
                .andExpect(jsonPath("$.compras[0].compra.precioTotal").value(50000));

        assertThat(esperarMensajes("cola.compras", 0)).isZero();
        assertThat(esperarMensajes("cola.compras.dlq", 0)).isZero();
    }

    @Test
    void compraFallidaTerminaEnLaDlqPorDeadLetter() throws Exception {
        when(backendClient.crearCompra(any())).thenThrow(HttpClientErrorException.create(HttpStatus.NOT_FOUND,
                "Not Found", HttpHeaders.EMPTY,
                "{\"mensaje\":\"No existe el evento 1\"}".getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8));

        comprar();
        assertThat(esperarMensajes("cola.compras", 1)).isEqualTo(1);

        mvc.perform(post("/api/bff/compras/procesar").with(gerente()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enviadosADlq").value(1));

        // RabbitMQ (no el codigo) movio el mensaje a la DLQ gracias a x-dead-letter-exchange
        assertThat(esperarMensajes("cola.compras", 0)).isZero();
        assertThat(esperarMensajes("cola.compras.dlq", 1)).isEqualTo(1);

        // El endpoint de errores muestra el motivo que dejo RabbitMQ (header x-death)
        mvc.perform(get("/api/bff/colas/errores").with(gerente()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].motivo").value("x-death: rejected desde cola.compras"));
        assertThat(esperarMensajes("cola.compras.dlq", 1)).isEqualTo(1);   // /errores no los borra
    }
}
