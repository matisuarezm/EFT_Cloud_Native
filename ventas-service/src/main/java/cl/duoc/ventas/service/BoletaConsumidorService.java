package cl.duoc.ventas.service;

import cl.duoc.ventas.dto.BoletaMensaje;
import cl.duoc.ventas.dto.BoletaResponse;
import cl.duoc.ventas.dto.ConsumoResponse;
import cl.duoc.ventas.dto.EstadoColaResponse;
import cl.duoc.ventas.model.Boleta;
import cl.duoc.ventas.repository.BoletaRepository;
import com.fasterxml.jackson.core.JacksonException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.GetResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.QueueInformation;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Semana 7: CONSUMIDOR. Saca las boletas de la cola de RabbitMQ y las guarda en la tabla
 * BOLETAS de Oracle Cloud. Se ejecuta cuando se llama al endpoint POST /api/boletas/consumir.
 *
 * Cada mensaje se lee con "acuse de recibo manual" (ack):
 *   1. basicGet(cola, autoAck=false): RabbitMQ entrega el mensaje pero NO lo borra todavia.
 *   2. Se guarda la boleta en Oracle.
 *   3. basicAck: recien ahora RabbitMQ borra el mensaje de la cola.
 * Si falla el guardado (por ejemplo, Oracle no responde), se hace basicNack con requeue=true
 * y el mensaje vuelve a la cola: no se pierde ninguna boleta.
 */
@Service
public class BoletaConsumidorService {

    private static final Logger log = LoggerFactory.getLogger(BoletaConsumidorService.class);

    private final RabbitTemplate rabbitTemplate;
    private final AmqpAdmin amqpAdmin;
    private final BoletaRepository repository;
    private final ObjectMapper objectMapper;

    @Value("${app.rabbitmq.queue}")
    private String cola;

    @Value("${app.rabbitmq.exchange}")
    private String exchange;

    @Value("${app.rabbitmq.routing-key}")
    private String routingKey;

    public BoletaConsumidorService(RabbitTemplate rabbitTemplate, AmqpAdmin amqpAdmin,
                                   BoletaRepository repository, ObjectMapper objectMapper) {
        this.rabbitTemplate = rabbitTemplate;
        this.amqpAdmin = amqpAdmin;
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    /** Resultado de procesar un mensaje. */
    private enum Tipo { GUARDADA, DUPLICADA, INVALIDA }

    private record Resultado(Tipo tipo, Boleta boleta) {
    }

    /**
     * Consume hasta "maximo" mensajes de la cola (o hasta que quede vacia).
     */
    public ConsumoResponse consumir(int maximo) {
        int leidos = 0, guardadas = 0, duplicadas = 0, invalidas = 0;
        List<BoletaResponse> nuevas = new ArrayList<>();

        for (int i = 0; i < maximo; i++) {
            Resultado resultado = rabbitTemplate.execute(canal -> {
                GetResponse mensaje = canal.basicGet(cola, false);   // false = sin ack automatico
                if (mensaje == null) {
                    return null;                                       // la cola esta vacia
                }
                long tag = mensaje.getEnvelope().getDeliveryTag();
                try {
                    BoletaMensaje boleta = objectMapper.readValue(mensaje.getBody(), BoletaMensaje.class);
                    Resultado r = guardar(boleta);
                    canal.basicAck(tag, false);                        // ok: RabbitMQ lo borra de la cola
                    return r;
                } catch (JacksonException e) {
                    // JSON con formato incorrecto: se descarta (no tiene sentido reintentarlo)
                    log.warn("Mensaje invalido descartado de {}: {}", cola, e.getOriginalMessage());
                    canal.basicReject(tag, false);
                    return new Resultado(Tipo.INVALIDA, null);
                } catch (RuntimeException e) {
                    // Error al guardar en Oracle: el mensaje vuelve a la cola para otro intento
                    canal.basicNack(tag, false, true);
                    throw e;
                }
            });

            if (resultado == null) {
                break;
            }
            leidos++;
            switch (resultado.tipo()) {
                case GUARDADA -> {
                    guardadas++;
                    nuevas.add(BoletaResponse.desde(resultado.boleta()));
                }
                case DUPLICADA -> duplicadas++;
                case INVALIDA -> invalidas++;
            }
        }
        log.info("Consumo de {}: {} leidos, {} guardadas, {} duplicadas, {} invalidas",
                cola, leidos, guardadas, duplicadas, invalidas);
        return new ConsumoResponse(leidos, guardadas, duplicadas, invalidas, nuevas);
    }

    /** Guarda la boleta en BOLETAS; si esa compra ya tiene boleta, no la repite. */
    private Resultado guardar(BoletaMensaje m) {
        if (repository.existsByCompraId(m.compraId())) {
            log.info("La compra {} ya tiene boleta: mensaje duplicado descartado", m.compraId());
            return new Resultado(Tipo.DUPLICADA, null);
        }
        Boleta b = new Boleta();
        b.setCompraId(m.compraId());
        b.setEventoId(m.eventoId());
        b.setNombreEvento(m.evento());
        b.setFechaEvento(m.fechaEvento());
        b.setNombreCliente(m.nombreCliente());
        b.setEmailCliente(m.emailCliente());
        b.setCantidadEntradas(m.cantidadEntradas());
        b.setPrecioUnitario(m.precioUnitario());
        b.setPrecioTotal(m.precioTotal());
        b.setFechaCompra(m.fechaCompra());
        b.setFechaRegistro(LocalDateTime.now());
        Boleta guardada = repository.save(b);
        log.info("Boleta {} guardada en Oracle (compra {})", guardada.getId(), guardada.getCompraId());
        return new Resultado(Tipo.GUARDADA, guardada);
    }

    @Transactional(readOnly = true)
    public List<BoletaResponse> listar() {
        return repository.findAllByOrderByFechaRegistroDesc().stream().map(BoletaResponse::desde).toList();
    }

    /** Cuantos mensajes esperan en la cola (lo mismo que muestra la interfaz de RabbitMQ). */
    public EstadoColaResponse estadoCola() {
        QueueInformation info = amqpAdmin.getQueueInfo(cola);
        long pendientes = info == null ? 0 : info.getMessageCount();
        int consumidores = info == null ? 0 : info.getConsumerCount();
        return new EstadoColaResponse(cola, exchange, routingKey, pendientes, consumidores);
    }
}
