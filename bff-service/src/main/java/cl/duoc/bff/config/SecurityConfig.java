package cl.duoc.bff.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Spring Security del BFF: "resource server" que valida el JWT de Azure AD B2C
 * (firma, emisor, audiencia y vencimiento) igual que eventos-service y ventas-service.
 *
 * Roles (claim extension_consultaRole), los mismos de la Semana 8:
 *   - gerente : usa todos los endpoints del BFF (comprar, procesar la cola, ver colas).
 *   - vendedor: no usa el BFF (solo descarga tickets en ventas-service) -> 403.
 * Sin token -> 401.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    static final String GERENTE = "gerente";

    @Value("${app.security.claim-rol}")
    private String claimRol;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // Healthcheck de Docker: sin token
                        .requestMatchers("/actuator/health/**", "/actuator/info").permitAll()
                        // Todo el BFF: solo gerente
                        .anyRequest().hasRole(GERENTE))
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())));
        return http.build();
    }

    /** Los permisos salen del claim de rol de Azure (y no de "scope"). */
    @Bean
    public JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(new RolAzureConverter(claimRol));
        return converter;
    }
}
