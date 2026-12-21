package com.smr.template.config;

import java.util.Collection;
import java.util.List;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Convierte el claim {@code roles} del token de usuario de M01 en roles {@code ROLE_smr-<role>} (ADR-029 §3.4;
 * reemplaza a {@code cognito:groups} de ADR-015 §3.3). Solo se aplica a los tokens de M01: los de Cognito no dan
 * roles aunque traigan el claim.
 *
 * <p>Solo se toman los roles con prefijo {@code smr-}.
 */
final class RolesAuthoritiesConverter implements Converter<Jwt, Collection<GrantedAuthority>> {

    static final String ROLES_CLAIM = "roles";
    static final String SMR_ROLE_PREFIX = "smr-";
    static final String ROLE_PREFIX = "ROLE_";

    @Override
    public Collection<GrantedAuthority> convert(Jwt jwt) {
        List<String> roles = jwt.getClaimAsStringList(ROLES_CLAIM);
        if (roles == null) {
            return List.of();
        }
        return roles.stream()
                .filter(role -> role.startsWith(SMR_ROLE_PREFIX))
                .<GrantedAuthority>map(role -> new SimpleGrantedAuthority(ROLE_PREFIX + role))
                .toList();
    }
}
