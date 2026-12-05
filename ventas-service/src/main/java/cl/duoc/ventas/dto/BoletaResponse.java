package cl.duoc.ventas.dto;

import cl.duoc.ventas.model.Boleta;

import java.time.LocalDateTime;

/** Semana 7: boleta guardada en la tabla BOLETAS (respuesta de GET /api/boletas). */
public record BoletaResponse(
        Long idBoleta,
        Long compraId,
        Long eventoId,
        String evento,
        LocalDateTime fechaEvento,
        String nombreCliente,
        String emailCliente,
        Integer cantidadEntradas,
        Long precioUnitario,
        Long precioTotal,
        LocalDateTime fechaCompra,
        LocalDateTime fechaRegistro
) {
    public static BoletaResponse desde(Boleta b) {
        return new BoletaResponse(b.getId(), b.getCompraId(), b.getEventoId(), b.getNombreEvento(),
                b.getFechaEvento(), b.getNombreCliente(), b.getEmailCliente(), b.getCantidadEntradas(),
                b.getPrecioUnitario(), b.getPrecioTotal(), b.getFechaCompra(), b.getFechaRegistro());
    }
}
