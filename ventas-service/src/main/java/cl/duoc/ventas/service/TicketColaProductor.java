package cl.duoc.ventas.service;

import cl.duoc.ventas.dto.TicketMensaje;
import cl.duoc.ventas.model.Ticket;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Semana 8: PRODUCTOR de tickets. Es el componente que transmite mensajes a las DOS colas:
 *
 *   - enviarACola1(...): la operacion del ticket salio bien -> tickets.exchange -> COLA 1 (tickets.queue).
 *     Se envia DESPUES del commit: solo viaja si el ticket quedo guardado en Oracle.
 *   - enviarACola2(...): la operacion del ticket fallo (por ejemplo, S3 no responde) ->
 *     tickets.dlx -> COLA 2 (tickets.error.queue), con el motivo en el campo "error".
 *     Se envia de inmediato, porque la operacion fallida no llega a hacer commit.
 *
 * Si RabbitMQ no responde, la operacion del ticket no se cae: se registra el error en el log.
 */
@Service
public class TicketColaProductor {

    private static final Logger log = LoggerFactory.getLogger(TicketColaProductor.class);

    private final RabbitTemplate rabbitTemplate;

    @Value("${app.rabbitmq.tickets.exchange}")
    private String exchange;

    @Value("${app.rabbitmq.tickets.routing-key}")
    private String routingKey;

    @Value("${app.rabbitmq.tickets.dlx}")
    private String exchangeErrores;

    @Value("${app.rabbitmq.tickets.error-routing-key}")
    private String routingKeyErrores;

    public TicketColaProductor(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    /** Operacion exitosa: los datos del ticket van a la COLA 1 (despues de guardar en Oracle). */
    public void enviarACola1(Ticket ticket, String operacion) {
        TicketMensaje mensaje = TicketMensaje.desde(ticket, operacion, null);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    publicar(exchange, routingKey, mensaje, "cola 1");
                }
            });
        } else {
            publicar(exchange, routingKey, mensaje, "cola 1");
        }
    }

    /** Publica un mensaje ya armado en la COLA 1 (lo usa la simulacion de error). */
    public void enviarACola1(TicketMensaje mensaje) {
        rabbitTemplate.convertAndSend(exchange, routingKey, mensaje);
        log.info("Mensaje {} enviado a la cola 1", mensaje.mensajeId());
    }

    /** Operacion fallida: el ticket va a la COLA 2 con el motivo del error. */
    public void enviarACola2(Ticket ticket, String operacion, String error) {
        publicar(exchangeErrores, routingKeyErrores, TicketMensaje.desde(ticket, operacion, error), "cola 2");
    }

    private void publicar(String exchange, String routingKey, TicketMensaje mensaje, String destino) {
        try {
            rabbitTemplate.convertAndSend(exchange, routingKey, mensaje);
            log.info("Ticket {} ({}) enviado a la {}", mensaje.codigo(), mensaje.operacion(), destino);
        } catch (AmqpException e) {
            log.error("No se pudo enviar el ticket {} a la {}: {}", mensaje.codigo(), destino, e.getMessage());
        }
    }
}
