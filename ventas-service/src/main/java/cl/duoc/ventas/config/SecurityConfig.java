package cl.duoc.ventas.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Semana 5: seguridad del microservicio con Spring Security.
 *
 * El servicio funciona como "resource server" OAuth2: no tiene usuarios ni contrasenas propias,
 * solo acepta peticiones que traen un token JWT valido emitido por el IDaaS (Azure AD B2C).
 *
 * Por cada peticion, el filtro BearerTokenAuthenticationFilter lee el header
 * "Authorization: Bearer <token>" y valida:
 *   - la firma, con las claves publicas del emisor (se descargan desde el issuer-uri),
 *   - el emisor (claim iss) = spring.security.oauth2.resourceserver.jwt.issuer-uri,
 *   - la audiencia (claim aud) = spring.security.oauth2.resourceserver.jwt.audiences,
 *   - que no este vencido (claim exp).
 * Si falta el token o no es valido, responde 401 antes de llegar al controller.
 *
 * Asi la API queda protegida dos veces: en AWS API Gateway (autorizador JWT, Semana 4)
 * y aqui, aunque alguien llame directo a la IP de la EC2 sin pasar por el Gateway.
 *
 * Semana 6: ademas de autenticar, se AUTORIZA por rol (claim extension_consultaRole del token).
 * Semana 8 (requisito de la sumativa): 2 roles
 *   - vendedor: SOLO puede usar el endpoint de descargar tickets (GET /api/tickets/descargar).
 *   - gerente : puede usar todos los demas endpoints (y tambien descargar).
 * Sin token -> 401 (no autenticado). Token valido pero sin el rol necesario -> 403 (prohibido).
 * El API Gateway solo comprueba que el token sea valido; la decision por rol se toma aqui.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    /** Roles que vienen en el token (valores del atributo consultaRole en Azure). */
    static final String GERENTE = "gerente";
    static final String VENDEDOR = "vendedor";

    /** Nombre del claim con el rol (application.properties -> app.security.claim-rol). */
    @Value("${app.security.claim-rol}")
    private String claimRol;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                // API REST sin formularios ni cookies: CSRF no aplica
                .csrf(csrf -> csrf.disable())
                // Sin sesion: cada peticion debe traer su propio token (stateless)
                .sessionManagement(sesion -> sesion.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // Healthcheck de Docker Compose y del pipeline: debe responder sin token
                        .requestMatchers("/actuator/health/**", "/actuator/info").permitAll()
                        // Semana 8: descargar tickets por usuario o evento -> gerente y vendedor
                        .requestMatchers(HttpMethod.GET, "/api/tickets/descargar").hasAnyRole(GERENTE, VENDEDOR)
                        // Todos los demas endpoints -> solo gerente (el vendedor recibe 403)
                        .anyRequest().hasRole(GERENTE))
                // Valida el JWT (firma, iss, aud, exp) y le asigna el rol con jwtAuthenticationConverter()
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())));
        return http.build();
    }

    /**
     * Le indica a Spring Security que los permisos del usuario salen del claim de rol de Azure
     * (y no de "scope", que es lo que usa por defecto).
     */
    @Bean
    public JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(new RolAzureConverter(claimRol));
        return converter;
    }
}
