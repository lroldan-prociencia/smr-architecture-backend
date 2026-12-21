package com.smr.template.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.AuthenticationManagerResolver;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthenticationToken;

/**
 * Verifica las reglas de aceptación de ADR-029 §3.4 y §4 sobre el {@code AuthenticationManagerResolver} de
 * {@link JwtTokenConfig}: dos emisores elegidos por {@code iss}, audiencia de la API en el token de M01 y scopes de la
 * propia API en el token de Cognito. Un rechazo aquí es un {@code 401}; un token aceptado sin la autoridad que pide
 * {@code @PreAuthorize}, un {@code 403}.
 */
class JwtTokenConfigTest {

    private static final String AUDIENCE = "smr-service-template";
    private static final String USERS_ISSUER = "https://m01.test/platform-security";
    private static final String APPLICATIONS_ISSUER = "https://cognito.test/pool";
    private static final String WEB_CLIENT = "smr-web";
    private static final String APP_CLIENT = "smr-external-app";

    @TempDir
    static Path keyDir;

    private static KeyPair usersKeys;
    private static KeyPair applicationsKeys;
    private static KeyPair untrustedKeys;
    private static Path usersPublicKey;
    private static Path applicationsPublicKey;

    @BeforeAll
    static void createKeys() throws Exception {
        usersKeys = newKeyPair();
        applicationsKeys = newKeyPair();
        untrustedKeys = newKeyPair();
        usersPublicKey = writePublicKey(usersKeys, "users.pem");
        applicationsPublicKey = writePublicKey(applicationsKeys, "applications.pem");
    }

    private static KeyPair newKeyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        return generator.generateKeyPair();
    }

    private static Path writePublicKey(KeyPair keyPair, String fileName) throws Exception {
        String pem = "-----BEGIN PUBLIC KEY-----\n"
                + Base64.getMimeEncoder().encodeToString(keyPair.getPublic().getEncoded())
                + "\n-----END PUBLIC KEY-----\n";
        Path file = keyDir.resolve(fileName);
        Files.writeString(file, pem);
        return file;
    }

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(JwtTokenConfig.class);

    private ApplicationContextRunner configured() {
        return contextRunner.withPropertyValues(
                "smr.security.jwt.audience=" + AUDIENCE,
                "smr.security.jwt.users.issuer=" + USERS_ISSUER,
                "smr.security.jwt.users.public-key-location=file:" + usersPublicKey,
                "smr.security.jwt.users.allowed-client-ids=" + WEB_CLIENT,
                "smr.security.jwt.applications.issuer=" + APPLICATIONS_ISSUER,
                "smr.security.jwt.applications.public-key-location=file:" + applicationsPublicKey,
                "smr.security.jwt.applications.allowed-client-ids=" + APP_CLIENT);
    }

    // --- Tokens ---

    private static String sign(PrivateKey key, Consumer<JWTClaimsSet.Builder> claims) throws Exception {
        JWTClaimsSet.Builder builder = new JWTClaimsSet.Builder()
                .expirationTime(Date.from(Instant.now().plusSeconds(300)))
                .claim("token_use", "access");
        claims.accept(builder);
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), builder.build());
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    /** Token de usuario de M01 válido, con el ajuste indicado. */
    private static String userToken(Consumer<JWTClaimsSet.Builder> adjust) throws Exception {
        return sign(usersKeys.getPrivate(), claims -> {
            claims.issuer(USERS_ISSUER).subject("opaque-user-id").audience(AUDIENCE)
                    .claim("client_id", WEB_CLIENT).claim("roles", List.of("smr-catalog-manager"))
                    .claim("sid", "opaque-session-id");
            adjust.accept(claims);
        });
    }

    /** Token de aplicación de Cognito válido, con el ajuste indicado. */
    private static String applicationToken(Consumer<JWTClaimsSet.Builder> adjust) throws Exception {
        return sign(applicationsKeys.getPrivate(), claims -> {
            claims.issuer(APPLICATIONS_ISSUER).subject(APP_CLIENT).claim("client_id", APP_CLIENT)
                    .claim("scope", AUDIENCE + "/catalog-items:read");
            adjust.accept(claims);
        });
    }

    private static Consumer<JWTClaimsSet.Builder> unchanged() {
        return claims -> { };
    }

    @SuppressWarnings("unchecked")
    private static Authentication authenticate(ApplicationContext context, String token) {
        AuthenticationManagerResolver<HttpServletRequest> resolver =
                context.getBean(AuthenticationManagerResolver.class);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer " + token);
        return resolver.resolve(request).authenticate(new BearerTokenAuthenticationToken(token));
    }

    /** Roles y scopes; deja fuera {@code FACTOR_BEARER}, que Spring Security 7 agrega a todo token bearer. */
    private static List<String> authorities(Authentication authentication) {
        return authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                .filter(authority -> authority.startsWith("ROLE_") || authority.startsWith("SCOPE_"))
                .toList();
    }

    // --- Configuración ---

    @Test
    void shouldFailToStartWhenIssuersAreMissing() {
        contextRunner.withPropertyValues("smr.security.jwt.audience=" + AUDIENCE)
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void shouldFailToStartWhenIssuerHasBothKeySources() {
        configured().withPropertyValues("smr.security.jwt.users.jwk-set-uri=http://localhost:1/jwks")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void shouldFailToStartWhenBothIssuersAreEqual() {
        configured().withPropertyValues("smr.security.jwt.applications.issuer=" + USERS_ISSUER)
                .run(context -> assertThat(context).hasFailed());
    }

    // --- Token de usuario (M01) ---

    @Test
    void shouldAcceptUserTokenWithThisApiAudience() {
        configured().run(context -> assertThat(authenticate(context, userToken(unchanged())).getName())
                .isEqualTo("opaque-user-id"));
    }

    @Test
    void shouldGrantRolesFromUserToken() {
        configured().run(context -> assertThat(authorities(authenticate(context, userToken(unchanged()))))
                .containsExactly("ROLE_smr-catalog-manager"));
    }

    @Test
    void shouldNotGrantScopesFromUserToken() {
        configured().run(context -> {
            String token = userToken(claims -> claims.claim("scope", AUDIENCE + "/catalog-items:write"));

            assertThat(authorities(authenticate(context, token))).noneMatch(a -> a.startsWith("SCOPE_"));
        });
    }

    @Test
    void shouldRejectUserTokenWithAnotherApiAudience() {
        configured().run(context -> {
            String token = userToken(claims -> claims.audience("smr-contest-submission-evaluation"));

            assertThatThrownBy(() -> authenticate(context, token)).isInstanceOf(AuthenticationException.class);
        });
    }

    @Test
    void shouldRejectUserTokenWithoutAudience() {
        configured().run(context -> {
            String token = userToken(claims -> claims.audience((String) null));

            assertThatThrownBy(() -> authenticate(context, token)).isInstanceOf(AuthenticationException.class);
        });
    }

    @Test
    void shouldRejectUserTokenWithSeveralAudiences() {
        configured().run(context -> {
            String token = userToken(claims -> claims.audience(List.of(AUDIENCE, "smr-platform-security")));

            assertThatThrownBy(() -> authenticate(context, token)).isInstanceOf(AuthenticationException.class);
        });
    }

    @Test
    void shouldRejectUserTokenFromClientNotAllowed() {
        configured().run(context -> {
            String token = userToken(claims -> claims.claim("client_id", "other-client"));

            assertThatThrownBy(() -> authenticate(context, token)).isInstanceOf(AuthenticationException.class);
        });
    }

    @Test
    void shouldRejectIdToken() {
        configured().run(context -> {
            String token = userToken(claims -> claims.claim("token_use", "id"));

            assertThatThrownBy(() -> authenticate(context, token)).isInstanceOf(AuthenticationException.class);
        });
    }

    @Test
    void shouldRejectExpiredToken() {
        configured().run(context -> {
            String token = userToken(claims -> claims.expirationTime(Date.from(Instant.now().minusSeconds(3600))));

            assertThatThrownBy(() -> authenticate(context, token)).isInstanceOf(AuthenticationException.class);
        });
    }

    @Test
    void shouldRejectTokenSignedWithUntrustedKey() {
        configured().run(context -> {
            String token = sign(untrustedKeys.getPrivate(), claims -> claims.issuer(USERS_ISSUER)
                    .subject("opaque-user-id").audience(AUDIENCE).claim("client_id", WEB_CLIENT));

            assertThatThrownBy(() -> authenticate(context, token)).isInstanceOf(AuthenticationException.class);
        });
    }

    @Test
    void shouldRejectTokenFromUnknownIssuer() {
        configured().run(context -> {
            String token = userToken(claims -> claims.issuer("https://unknown.test"));

            assertThatThrownBy(() -> authenticate(context, token)).isInstanceOf(AuthenticationException.class);
        });
    }

    @Test
    void shouldRejectUserTokenSignedWithApplicationsIssuerKey() {
        configured().run(context -> {
            String token = sign(applicationsKeys.getPrivate(), claims -> claims.issuer(USERS_ISSUER)
                    .subject("opaque-user-id").audience(AUDIENCE).claim("client_id", WEB_CLIENT));

            assertThatThrownBy(() -> authenticate(context, token)).isInstanceOf(AuthenticationException.class);
        });
    }

    // --- Token de aplicación (Cognito) ---

    @Test
    void shouldGrantScopeOfThisApiFromApplicationToken() {
        configured().run(context -> assertThat(authorities(authenticate(context, applicationToken(unchanged()))))
                .containsExactly("SCOPE_" + AUDIENCE + "/catalog-items:read"));
    }

    @Test
    void shouldGrantNoAuthoritiesWhenApplicationTokenHasOnlyScopesOfAnotherApi() {
        configured().run(context -> {
            String token = applicationToken(claims -> claims.claim("scope", "smr-platform-security/persons:read"));

            assertThat(authorities(authenticate(context, token))).isEmpty();
        });
    }

    @Test
    void shouldNotGrantRolesFromApplicationToken() {
        configured().run(context -> {
            String token = applicationToken(claims -> claims.claim("roles", List.of("smr-catalog-manager")));

            assertThat(authorities(authenticate(context, token))).noneMatch(a -> a.startsWith("ROLE_"));
        });
    }

    @Test
    void shouldRejectApplicationTokenFromClientNotAllowed() {
        configured().run(context -> {
            String token = applicationToken(claims -> claims.claim("client_id", "other-client"));

            assertThatThrownBy(() -> authenticate(context, token)).isInstanceOf(AuthenticationException.class);
        });
    }

    @Test
    void shouldRejectApplicationTokenWithoutTokenUse() {
        configured().run(context -> {
            String token = applicationToken(claims -> claims.claim("token_use", null));

            assertThatThrownBy(() -> authenticate(context, token)).isInstanceOf(AuthenticationException.class);
        });
    }
}
