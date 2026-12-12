package cl.duoc.ventas.dto;

import cl.duoc.ventas.model.TicketProcesado;

import java.time.LocalDateTime;

/** Semana 8: fila de la tabla TICKETS_PROCESADOS. */
public record TicketProcesadoResponse(
        Long id,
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
        Long precio,
        String estadoTicket,
        String rutaArchivo,
        LocalDateTime fechaOperacion,
        LocalDateTime fechaRegistro
) {
    public static TicketProcesadoResponse desde(TicketProcesado t) {
        return new TicketProcesadoResponse(t.getId(), t.getMensajeId(), t.getOperacion(), t.getTicketId(),
                t.getCodigo(), t.getCompraId(), t.getEventoId(), t.getNombreEvento(), t.getUsuario(),
                t.getNombreAsistente(), t.getSector(), t.getNumeroEntrada(), t.getPrecio(), t.getEstadoTicket(),
                t.getRutaArchivo(), t.getFechaOperacion(), t.getFechaRegistro());
    }
}
