package cl.duoc.bff.client;

import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import com.fasterxml.jackson.databind.JsonNode;

import cl.duoc.bff.dto.CompraMensaje;

/**
 * Cliente HTTP hacia los microservicios de la Semana 8 (red interna de Docker):
 *   - eventos-service: http://eventos-service:8081
 *   - ventas-service : http://ventas-service:8082
 *
 * Reenvia el MISMO token del usuario (Authorization: Bearer ...), asi cada microservicio
 * vuelve a validar el JWT y el rol con su propio Spring Security.
 * Si un microservicio responde un error (4xx/5xx), RestClient lanza RestClientResponseException.
 */
@Component
public class BackendClient {

    private final RestClient eventos;
    private final RestClient ventas;

    public BackendClient(RestClient.Builder builder,
                         @Value("${app.eventos.url}") String urlEventos,
                         @Value("${app.ventas.url}") String urlVentas) {
        this.eventos = builder.clone().baseUrl(urlEventos).build();
        this.ventas = builder.clone().baseUrl(urlVentas).build();
    }

    /** GET /api/eventos de eventos-service. */
    public JsonNode listarEventos() {
        return eventos.get().uri("/api/eventos")
                .header(HttpHeaders.AUTHORIZATION, token())
                .retrieve().body(JsonNode.class);
    }

    /** POST /api/compras de ventas-service: registra la compra y devuelve el resumen. */
    public JsonNode crearCompra(CompraMensaje mensaje) {
        Map<String, Object> cuerpo = Map.of(
                "eventoId", mensaje.getEventoId(),
                "cantidad", mensaje.getCantidad(),
                "nombreCliente", mensaje.getNombreCliente(),
                "emailCliente", mensaje.getEmailCliente());
        return ventas.post().uri("/api/compras")
                .header(HttpHeaders.AUTHORIZATION, token())
                .contentType(MediaType.APPLICATION_JSON)
                .body(cuerpo)
                .retrieve().body(JsonNode.class);
    }

    /** POST /api/compras/{id}/tickets de ventas-service: genera los tickets (EFS -> S3). */
    public JsonNode generarTickets(Long idCompra) {
        return ventas.post().uri("/api/compras/{id}/tickets", idCompra)
                .header(HttpHeaders.AUTHORIZATION, token())
                .retrieve().body(JsonNode.class);
    }

    /** Token del usuario que hizo la peticion al BFF. */
    private String token() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken jwtAuth) {
            return "Bearer " + jwtAuth.getToken().getTokenValue();
        }
        throw new IllegalStateException("La peticion no trae un token JWT");
    }
}
