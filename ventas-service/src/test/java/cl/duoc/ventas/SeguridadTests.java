package cl.duoc.ventas;

import cl.duoc.ventas.config.RolAzureConverter;
import cl.duoc.ventas.client.EventosClient;
import cl.duoc.ventas.service.AlmacenamientoS3Service;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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

    // Igual que en las otras pruebas: no se llama a eventos-service ni a S3 reales
    @MockBean
    EventosClient eventosClient;

    @MockBean
    AlmacenamientoS3Service almacenamientoS3;

    /** Token simulado con el claim de rol de Azure AD B2C. */
    private static RequestPostProcessor conRol(String rol) {
        return jwt()
                .jwt(token -> token.claim("extension_consultaRole", rol))
                .authorities(new RolAzureConverter("extension_consultaRole"));
    }

    @Test
    void sinTokenResponde401() throws Exception {
        mvc.perform(get("/api/compras"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void gerentePuedeConsultar() throws Exception {
        mvc.perform(get("/api/compras").with(conRol("gerente")))
                .andExpect(status().isOk());
    }

    @Test
    void vendedorPuedeDescargarTickets() throws Exception {
        // Semana 8: el vendedor SOLO puede descargar tickets. Pasa la seguridad y llega al controller
        // (404 porque no hay tickets de ese evento en la base de pruebas, pero no 403)
        mvc.perform(get("/api/tickets/descargar").param("eventoId", "999").with(conRol("vendedor")))
                .andExpect(status().isNotFound());
    }

    @Test
    void vendedorNoPuedeConsultarOtrosEndpoints() throws Exception {
        mvc.perform(get("/api/compras").with(conRol("vendedor")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/estadisticas/eventos").with(conRol("vendedor")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/cola-tickets").with(conRol("vendedor")))
                .andExpect(status().isForbidden());
    }

    @Test
    void rolSinImportarMayusculas() throws Exception {
        mvc.perform(get("/api/tickets/descargar").param("eventoId", "999").with(conRol("Vendedor")))
                .andExpect(status().isNotFound());
    }

    @Test
    void tokenSinRolResponde403() throws Exception {
        // Token valido (autenticado) pero sin el claim de rol: no tiene permisos
        mvc.perform(get("/api/compras").with(jwt()))
                .andExpect(status().isForbidden());
    }

    @Test
    void vendedorNoPuedeModificar() throws Exception {
        // El vendedor solo consulta: un DELETE responde 403 antes de llegar al controller
        mvc.perform(delete("/api/tickets/1").with(conRol("vendedor")))
                .andExpect(status().isForbidden());
    }

    @Test
    void vendedorNoPuedeGenerarTickets() throws Exception {
        mvc.perform(post("/api/compras/1/tickets").with(conRol("vendedor")))
                .andExpect(status().isForbidden());
    }

    @Test
    void resumenSinTokenResponde401() throws Exception {
        mvc.perform(get("/api/compras/1/resumen/s3"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void healthCheckNoExigeToken() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk());
    }
}
