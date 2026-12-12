package cl.duoc.ventas.dto;

import java.util.List;

/**
 * Semana 8: resultado de POST /api/cola-tickets/consumir.
 *
 * @param mensajesLeidos   mensajes sacados de la cola 1
 * @param guardados        registros nuevos en TICKETS_PROCESADOS
 * @param duplicados       mensajes ya guardados antes (mismo mensajeId): se descartan
 * @param enviadosACola2   mensajes rechazados: RabbitMQ los movio a la cola 2 (dead-letter)
 * @param registros        filas guardadas en esta llamada
 * @param errores          motivo de cada mensaje enviado a la cola 2
 */
public record ConsumoTicketsResponse(
        int mensajesLeidos,
        int guardados,
        int duplicados,
        int enviadosACola2,
        List<TicketProcesadoResponse> registros,
        List<String> errores
) {
}
