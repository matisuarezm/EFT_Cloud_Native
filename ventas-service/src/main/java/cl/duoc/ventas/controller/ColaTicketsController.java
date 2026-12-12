package cl.duoc.ventas.controller;

import cl.duoc.ventas.dto.ConsumoTicketsResponse;
import cl.duoc.ventas.dto.EstadoColasTicketsResponse;
import cl.duoc.ventas.dto.MensajeErrorResponse;
import cl.duoc.ventas.dto.TicketMensaje;
import cl.duoc.ventas.dto.TicketProcesadoResponse;
import cl.duoc.ventas.service.TicketColaConsumidor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Semana 8: endpoints de las colas de tickets.
 *
 *   GET  /api/cola-tickets               -> mensajes pendientes en la cola 1 y en la cola 2
 *   POST /api/cola-tickets/consumir      -> CONSUMIDOR: cola 1 -> tabla TICKETS_PROCESADOS (errores -> cola 2)
 *   GET  /api/cola-tickets/procesados    -> registros guardados en TICKETS_PROCESADOS
 *   GET  /api/cola-tickets/errores       -> mensajes con error almacenados en la cola 2 (sin sacarlos)
 *   POST /api/cola-tickets/simular-error -> envia a la cola 1 un mensaje incompleto (prueba de la cola 2)
 *
 * Los mensajes llegan a la cola 1 desde las operaciones de tickets (TicketService).
 * Seguridad: solo rol gerente (el vendedor solo puede descargar tickets).
 */
@RestController
@RequestMapping("/api/cola-tickets")
public class ColaTicketsController {

    private final TicketColaConsumidor consumidor;

    public ColaTicketsController(TicketColaConsumidor consumidor) {
        this.consumidor = consumidor;
    }

    @GetMapping
    public EstadoColasTicketsResponse estado() {
        return consumidor.estado();
    }

    @PostMapping("/consumir")
    public ConsumoTicketsResponse consumir(@RequestParam(defaultValue = "50") int maximo) {
        return consumidor.consumir(Math.max(1, Math.min(maximo, 500)));
    }

    @GetMapping("/procesados")
    public List<TicketProcesadoResponse> procesados() {
        return consumidor.procesados();
    }

    @GetMapping("/errores")
    public List<MensajeErrorResponse> errores(@RequestParam(defaultValue = "20") int maximo) {
        return consumidor.errores(Math.max(1, Math.min(maximo, 200)));
    }

    @PostMapping("/simular-error")
    public ResponseEntity<Map<String, Object>> simularError() {
        TicketMensaje mensaje = consumidor.simularError();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("mensaje", "Mensaje incompleto enviado a la cola 1; al consumirlo sera rechazado y movido a la cola 2");
        body.put("mensajeId", mensaje.mensajeId());
        body.put("contenido", mensaje);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(body);
    }
}
