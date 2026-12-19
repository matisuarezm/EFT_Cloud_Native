package cl.duoc.bff.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Mensaje que viaja por la cola "cola.compras" (en formato JSON). */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CompraMensaje {

    /** Id unico del mensaje (UUID): permite seguir la compra de punta a punta. */
    private String mensajeId;
    private Long eventoId;
    private Integer cantidad;
    private String nombreCliente;
    private String emailCliente;
    /** Usuario de Azure AD B2C que pidio la compra (sale del token). */
    private String usuario;
    private String fechaSolicitud;
}
