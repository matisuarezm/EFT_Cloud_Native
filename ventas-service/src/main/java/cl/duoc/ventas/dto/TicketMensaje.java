package cl.duoc.ventas.dto;

import cl.duoc.ventas.model.Ticket;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Semana 8: datos de un ticket que viajan por RabbitMQ (como JSON).
 *
 * @param mensajeId  identificador unico del mensaje (evita guardar dos veces el mismo mensaje)
 * @param operacion  GENERADO, SUBIDO_S3, MODIFICADO o ELIMINADO (en la cola 2: la operacion que fallo)
 * @param error      null en la cola 1; en la cola 2, el motivo del error
 */
public record TicketMensaje(
        String mensajeId,
        String operacion,
        Long ticketId,
        String codigo,
        Long compraId,
        Long eventoId,
        String evento,
        String usuario,
        String nombreAsistente,
        String sector,
        Integer numeroEntrada,
        Integer totalEntradas,
        Long precio,
        String estado,
        String rutaArchivo,
        LocalDateTime fechaOperacion,
        String error
) {
    public static TicketMensaje desde(Ticket t, String operacion, String error) {
        return new TicketMensaje(UUID.randomUUID().toString(), operacion, t.getId(), t.getCodigo(),
                t.getCompraId(), t.getEventoId(), t.getNombreEvento(), t.getUsuario(), t.getNombreAsistente(),
                t.getSector(), t.getNumeroEntrada(), t.getTotalEntradas(), t.getPrecio(),
                t.getEstado() == null ? null : t.getEstado().name(), t.getRutaArchivo(), LocalDateTime.now(), error);
    }
}
