package cl.duoc.ventas.dto;

import java.util.List;

/**
 * Semana 7: resultado de POST /api/boletas/consumir.
 *
 * @param mensajesLeidos  mensajes que se sacaron de la cola
 * @param guardadas       boletas nuevas guardadas en Oracle
 * @param duplicadas      boletas que ya estaban guardadas (misma compra): se descartan
 * @param invalidas       mensajes con formato incorrecto: se descartan
 * @param boletas         boletas guardadas en esta llamada
 */
public record ConsumoResponse(
        int mensajesLeidos,
        int guardadas,
        int duplicadas,
        int invalidas,
        List<BoletaResponse> boletas
) {
}
