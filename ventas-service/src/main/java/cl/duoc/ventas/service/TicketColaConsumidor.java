package cl.duoc.ventas.service;

import cl.duoc.ventas.dto.ConsumoTicketsResponse;
import cl.duoc.ventas.dto.EstadoColasTicketsResponse;
import cl.duoc.ventas.dto.MensajeErrorResponse;
import cl.duoc.ventas.dto.TicketMensaje;
import cl.duoc.ventas.dto.TicketProcesadoResponse;
import cl.duoc.ventas.model.TicketProcesado;
import cl.duoc.ventas.repository.TicketProcesadoRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.GetResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.QueueInformation;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Semana 8: CONSUMIDOR de la COLA 1. Lo ejecuta el endpoint POST /api/cola-tickets/consumir.
 *
 * Por cada mensaje de tickets.queue:
 *   1. basicGet(autoAck=false): RabbitMQ lo entrega pero no lo borra.
 *   2. Valida el mensaje y lo guarda en la tabla TICKETS_PROCESADOS de Oracle.
 *   3. basicAck: recien ahora RabbitMQ lo borra de la cola 1.
 * Si algo falla (JSON invalido, datos incompletos, error en Oracle): basicReject(requeue=false).
 * Como la cola 1 tiene un dead letter exchange, RabbitMQ mueve ese mensaje a la COLA 2.
 */
@Service
public class TicketColaConsumidor {

    private static final Logger log = LoggerFactory.getLogger(TicketColaConsumidor.class);

    /** Operaciones validas del sistema de tickets. */
    private static final Set<String> OPERACIONES = Set.of("GENERADO", "SUBIDO_S3", "MODIFICADO", "ELIMINADO");

    private final RabbitTemplate rabbitTemplate;
    private final AmqpAdmin amqpAdmin;
    private final TicketProcesadoRepository repository;
    private final ObjectMapper objectMapper;
    private final TicketColaProductor productor;

    @Value("${app.rabbitmq.tickets.queue}")
    private String cola1;

    @Value("${app.rabbitmq.tickets.error-queue}")
    private String cola2;

    @Value("${app.rabbitmq.tickets.dlx}")
    private String dlx;

    public TicketColaConsumidor(RabbitTemplate rabbitTemplate, AmqpAdmin amqpAdmin,
                                TicketProcesadoRepository repository, ObjectMapper objectMapper,
                                TicketColaProductor productor) {
        this.rabbitTemplate = rabbitTemplate;
        this.amqpAdmin = amqpAdmin;
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.productor = productor;
    }

    private enum Tipo { GUARDADO, DUPLICADO, ERROR }

    private record Resultado(Tipo tipo, TicketProcesado registro, String motivo) {
    }

    // ------------------------------------------------------------------ consumir cola 1

    public ConsumoTicketsResponse consumir(int maximo) {
        int leidos = 0, guardados = 0, duplicados = 0, aCola2 = 0;
        List<TicketProcesadoResponse> registros = new ArrayList<>();
        List<String> errores = new ArrayList<>();

        for (int i = 0; i < maximo; i++) {
            Resultado resultado = rabbitTemplate.execute(canal -> {
                GetResponse mensaje = canal.basicGet(cola1, false);
                if (mensaje == null) {
                    return null;                                   // la cola 1 esta vacia
                }
                long tag = mensaje.getEnvelope().getDeliveryTag();
                try {
                    TicketMensaje ticket = objectMapper.readValue(mensaje.getBody(), TicketMensaje.class);
                    Resultado r = guardar(ticket);
                    canal.basicAck(tag, false);                    // ok: se borra de la cola 1
                    return r;
                } catch (Exception e) {
                    // requeue=false + dead letter exchange => RabbitMQ lo mueve a la cola 2
                    canal.basicReject(tag, false);
                    String motivo = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                    log.warn("Mensaje rechazado, enviado a {}: {}", cola2, motivo);
                    return new Resultado(Tipo.ERROR, null, motivo);
                }
            });

            if (resultado == null) {
                break;
            }
            leidos++;
            switch (resultado.tipo()) {
                case GUARDADO -> {
                    guardados++;
                    registros.add(TicketProcesadoResponse.desde(resultado.registro()));
                }
                case DUPLICADO -> duplicados++;
                case ERROR -> {
                    aCola2++;
                    errores.add(resultado.motivo());
                }
            }
        }
        log.info("Consumo de {}: {} leidos, {} guardados, {} duplicados, {} a la cola 2",
                cola1, leidos, guardados, duplicados, aCola2);
        return new ConsumoTicketsResponse(leidos, guardados, duplicados, aCola2, registros, errores);
    }

    /** Valida el mensaje y lo guarda en TICKETS_PROCESADOS. Lanza excepcion si el mensaje no es valido. */
    private Resultado guardar(TicketMensaje m) {
        if (m.mensajeId() == null || m.mensajeId().isBlank()) {
            throw new IllegalArgumentException("Mensaje sin mensajeId");
        }
        if (m.ticketId() == null || m.codigo() == null || m.codigo().isBlank()) {
            throw new IllegalArgumentException("Mensaje " + m.mensajeId() + " sin datos del ticket (ticketId/codigo)");
        }
        if (m.operacion() == null || !OPERACIONES.contains(m.operacion())) {
            throw new IllegalArgumentException("Operacion invalida: " + m.operacion());
        }
        if (repository.existsByMensajeId(m.mensajeId())) {
            return new Resultado(Tipo.DUPLICADO, null, null);
        }
        TicketProcesado t = new TicketProcesado();
        t.setMensajeId(m.mensajeId());
        t.setOperacion(m.operacion());
        t.setTicketId(m.ticketId());
        t.setCodigo(m.codigo());
        t.setCompraId(m.compraId());
        t.setEventoId(m.eventoId());
        t.setNombreEvento(m.evento());
        t.setUsuario(m.usuario());
        t.setNombreAsistente(m.nombreAsistente());
        t.setSector(m.sector());
        t.setNumeroEntrada(m.numeroEntrada());
        t.setPrecio(m.precio());
        t.setEstadoTicket(m.estado());
        t.setRutaArchivo(m.rutaArchivo());
        t.setFechaOperacion(m.fechaOperacion());
        t.setFechaRegistro(LocalDateTime.now());
        TicketProcesado guardado = repository.save(t);
        log.info("Ticket {} ({}) guardado en TICKETS_PROCESADOS", guardado.getCodigo(), guardado.getOperacion());
        return new Resultado(Tipo.GUARDADO, guardado, null);
    }

    // ------------------------------------------------------------------ ver la cola 2

    /**
     * Muestra los mensajes de la cola 2 SIN sacarlos: los lee sin ack y al final los devuelve
     * a la cola con basicNack(requeue=true), igual que "Nack message requeue true" en la interfaz.
     */
    public List<MensajeErrorResponse> errores(int maximo) {
        List<MensajeErrorResponse> lista = rabbitTemplate.execute(canal -> {
            List<MensajeErrorResponse> encontrados = new ArrayList<>();
            long ultimoTag = 0;
            for (int i = 0; i < maximo; i++) {
                GetResponse mensaje = canal.basicGet(cola2, false);
                if (mensaje == null) {
                    break;
                }
                ultimoTag = mensaje.getEnvelope().getDeliveryTag();
                encontrados.add(describir(mensaje));
            }
            if (ultimoTag > 0) {
                canal.basicNack(ultimoTag, true, true);   // todos vuelven a la cola 2
            }
            return encontrados;
        });
        return lista == null ? List.of() : lista;
    }

    private MensajeErrorResponse describir(GetResponse mensaje) {
        JsonNode contenido;
        try {
            contenido = objectMapper.readTree(mensaje.getBody());
        } catch (Exception e) {
            contenido = objectMapper.getNodeFactory().textNode(new String(mensaje.getBody()));
        }
        JsonNode error = contenido.path("error");
        if (error.isTextual() && !error.asText().isBlank()) {
            return new MensajeErrorResponse("productor", error.asText(), contenido);
        }
        // Llego por dead-letter: RabbitMQ agrega el header x-death con el motivo (rejected) y la cola de origen
        String motivo = "Rechazado por el consumidor";
        Map<String, Object> headers = mensaje.getProps() == null ? null : mensaje.getProps().getHeaders();
        if (headers != null && headers.get("x-death") instanceof List<?> muertes && !muertes.isEmpty()
                && muertes.get(0) instanceof Map<?, ?> muerte) {
            motivo = "Rechazado por el consumidor (x-death: " + muerte.get("reason") + " desde " + muerte.get("queue") + ")";
        }
        return new MensajeErrorResponse("consumidor (dead-letter)", motivo, contenido);
    }

    // ------------------------------------------------------------------ estado, registros y simulacion

    public EstadoColasTicketsResponse estado() {
        return new EstadoColasTicketsResponse(cola1, pendientes(cola1), cola2, pendientes(cola2), dlx);
    }

    private long pendientes(String cola) {
        QueueInformation info = amqpAdmin.getQueueInfo(cola);
        return info == null ? 0 : info.getMessageCount();
    }

    @Transactional(readOnly = true)
    public List<TicketProcesadoResponse> procesados() {
        return repository.findAllByOrderByFechaRegistroDesc().stream().map(TicketProcesadoResponse::desde).toList();
    }

    /**
     * Envia a la cola 1 un mensaje de ticket INCOMPLETO (sin ticketId), para demostrar el manejo de
     * errores: al consumirlo, el consumidor lo rechaza y RabbitMQ lo mueve a la cola 2.
     */
    public TicketMensaje simularError() {
        TicketMensaje invalido = new TicketMensaje(UUID.randomUUID().toString(), "GENERADO", null, "TK-SIMULADO",
                null, null, "Mensaje de prueba", null, null, null, null, null, null, null, null,
                LocalDateTime.now(), null);
        productor.enviarACola1(invalido);
        return invalido;
    }
}
