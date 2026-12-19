package cl.duoc.bff.dto;

/** Cantidad de mensajes esperando en la cola de compras y en su DLQ. */
public record EstadoColasResponse(String cola, long pendientes, String dlq, long enDlq) {
}
