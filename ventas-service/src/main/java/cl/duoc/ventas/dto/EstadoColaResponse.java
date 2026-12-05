package cl.duoc.ventas.dto;

/** Semana 7: estado de la cola (GET /api/boletas/cola). */
public record EstadoColaResponse(
        String cola,
        String exchange,
        String routingKey,
        long mensajesPendientes,
        int consumidores
) {
}
