package cl.duoc.eventos;

import cl.duoc.eventos.config.RolAzureConverter;
import org.springframework.http.MediaType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Semana 5 y 6: comprueba la configuracion de Spring Security (SecurityConfig).
 *
 * jwt() simula un token ya validado, sin llamar a Azure. Con conRol(...) el token trae el claim
 * "extension_consultaRole" y se convierte en permiso con el MISMO RolAzureConverter de la aplicacion,
 * asi se prueba la regla completa: claim del token -> rol -> 200 / 403.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SeguridadTests {

    @Autowired
    MockMvc mvc;

    /** Token simulado con el claim de rol de Azure AD B2C. */
    private static RequestPostProcessor conRol(String rol) {
        return jwt()
                .jwt(token -> token.claim("extension_consultaRole", rol))
                .authorities(new RolAzureConverter("extension_consultaRole"));
    }

    @Test
    void sinTokenResponde401() throws Exception {
        mvc.perform(get("/api/eventos"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void gerentePuedeConsultar() throws Exception {
        mvc.perform(get("/api/eventos").with(conRol("gerente")))
                .andExpect(status().isOk());
    }

    @Test
    void vendedorNoPuedeConsultarEventos() throws Exception {
        // Semana 8: el vendedor solo puede descargar tickets (endpoint de ventas-service)
        mvc.perform(get("/api/eventos").with(conRol("vendedor")))
                .andExpect(status().isForbidden());
    }

    @Test
    void rolSinImportarMayusculas() throws Exception {
        mvc.perform(get("/api/eventos").with(conRol("Gerente")))
                .andExpect(status().isOk());
    }

    @Test
    void tokenSinRolResponde403() throws Exception {
        // Token valido (autenticado) pero sin el claim de rol: no tiene permisos
        mvc.perform(get("/api/eventos").with(jwt()))
                .andExpect(status().isForbidden());
    }

    @Test
    void vendedorNoPuedeModificar() throws Exception {
        // El vendedor solo consulta: un POST responde 403 antes de llegar al controller
        mvc.perform(post("/api/eventos").contentType(MediaType.APPLICATION_JSON).content("{}").with(conRol("vendedor")))
                .andExpect(status().isForbidden());
    }

    @Test
    void healthCheckNoExigeToken() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk());
    }
}
