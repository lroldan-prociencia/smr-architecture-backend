package com.smr.template.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;

/**
 * Emisores de confianza y audiencia de la API (ADR-015 y ADR-029 §3.4).
 *
 * <ul>
 *   <li>{@code audience}: audiencia de la API, {@code smr-<api>}. El token de usuario de M01 debe traerla como
 *       única {@code aud}; para los tokens de aplicación de Cognito, que no traen {@code aud}, es el prefijo de los
 *       scopes aceptados ({@code smr-<api>/}). Por defecto {@code smr-${spring.application.name}}.</li>
 *   <li>{@code users}: M01 {@code platform-security}, emisor de los tokens de usuario ({@code roles}).</li>
 *   <li>{@code applications}: Amazon Cognito, emisor de los tokens de aplicación ({@code client_credentials},
 *       {@code scope}).</li>
 * </ul>
 *
 * <p>Se definen por ambiente en {@code backend-config/<servicio>.properties}. Sin ellos la aplicación no arranca.
 */
@Validated
@ConfigurationProperties("smr.security.jwt")
public record JwtSecurityProperties(
        @NotBlank @Pattern(regexp = "smr-[a-z0-9]+(-[a-z0-9]+)*") String audience,
        @NotNull @Valid TrustedIssuer users,
        @NotNull @Valid TrustedIssuer applications) {

    /** Prefijo de los scopes de esta API en los tokens de aplicación ({@code smr-<api>/}). */
    public String scopePrefix() {
        return audience + "/";
    }

    @AssertTrue(message = "Los emisores de usuarios y de aplicaciones deben ser distintos.")
    public boolean isDistinctIssuers() {
        return users == null || applications == null || users.issuer() == null
                || !users.issuer().equals(applications.issuer());
    }

    /**
     * Un emisor de confianza.
     *
     * <ul>
     *   <li>{@code issuer}: valor exacto de {@code iss}. Es solo un identificador: no se consulta para obtener
     *       claves.</li>
     *   <li>{@code jwkSetUri}: URL del JWKS. Para M01, la URL interna (el JWKS no se publica en el gateway). Se lee
     *       al primer token y queda en caché, así que la API arranca aunque el emisor no responda.</li>
     *   <li>{@code publicKeyLocation}: llave pública PEM; solo para el perfil {@code local-jwt}. Se usa una de las dos
     *       fuentes, nunca ambas.</li>
     *   <li>{@code allowedClientIds}: clientes OAuth2 (claim {@code client_id}) cuyos tokens acepta esta API.</li>
     * </ul>
     */
    public record TrustedIssuer(
            @NotBlank String issuer,
            String jwkSetUri,
            String publicKeyLocation,
            @NotEmpty List<@NotBlank String> allowedClientIds) {

        public TrustedIssuer {
            allowedClientIds = allowedClientIds == null ? List.of() : List.copyOf(allowedClientIds);
        }

        @AssertTrue(message = "Defina jwk-set-uri o public-key-location, solo uno de los dos.")
        public boolean isSingleKeySource() {
            return StringUtils.hasText(jwkSetUri) != StringUtils.hasText(publicKeyLocation);
        }
    }
}
