package cl.duoc.bff.service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import cl.duoc.bff.dto.CompraMensaje;
import cl.duoc.bff.dto.CompraRequest;
import cl.duoc.bff.dto.CompraResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Recibe la compra, arma el mensaje y lo publica en la cola.
 * Responde de inmediato (estado PROCESANDO); el registro real lo hace el consumidor.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CompraService {

    private final MensajeriaService mensajeriaService;

    @Value("${rabbitmq.queue.compras}")
    private String queueCompras;

    public CompraResponse procesarCompra(CompraRequest request, String usuario) {
        // 1. Crear el mensaje para RabbitMQ
        CompraMensaje mensaje = CompraMensaje.builder()
                .mensajeId(UUID.randomUUID().toString())
                .eventoId(request.getEventoId())
                .cantidad(request.getCantidad())
                .nombreCliente(request.getNombreCliente().trim())
                .emailCliente(request.getEmailCliente().trim())
                .usuario(usuario)
                .fechaSolicitud(ahora())
                .build();

        // 2. Publicar el mensaje en la cola
        mensajeriaService.publicarCompra(mensaje);

        // 3. Responder inmediatamente al usuario
        log.info("Compra enviada a {}: MensajeID={}, Usuario={}", queueCompras, mensaje.getMensajeId(), usuario);
        return CompraResponse.builder()
                .mensaje("Compra recibida y enviada a la cola")
                .mensajeId(mensaje.getMensajeId())
                .cola(queueCompras)
                .estado("PROCESANDO")
                .timestamp(ahora())
                .build();
    }

    private String ahora() {
        return LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
    }
}
