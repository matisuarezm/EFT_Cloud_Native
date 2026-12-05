package cl.duoc.ventas.dto;

import cl.duoc.ventas.model.Compra;

import java.time.LocalDateTime;

/**
 * Semana 7: la "boleta" que viaja por la cola de RabbitMQ (se envia como JSON).
 * Es el resumen de compra de la Semana 1: evento, cantidad de entradas, precio unitario y total.
 */
public record BoletaMensaje(
        Long compraId,
        Long eventoId,
        String evento,
        LocalDateTime fechaEvento,
        String nombreCliente,
        String emailCliente,
        Integer cantidadEntradas,
        Long precioUnitario,
        Long precioTotal,
        LocalDateTime fechaCompra
) {
    public static BoletaMensaje desde(Compra c) {
        return new BoletaMensaje(c.getId(), c.getEventoId(), c.getNombreEvento(), c.getFechaEvento(),
                c.getNombreCliente(), c.getEmailCliente(), c.getCantidadEntradas(),
                c.getPrecioUnitario(), c.getPrecioTotal(), c.getFechaCompra());
    }
}
