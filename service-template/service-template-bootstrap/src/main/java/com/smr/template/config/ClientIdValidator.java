package com.smr.template.config;

import java.util.Collection;
import java.util.Set;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Acepta solo tokens cuyo {@code client_id} está en la lista de clientes permitidos de la API (ADR-015 §3.2).
 * Reemplaza la validación de {@code aud}, que los <i>access tokens</i> de Cognito no traen. El rechazo
 * responde {@code 401}.
 */
final class ClientIdValidator implements OAuth2TokenValidator<Jwt> {

    static final String CLIENT_ID_CLAIM = "client_id";

    private static final OAuth2Error CLIENT_NOT_ALLOWED = new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN,
            "El cliente del token no está permitido en esta API.", null);

    private final Set<String> allowedClientIds;

    ClientIdValidator(Collection<String> allowedClientIds) {
        this.allowedClientIds = Set.copyOf(allowedClientIds);
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt token) {
        String clientId = token.getClaimAsString(CLIENT_ID_CLAIM);
        return clientId != null && allowedClientIds.contains(clientId)
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(CLIENT_NOT_ALLOWED);
    }
}
