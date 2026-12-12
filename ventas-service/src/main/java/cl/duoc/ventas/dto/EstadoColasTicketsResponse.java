package cl.duoc.ventas.dto;

/** Semana 8: mensajes pendientes en las dos colas de tickets (GET /api/cola-tickets). */
public record EstadoColasTicketsResponse(
        String cola1,
        long cola1Pendientes,
        String cola2,
        long cola2Errores,
        String deadLetterExchange
) {
}
