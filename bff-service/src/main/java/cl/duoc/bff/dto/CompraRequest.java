package cl.duoc.bff.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Lo que envia el cliente al comprar: evento, cantidad de entradas y sus datos. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CompraRequest {

    @NotNull(message = "Debe indicar el id del evento")
    private Long eventoId;

    @NotNull(message = "Debe indicar la cantidad de entradas")
    @Min(value = 1, message = "Debe comprar al menos 1 entrada")
    @Max(value = 10, message = "Maximo 10 entradas por compra")
    private Integer cantidad;

    @NotBlank(message = "El nombre del cliente es obligatorio")
    @Size(max = 120)
    private String nombreCliente;

    @NotBlank(message = "El email del cliente es obligatorio")
    @Email(message = "El email no tiene un formato valido")
    @Size(max = 150)
    private String emailCliente;
}
