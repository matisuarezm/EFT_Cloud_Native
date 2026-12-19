package cl.duoc.bff.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Respuesta inmediata al producir: la compra quedo en la cola (estado PROCESANDO). */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CompraResponse {

    private String mensaje;
    private String mensajeId;
    private String cola;
    private String estado;
    private String timestamp;
}
