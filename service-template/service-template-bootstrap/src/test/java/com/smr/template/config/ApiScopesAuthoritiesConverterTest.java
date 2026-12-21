package com.smr.template.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/** Conversión del claim {@code scope} del token de Cognito, solo con los scopes de esta API (ADR-029 §3.4). */
class ApiScopesAuthoritiesConverterTest {

    private final ApiScopesAuthoritiesConverter converter = new ApiScopesAuthoritiesConverter("smr-service-template/");

    private List<String> authorities(String scope) {
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "RS256").subject("client").claim("scope", scope).build();
        return converter.convert(jwt).stream().map(GrantedAuthority::getAuthority).toList();
    }

    @Test
    void shouldMapScopeOfThisApiToScopeAuthority() {
        assertThat(authorities("smr-service-template/catalog-items:read"))
                .containsExactly("SCOPE_smr-service-template/catalog-items:read");
    }

    @Test
    void shouldIgnoreScopeOfAnotherApi() {
        assertThat(authorities("smr-contest-submission-evaluation/contests:read")).isEmpty();
    }

    @Test
    void shouldIgnoreScopeOfApiWhoseNameStartsWithThisApiName() {
        assertThat(authorities("smr-service-template-extra/catalog-items:read")).isEmpty();
    }
}
