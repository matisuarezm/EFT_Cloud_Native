package cl.duoc.bff.config;

import java.util.Collection;
import java.util.List;
import java.util.Locale;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Convierte el claim "extension_consultaRole" del token de Azure AD B2C
 * en ROLE_gerente / ROLE_vendedor para Spring Security.
 */
public class RolAzureConverter implements Converter<Jwt, Collection<GrantedAuthority>> {

    private final String claimRol;

    public RolAzureConverter(String claimRol) {
        this.claimRol = claimRol;
    }

    @Override
    public Collection<GrantedAuthority> convert(Jwt jwt) {
        String rol = jwt.getClaimAsString(claimRol);
        if (rol == null || rol.isBlank()) {
            return List.of();
        }
        return List.of(new SimpleGrantedAuthority("ROLE_" + rol.trim().toLowerCase(Locale.ROOT)));
    }
}
