package com.smr.template.config;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Acepta solo <i>access tokens</i> ({@code token_use=access}); rechaza los <i>ID tokens</i> de Cognito
 * (ADR-015 §3.2). El rechazo responde {@code 401}.
 */
final class TokenUseValidator implements OAuth2TokenValidator<Jwt> {

    static final String TOKEN_USE_CLAIM = "token_use";
    static final String ACCESS_TOKEN_USE = "access";

    private static final OAuth2Error INVALID_TOKEN_USE = new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN,
            "El token no es un token de acceso.", null);

    @Override
    public OAuth2TokenValidatorResult validate(Jwt token) {
        return ACCESS_TOKEN_USE.equals(token.getClaimAsString(TOKEN_USE_CLAIM))
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(INVALID_TOKEN_USE);
    }
}
