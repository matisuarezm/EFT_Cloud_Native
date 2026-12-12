package cl.duoc.ventas.dto;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Semana 8: un mensaje de la cola 2 (GET /api/cola-tickets/errores).
 *
 * @param origen    "productor": la operacion del ticket fallo y se envio directo a la cola 2;
 *                  "consumidor (dead-letter)": el consumidor lo rechazo y RabbitMQ lo movio a la cola 2
 * @param motivo    descripcion del error
 * @param contenido el mensaje tal como esta en la cola (JSON)
 */
public record MensajeErrorResponse(
        String origen,
        String motivo,
        JsonNode contenido
) {
}
