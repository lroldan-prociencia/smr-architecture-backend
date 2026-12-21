package com.smr.template.config;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Responde el 401 de la cadena de seguridad con el mismo {@code ProblemDetail} que el resto de errores
 * de la API (ADR-016, {@code urn:smr:problem:common:unauthenticated}).
 *
 * <p>Delega primero en {@link BearerTokenAuthenticationEntryPoint} para conservar la cabecera estándar
 * {@code WWW-Authenticate} (RFC 6750) con la causa técnica, y luego en el {@link HandlerExceptionResolver}
 * de Spring MVC para que {@code GlobalExceptionHandler} arme el cuerpo, sin duplicar su formato aquí.
 */
final class ProblemDetailAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final AuthenticationEntryPoint bearerEntryPoint = new BearerTokenAuthenticationEntryPoint();
    private final HandlerExceptionResolver handlerExceptionResolver;

    ProblemDetailAuthenticationEntryPoint(HandlerExceptionResolver handlerExceptionResolver) {
        this.handlerExceptionResolver = handlerExceptionResolver;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException, ServletException {
        bearerEntryPoint.commence(request, response, authException);
        handlerExceptionResolver.resolveException(request, response, null, authException);
    }
}
