package cl.duoc.ventas.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * Semana 7: boleta (resumen de compra) recibida desde la cola de RabbitMQ.
 * Se guarda en la tabla nueva BOLETAS de Oracle Cloud (Hibernate la crea con ddl-auto=update).
 * COMPRA_ID es unico: una compra tiene una sola boleta, aunque el mensaje llegue dos veces.
 */
@Entity
@Table(name = "BOLETAS")
public class Boleta {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "COMPRA_ID", nullable = false, unique = true)
    private Long compraId;

    @Column(name = "EVENTO_ID", nullable = false)
    private Long eventoId;

    @Column(name = "NOMBRE_EVENTO", nullable = false, length = 150)
    private String nombreEvento;

    @Column(name = "FECHA_EVENTO")
    private LocalDateTime fechaEvento;

    @Column(name = "NOMBRE_CLIENTE", nullable = false, length = 120)
    private String nombreCliente;

    @Column(name = "EMAIL_CLIENTE", nullable = false, length = 150)
    private String emailCliente;

    @Column(name = "CANTIDAD_ENTRADAS", nullable = false)
    private Integer cantidadEntradas;

    @Column(name = "PRECIO_UNITARIO", nullable = false)
    private Long precioUnitario;

    @Column(name = "PRECIO_TOTAL", nullable = false)
    private Long precioTotal;

    @Column(name = "FECHA_COMPRA")
    private LocalDateTime fechaCompra;

    /** Momento en que el consumidor la saco de la cola y la guardo. */
    @Column(name = "FECHA_REGISTRO", nullable = false)
    private LocalDateTime fechaRegistro;

    public Boleta() {
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getCompraId() { return compraId; }
    public void setCompraId(Long compraId) { this.compraId = compraId; }

    public Long getEventoId() { return eventoId; }
    public void setEventoId(Long eventoId) { this.eventoId = eventoId; }

    public String getNombreEvento() { return nombreEvento; }
    public void setNombreEvento(String nombreEvento) { this.nombreEvento = nombreEvento; }

    public LocalDateTime getFechaEvento() { return fechaEvento; }
    public void setFechaEvento(LocalDateTime fechaEvento) { this.fechaEvento = fechaEvento; }

    public String getNombreCliente() { return nombreCliente; }
    public void setNombreCliente(String nombreCliente) { this.nombreCliente = nombreCliente; }

    public String getEmailCliente() { return emailCliente; }
    public void setEmailCliente(String emailCliente) { this.emailCliente = emailCliente; }

    public Integer getCantidadEntradas() { return cantidadEntradas; }
    public void setCantidadEntradas(Integer cantidadEntradas) { this.cantidadEntradas = cantidadEntradas; }

    public Long getPrecioUnitario() { return precioUnitario; }
    public void setPrecioUnitario(Long precioUnitario) { this.precioUnitario = precioUnitario; }

    public Long getPrecioTotal() { return precioTotal; }
    public void setPrecioTotal(Long precioTotal) { this.precioTotal = precioTotal; }

    public LocalDateTime getFechaCompra() { return fechaCompra; }
    public void setFechaCompra(LocalDateTime fechaCompra) { this.fechaCompra = fechaCompra; }

    public LocalDateTime getFechaRegistro() { return fechaRegistro; }
    public void setFechaRegistro(LocalDateTime fechaRegistro) { this.fechaRegistro = fechaRegistro; }
}
