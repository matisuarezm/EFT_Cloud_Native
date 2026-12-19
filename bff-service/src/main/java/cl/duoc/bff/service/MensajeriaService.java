package cl.duoc.bff.service;

import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import cl.duoc.bff.dto.CompraMensaje;
import cl.duoc.bff.exception.ColaNoDisponibleException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * PRODUCTOR: unica clase que publica mensajes en RabbitMQ (igual que en el taller 3).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MensajeriaService {

    private final RabbitTemplate rabbitTemplate;

    @Value("${rabbitmq.exchange.compras}")
    private String exchangeCompras;

    @Value("${rabbitmq.routing.compra.procesar}")
    private String routingCompraProcesar;

    /** Publica la compra en exchange.compras -> cola.compras. */
    public void publicarCompra(CompraMensaje mensaje) {
        try {
            rabbitTemplate.convertAndSend(exchangeCompras, routingCompraProcesar, mensaje);
            log.info("Mensaje de COMPRA publicado: MensajeID={}, Evento={}, Cantidad={}",
                    mensaje.getMensajeId(), mensaje.getEventoId(), mensaje.getCantidad());
        } catch (Exception e) {
            log.error("Error al publicar mensaje de compra: {}", e.getMessage());
            throw new ColaNoDisponibleException("No se pudo enviar la compra a la cola", e);
        }
    }
}
