package cl.duoc.bff.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.JsonNode;

import cl.duoc.bff.client.BackendClient;
import cl.duoc.bff.dto.CompraRequest;
import cl.duoc.bff.dto.CompraResponse;
import cl.duoc.bff.dto.EstadoColasResponse;
import cl.duoc.bff.dto.MensajeDlqResponse;
import cl.duoc.bff.dto.ProcesamientoResponse;
import cl.duoc.bff.service.CompraConsumidorService;
import cl.duoc.bff.service.CompraService;
import cl.duoc.bff.util.UsuarioToken;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Endpoints del BFF (los 2 que pide la EFT estan marcados):
 *   GET  /api/bff/eventos           -> eventos disponibles (desde eventos-service)
 *   POST /api/bff/compras           -> PRODUCE: envia la compra a cola.compras (202)
 *   POST /api/bff/compras/procesar  -> CONSUME: lee la cola, registra la compra y genera los tickets
 *   GET  /api/bff/colas             -> mensajes en la cola y en la DLQ
 *   GET  /api/bff/colas/errores     -> mensajes de la DLQ con su motivo
 */
@Slf4j
@RestController
@RequestMapping("/api/bff")
@RequiredArgsConstructor
public class BffController {

    private final CompraService compraService;
    private final CompraConsumidorService consumidorService;
    private final BackendClient backendClient;

    @GetMapping("/eventos")
    public JsonNode eventos() {
        return backendClient.listarEventos();
    }

    /** ENDPOINT 1 (productor). */
    @PostMapping("/compras")
    public ResponseEntity<CompraResponse> comprar(@Valid @RequestBody CompraRequest request,
                                                  @AuthenticationPrincipal Jwt jwt) {
        log.info("Solicitud de compra recibida: Evento={}, Cantidad={}", request.getEventoId(), request.getCantidad());
        CompraResponse response = compraService.procesarCompra(request, UsuarioToken.usuario(jwt));
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(response);
    }

    /** ENDPOINT 2 (consumidor). */
    @PostMapping("/compras/procesar")
    public ProcesamientoResponse procesar(@RequestParam(defaultValue = "10") int maximo) {
        return consumidorService.procesar(Math.max(1, Math.min(maximo, 50)));
    }

    @GetMapping("/colas")
    public EstadoColasResponse colas() {
        return consumidorService.estado();
    }

    @GetMapping("/colas/errores")
    public List<MensajeDlqResponse> errores(@RequestParam(defaultValue = "20") int maximo) {
        return consumidorService.errores(Math.max(1, Math.min(maximo, 100)));
    }
}
