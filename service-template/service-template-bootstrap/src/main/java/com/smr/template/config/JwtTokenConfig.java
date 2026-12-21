package com.smr.template.config;

import com.smr.template.config.JwtSecurityProperties.TrustedIssuer;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.security.interfaces.RSAPublicKey;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationManagerResolver;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationProvider;
import org.springframework.security.oauth2.server.resource.authentication.JwtIssuerAuthenticationManagerResolver;

/**
 * Dos emisores de confianza por API (ADR-015 y ADR-029 §3.4), elegidos por {@code iss} con
 * {@link JwtIssuerAuthenticationManagerResolver}. Un {@code iss} desconocido responde {@code 401}.
 *
 * <ul>
 *   <li><b>M01 (usuarios):</b> firma {@code RS256} con el JWKS interno de M01, {@code iss}, {@code exp},
 *       {@code token_use=access}, {@code client_id} permitido y {@code aud} igual a la audiencia de la API y sin otra
 *       (otra API o ausente: {@code 401}). Autoridades: {@code roles} → {@code ROLE_smr-<role>}; no da scopes.</li>
 *   <li><b>Cognito (aplicaciones):</b> firma {@code RS256} con el JWKS de Cognito, {@code iss}, {@code exp},
 *       {@code token_use=access} y {@code client_id} permitido (Cognito no emite {@code aud}). Autoridades: solo los
 *       scopes con prefijo {@code smr-<api>/} de esta API; no da roles.</li>
 * </ul>
 *
 * <p>El principal es {@code sub} (identificador opaco, sin PII). No se usa el {@code JwtDecoder} autoconfigurado de
 * Spring Boot ({@code spring.security.oauth2.resourceserver.jwt.*}): cada emisor tiene el suyo.
 */
@Configuration
@EnableConfigurationProperties(JwtSecurityProperties.class)
public class JwtTokenConfig {

    @Bean
    AuthenticationManagerResolver<HttpServletRequest> jwtIssuerAuthenticationManagerResolver(
            JwtSecurityProperties properties) {
        Map<String, AuthenticationManager> managers = Map.of(
                properties.users().issuer(), userAuthenticationManager(properties),
                properties.applications().issuer(), applicationAuthenticationManager(properties));
        return new JwtIssuerAuthenticationManagerResolver(managers::get);
    }

    static AuthenticationManager userAuthenticationManager(JwtSecurityProperties properties) {
        JwtDecoder decoder = decoder(properties.users(), audienceValidator(properties.audience()));
        return authenticationManager(decoder, new RolesAuthoritiesConverter());
    }

    static AuthenticationManager applicationAuthenticationManager(JwtSecurityProperties properties) {
        JwtDecoder decoder = decoder(properties.applications());
        return authenticationManager(decoder, new ApiScopesAuthoritiesConverter(properties.scopePrefix()));
    }

    /** {@code aud} debe ser exactamente la audiencia de la API: un token de M01 lleva una sola API (ADR-029 §3.3). */
    static OAuth2TokenValidator<Jwt> audienceValidator(String audience) {
        List<String> expected = List.of(audience);
        return new JwtClaimValidator<List<String>>(JwtClaimNames.AUD, expected::equals);
    }

    @SafeVarargs
    private static JwtDecoder decoder(TrustedIssuer issuer, OAuth2TokenValidator<Jwt>... extraValidators) {
        NimbusJwtDecoder decoder = issuer.jwkSetUri() != null && !issuer.jwkSetUri().isBlank()
                ? NimbusJwtDecoder.withJwkSetUri(issuer.jwkSetUri()).jwsAlgorithm(SignatureAlgorithm.RS256).build()
                : NimbusJwtDecoder.withPublicKey(readPublicKey(issuer.publicKeyLocation()))
                        .signatureAlgorithm(SignatureAlgorithm.RS256)
                        .build();
        List<OAuth2TokenValidator<Jwt>> validators = new ArrayList<>();
        validators.add(JwtValidators.createDefaultWithIssuer(issuer.issuer()));
        validators.add(new TokenUseValidator());
        validators.add(new ClientIdValidator(issuer.allowedClientIds()));
        validators.addAll(List.of(extraValidators));
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(validators));
        return decoder;
    }

    private static AuthenticationManager authenticationManager(JwtDecoder decoder,
            Converter<Jwt, java.util.Collection<GrantedAuthority>> authorities) {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        JwtAuthenticationProvider provider = new JwtAuthenticationProvider(decoder);
        provider.setJwtAuthenticationConverter(converter);
        return new ProviderManager(provider);
    }

    private static RSAPublicKey readPublicKey(String location) {
        try (InputStream pem = new DefaultResourceLoader().getResource(location).getInputStream()) {
            return RsaKeyConverters.x509().convert(pem);
        } catch (IOException exception) {
            throw new UncheckedIOException("No se pudo leer la llave pública del emisor: " + location, exception);
        }
    }
}
