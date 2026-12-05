package cl.duoc.ventas.controller;

import cl.duoc.ventas.dto.BoletaMensaje;
import cl.duoc.ventas.dto.BoletaResponse;
import cl.duoc.ventas.dto.ConsumoResponse;
import cl.duoc.ventas.dto.EstadoColaResponse;
import cl.duoc.ventas.service.BoletaConsumidorService;
import cl.duoc.ventas.service.BoletaProductorService;
import cl.duoc.ventas.service.CompraService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Semana 7: endpoints de las boletas y la cola de RabbitMQ.
 *
 *   POST /api/compras                     -> (CompraController) guarda la compra y ENVIA la boleta a la cola
 *   POST /api/boletas/enviar/{compraId}   -> PRODUCTOR manual: (re)envia la boleta de una compra a la cola
 *   GET  /api/boletas/cola                -> cuantas boletas esperan en la cola
 *   POST /api/boletas/consumir            -> CONSUMIDOR: saca las boletas de la cola y las guarda en Oracle
 *   GET  /api/boletas                     -> boletas guardadas en la tabla BOLETAS
 *
 * Seguridad (SecurityConfig): GET -> gerente y vendedor; POST -> solo gerente.
 */
@RestController
@RequestMapping("/api/boletas")
public class BoletaController {

    private final BoletaProductorService productor;
    private final BoletaConsumidorService consumidor;
    private final CompraService compraService;

    public BoletaController(BoletaProductorService productor, BoletaConsumidorService consumidor,
                            CompraService compraService) {
        this.productor = productor;
        this.consumidor = consumidor;
        this.compraService = compraService;
    }

    @PostMapping("/enviar/{compraId}")
    public ResponseEntity<Map<String, Object>> enviar(@PathVariable Long compraId) {
        // 404 si la compra no existe
        BoletaMensaje boleta = BoletaMensaje.desde(compraService.buscarEntidad(compraId));
        productor.enviar(boleta);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("mensaje", "Boleta enviada a la cola");
        body.put("compraId", compraId);
        body.put("boleta", boleta);
        // 202 Accepted: la boleta quedo en la cola; se guardara cuando se consuma
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(body);
    }

    @PostMapping("/consumir")
    public ConsumoResponse consumir(@RequestParam(defaultValue = "50") int maximo) {
        return consumidor.consumir(Math.max(1, Math.min(maximo, 500)));
    }

    @GetMapping("/cola")
    public EstadoColaResponse estadoCola() {
        return consumidor.estadoCola();
    }

    @GetMapping
    public List<BoletaResponse> listar() {
        return consumidor.listar();
    }
}
