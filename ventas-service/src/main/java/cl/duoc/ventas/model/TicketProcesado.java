package cl.duoc.ventas.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * Semana 8: registro de cada mensaje de ticket consumido desde la COLA 1.
 * Tabla nueva TICKETS_PROCESADOS (distinta a COMPRAS, TICKETS y BOLETAS de las semanas anteriores);
 * Hibernate la crea con ddl-auto=update. Guarda el historial de operaciones de cada ticket.
 */
@Entity
@Table(name = "TICKETS_PROCESADOS")
public class TicketProcesado {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Unico: si el mismo mensaje llega dos veces, se guarda una sola vez. */
    @Column(name = "MENSAJE_ID", nullable = false, unique = true, length = 36)
    private String mensajeId;

    @Column(nullable = false, length = 20)
    private String operacion;

    @Column(name = "TICKET_ID", nullable = false)
    private Long ticketId;

    @Column(nullable = false, length = 40)
    private String codigo;

    @Column(name = "COMPRA_ID")
    private Long compraId;

    @Column(name = "EVENTO_ID")
    private Long eventoId;

    @Column(name = "NOMBRE_EVENTO", length = 150)
    private String nombreEvento;

    @Column(length = 150)
    private String usuario;

    @Column(name = "NOMBRE_ASISTENTE", length = 120)
    private String nombreAsistente;

    @Column(length = 40)
    private String sector;

    @Column(name = "NUMERO_ENTRADA")
    private Integer numeroEntrada;

    private Long precio;

    @Column(name = "ESTADO_TICKET", length = 20)
    private String estadoTicket;

    @Column(name = "RUTA_ARCHIVO", length = 300)
    private String rutaArchivo;

    /** Cuando ocurrio la operacion en el sistema de tickets. */
    @Column(name = "FECHA_OPERACION")
    private LocalDateTime fechaOperacion;

    /** Cuando el consumidor saco el mensaje de la cola 1 y lo guardo. */
    @Column(name = "FECHA_REGISTRO", nullable = false)
    private LocalDateTime fechaRegistro;

    public TicketProcesado() {
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getMensajeId() { return mensajeId; }
    public void setMensajeId(String mensajeId) { this.mensajeId = mensajeId; }
    public String getOperacion() { return operacion; }
    public void setOperacion(String operacion) { this.operacion = operacion; }
    public Long getTicketId() { return ticketId; }
    public void setTicketId(Long ticketId) { this.ticketId = ticketId; }
    public String getCodigo() { return codigo; }
    public void setCodigo(String codigo) { this.codigo = codigo; }
    public Long getCompraId() { return compraId; }
    public void setCompraId(Long compraId) { this.compraId = compraId; }
    public Long getEventoId() { return eventoId; }
    public void setEventoId(Long eventoId) { this.eventoId = eventoId; }
    public String getNombreEvento() { return nombreEvento; }
    public void setNombreEvento(String nombreEvento) { this.nombreEvento = nombreEvento; }
    public String getUsuario() { return usuario; }
    public void setUsuario(String usuario) { this.usuario = usuario; }
    public String getNombreAsistente() { return nombreAsistente; }
    public void setNombreAsistente(String nombreAsistente) { this.nombreAsistente = nombreAsistente; }
    public String getSector() { return sector; }
    public void setSector(String sector) { this.sector = sector; }
    public Integer getNumeroEntrada() { return numeroEntrada; }
    public void setNumeroEntrada(Integer numeroEntrada) { this.numeroEntrada = numeroEntrada; }
    public Long getPrecio() { return precio; }
    public void setPrecio(Long precio) { this.precio = precio; }
    public String getEstadoTicket() { return estadoTicket; }
    public void setEstadoTicket(String estadoTicket) { this.estadoTicket = estadoTicket; }
    public String getRutaArchivo() { return rutaArchivo; }
    public void setRutaArchivo(String rutaArchivo) { this.rutaArchivo = rutaArchivo; }
    public LocalDateTime getFechaOperacion() { return fechaOperacion; }
    public void setFechaOperacion(LocalDateTime fechaOperacion) { this.fechaOperacion = fechaOperacion; }
    public LocalDateTime getFechaRegistro() { return fechaRegistro; }
    public void setFechaRegistro(LocalDateTime fechaRegistro) { this.fechaRegistro = fechaRegistro; }
}
