package cl.duoc.bff.util;

import java.util.List;

import org.springframework.security.oauth2.jwt.Jwt;

/** Ayudas para leer el usuario y los roles del token de Azure AD B2C. */
public final class UsuarioToken {

    private UsuarioToken() {
    }

    /** Correo del usuario: claim "emails" del user flow (o name / sub si no viene). */
    public static String usuario(Jwt jwt) {
        if (jwt == null) {
            return "desconocido";
        }
        List<String> emails = jwt.getClaimAsStringList("emails");
        if (emails != null && !emails.isEmpty()) {
            return emails.get(0);
        }
        for (String claim : List.of("email", "name", "sub")) {
            String valor = jwt.getClaimAsString(claim);
            if (valor != null && !valor.isBlank()) {
                return valor;
            }
        }
        return "desconocido";
    }
}
