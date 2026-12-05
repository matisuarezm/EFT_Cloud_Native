package cl.duoc.ventas.service;

import cl.duoc.ventas.dto.BoletaMensaje;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Semana 7: PRODUCTOR. Envia la boleta (resumen de compra) a RabbitMQ.
 *
 * El mensaje se publica en el exchange "boletas.exchange" con la routing key "boleta.nueva";
 * el binding lo deja en la cola "boletas.queue", donde espera hasta que alguien lo consuma.
 * Spring AMQP envia los mensajes como PERSISTENTES: con la cola durable, no se pierden
 * si RabbitMQ se reinicia.
 */
@Service
public class BoletaProductorService {

    private static final Logger log = LoggerFactory.getLogger(BoletaProductorService.class);

    private final RabbitTemplate rabbitTemplate;

    @Value("${app.rabbitmq.exchange}")
    private String exchange;

    @Value("${app.rabbitmq.routing-key}")
    private String routingKey;

    public BoletaProductorService(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    /**
     * Envia la boleta a la cola. Si RabbitMQ no responde, lanza AmqpException (el controller
     * la transforma en 503). Lo usa el endpoint POST /api/boletas/enviar/{compraId}.
     */
    public void enviar(BoletaMensaje boleta) {
        rabbitTemplate.convertAndSend(exchange, routingKey, boleta);
        log.info("Boleta de la compra {} enviada a RabbitMQ ({} -> {})", boleta.compraId(), exchange, routingKey);
    }

    /**
     * Lo usa la compra (POST /api/compras): envia la boleta DESPUES de que la compra quede
     * guardada en Oracle (afterCommit). Asi nunca viaja una boleta de una compra que fallo.
     * Si RabbitMQ esta caido, la compra igual se completa: se registra el error en el log y
     * la boleta se puede reenviar despues con POST /api/boletas/enviar/{compraId}.
     */
    public void enviarDespuesDeGuardar(BoletaMensaje boleta) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    enviarSinFallar(boleta);
                }
            });
        } else {
            enviarSinFallar(boleta);
        }
    }

    private void enviarSinFallar(BoletaMensaje boleta) {
        try {
            enviar(boleta);
        } catch (AmqpException e) {
            log.error("No se pudo enviar la boleta de la compra {} a RabbitMQ: {}", boleta.compraId(), e.getMessage());
        }
    }
}
