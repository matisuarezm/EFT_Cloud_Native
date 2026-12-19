package cl.duoc.bff.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientResponseException;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.rabbitmq.client.GetResponse;

import cl.duoc.bff.client.BackendClient;
import cl.duoc.bff.dto.CompraMensaje;
import cl.duoc.bff.dto.ErrorProcesamiento;
import cl.duoc.bff.dto.EstadoColasResponse;
import cl.duoc.bff.dto.MensajeDlqResponse;
import cl.duoc.bff.dto.ProcesamientoResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * CONSUMIDOR: lee los mensajes de cola.compras cuando se llama al endpoint /procesar.
 *
 * Por cada mensaje:
 *   1. basicGet(cola, false): lo saca SIN confirmar todavia (ack manual).
 *   2. Orquesta la compra en ventas-service: registra la compra y genera los tickets
 *      (Oracle + EFS + S3, y los tickets se publican en la cola de tickets de la Semana 8).
 *   3. OK    -> basicAck: RabbitMQ lo borra de la cola.
 *      Error -> basicNack(requeue=false): RabbitMQ lo mueve a cola.compras.dlq (dead letter).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CompraConsumidorService {

    private final RabbitTemplate rabbitTemplate;
    private final RabbitAdmin rabbitAdmin;
    private final BackendClient backendClient;
    private final ObjectMapper objectMapper;

    @Value("${rabbitmq.queue.compras}")
    private String queueCompras;

    @Value("${rabbitmq.queue.compras.dlq}")
    private String queueComprasDlq;

    /** Resultado de procesar un mensaje: la compra (si salio bien) o el error. */
    private record Resultado(JsonNode compra, ErrorProcesamiento error) {
    }

    public ProcesamientoResponse procesar(int maximo) {
        List<JsonNode> compras = new ArrayList<>();
        List<ErrorProcesamiento> errores = new ArrayList<>();

        for (int i = 0; i < maximo; i++) {
            Resultado resultado = rabbitTemplate.execute(channel -> {
                GetResponse respuesta = channel.basicGet(queueCompras, false);
                if (respuesta == null) {
                    return null;                                   // la cola esta vacia
                }
                long deliveryTag = respuesta.getEnvelope().getDeliveryTag();
                String mensajeId = null;
                try {
                    CompraMensaje mensaje = objectMapper.readValue(respuesta.getBody(), CompraMensaje.class);
                    mensajeId = mensaje.getMensajeId();
                    validar(mensaje);
                    JsonNode compra = orquestar(mensaje);
                    channel.basicAck(deliveryTag, false);          // OK: se borra de la cola
                    log.info("Mensaje procesado y confirmado (ACK): MensajeID={}", mensajeId);
                    return new Resultado(compra, null);
                } catch (Exception e) {
                    channel.basicNack(deliveryTag, false, false);  // error: RabbitMQ lo envia a la DLQ
                    String motivo = motivo(e);
                    log.warn("Mensaje rechazado y enviado a DLQ: MensajeID={}, Motivo={}", mensajeId, motivo);
                    return new Resultado(null, new ErrorProcesamiento(mensajeId, motivo));
                }
            });

            if (resultado == null) {
                break;
            }
            if (resultado.compra() != null) {
                compras.add(resultado.compra());
            } else {
                errores.add(resultado.error());
            }
        }
        log.info("Consumo de {}: {} compras procesadas, {} enviadas a la DLQ", queueCompras, compras.size(), errores.size());
        return new ProcesamientoResponse(compras.size() + errores.size(), compras.size(), errores.size(), compras, errores);
    }

    /** ventas-service: 1) registra la compra  2) genera los tickets de esa compra. */
    private JsonNode orquestar(CompraMensaje mensaje) {
        JsonNode compra = backendClient.crearCompra(mensaje);
        JsonNode tickets = backendClient.generarTickets(compra.path("idCompra").asLong());
        ObjectNode resultado = objectMapper.createObjectNode();
        resultado.put("mensajeId", mensaje.getMensajeId());
        resultado.set("compra", compra);
        resultado.set("tickets", tickets);
        return resultado;
    }

    /** Muestra los mensajes de la DLQ SIN sacarlos (los devuelve a la cola con basicNack + requeue). */
    public List<MensajeDlqResponse> errores(int maximo) {
        List<MensajeDlqResponse> lista = new ArrayList<>();
        rabbitTemplate.execute(channel -> {
            long ultimoTag = -1;
            for (int i = 0; i < maximo; i++) {
                GetResponse respuesta = channel.basicGet(queueComprasDlq, false);
                if (respuesta == null) {
                    break;
                }
                ultimoTag = respuesta.getEnvelope().getDeliveryTag();
                lista.add(new MensajeDlqResponse(motivoDlq(respuesta), leer(respuesta.getBody())));
            }
            if (ultimoTag >= 0) {
                channel.basicNack(ultimoTag, true, true);          // todos vuelven a la DLQ
            }
            return null;
        });
        return lista;
    }

    /** Cantidad de mensajes en cola.compras y en la DLQ. */
    public EstadoColasResponse estado() {
        return new EstadoColasResponse(queueCompras, mensajes(queueCompras), queueComprasDlq, mensajes(queueComprasDlq));
    }

    private long mensajes(String cola) {
        Properties info = rabbitAdmin.getQueueProperties(cola);
        if (info == null) {
            return 0;
        }
        Object cantidad = info.get(RabbitAdmin.QUEUE_MESSAGE_COUNT);
        return cantidad == null ? 0 : Long.parseLong(cantidad.toString());
    }

    private void validar(CompraMensaje m) {
        if (m.getMensajeId() == null || m.getEventoId() == null || m.getCantidad() == null || m.getCantidad() < 1
                || m.getNombreCliente() == null || m.getEmailCliente() == null) {
            throw new IllegalArgumentException("Mensaje incompleto: " + m);
        }
    }

    /** Texto del error: si el microservicio respondio, se usa su campo "mensaje". */
    private String motivo(Exception e) {
        if (e instanceof RestClientResponseException r) {
            try {
                JsonNode cuerpo = objectMapper.readTree(r.getResponseBodyAsString());
                if (cuerpo.hasNonNull("mensaje")) {
                    return r.getStatusCode().value() + " - " + cuerpo.get("mensaje").asText();
                }
            } catch (Exception ignorada) {
                // el cuerpo no era JSON: se usa el estado HTTP
            }
            return r.getStatusCode().value() + " - " + r.getStatusText();
        }
        return e.getClass().getSimpleName() + ": " + e.getMessage();
    }

    /** Motivo que agrega RabbitMQ en el header x-death al pasar por el dead letter exchange. */
    @SuppressWarnings("unchecked")
    private String motivoDlq(GetResponse respuesta) {
        Map<String, Object> headers = respuesta.getProps().getHeaders();
        if (headers != null && headers.get("x-death") instanceof List<?> muertes && !muertes.isEmpty()) {
            Map<String, Object> d = (Map<String, Object>) muertes.get(0);
            return "x-death: " + d.get("reason") + " desde " + d.get("queue");
        }
        return "sin header x-death";
    }

    private JsonNode leer(byte[] cuerpo) {
        try {
            return objectMapper.readTree(cuerpo);
        } catch (Exception e) {
            return objectMapper.getNodeFactory().textNode(new String(cuerpo));
        }
    }
}
