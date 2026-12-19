package cl.duoc.bff.dto;

/** Mensaje que no se pudo procesar y se envio a la DLQ, con el motivo. */
public record ErrorProcesamiento(String mensajeId, String motivo) {
}
