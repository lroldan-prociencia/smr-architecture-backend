package com.smr.template.config;

import java.util.Collection;
import java.util.List;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;

/**
 * Convierte el claim {@code scope} del token de aplicación de Cognito en autoridades
 * {@code SCOPE_smr-<api>/<resource>:<action>}, solo con los scopes de esta API (ADR-029 §3.4). Como Cognito no emite
 * {@code aud}, el prefijo del scope hace de audiencia: un token válido con scopes solo de otra API no recibe
 * autoridades y {@code @PreAuthorize} responde {@code 403}. Solo se aplica a los tokens de Cognito.
 */
final class ApiScopesAuthoritiesConverter implements Converter<Jwt, Collection<GrantedAuthority>> {

    private static final String SCOPE_AUTHORITY_PREFIX = "SCOPE_";

    private final JwtGrantedAuthoritiesConverter scopes = new JwtGrantedAuthoritiesConverter();
    private final String authorityPrefix;

    ApiScopesAuthoritiesConverter(String scopePrefix) {
        this.authorityPrefix = SCOPE_AUTHORITY_PREFIX + scopePrefix;
    }

    @Override
    public Collection<GrantedAuthority> convert(Jwt jwt) {
        Collection<GrantedAuthority> all = scopes.convert(jwt);
        if (all == null) {
            return List.of();
        }
        return all.stream()
                .filter(authority -> authority.getAuthority() != null
                        && authority.getAuthority().startsWith(authorityPrefix))
                .toList();
    }
}
