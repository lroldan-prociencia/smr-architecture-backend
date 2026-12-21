package com.smr.template.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/** Conversión del claim {@code roles} del token de M01 en autoridades (ADR-029 §3.4). */
class RolesAuthoritiesConverterTest {

    private final RolesAuthoritiesConverter converter = new RolesAuthoritiesConverter();

    private static Jwt.Builder baseToken() {
        return Jwt.withTokenValue("token").header("alg", "RS256").subject("opaque-user-id");
    }

    private List<String> authorities(Jwt jwt) {
        return converter.convert(jwt).stream().map(GrantedAuthority::getAuthority).toList();
    }

    @Test
    void shouldMapSmrRoleToRoleAuthority() {
        Jwt jwt = baseToken().claim("roles", List.of("smr-evaluator")).build();

        assertThat(authorities(jwt)).containsExactly("ROLE_smr-evaluator");
    }

    @Test
    void shouldIgnoreRolesWithoutSmrPrefix() {
        Jwt jwt = baseToken().claim("roles", List.of("admin")).build();

        assertThat(authorities(jwt)).isEmpty();
    }

    @Test
    void shouldGrantNoRolesWhenTokenHasNoRolesClaim() {
        Jwt jwt = baseToken().build();

        assertThat(authorities(jwt)).isEmpty();
    }

    @Test
    void shouldIgnoreCognitoGroupsClaim() {
        Jwt jwt = baseToken().claim("cognito:groups", List.of("smr-evaluator")).build();

        assertThat(authorities(jwt)).isEmpty();
    }
}
