package cl.duoc.bff.dto;

import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Resultado de consumir la cola:
 *   - compras: por cada mensaje OK, el resumen de la compra (evento, entradas, precio unitario
 *              y total) y los tickets generados en S3.
 *   - errores: mensajes rechazados que quedaron en la DLQ.
 */
public record ProcesamientoResponse(int mensajesLeidos, int procesados, int enviadosADlq,
                                    List<JsonNode> compras, List<ErrorProcesamiento> errores) {
}
