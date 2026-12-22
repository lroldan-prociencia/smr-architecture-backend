package com.smr.template.api.filter;

import com.smr.template.application.audit.ActorType;
import com.smr.template.application.audit.AuditContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.MDC;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Fija {@link AuditContext} para la petición autenticada (ADR-026 §3.5.1) con
 * {@code ScopedValue.where(...).call(...)}: el actor sale del JWT ya validado, nunca de una cabecera.
 *
 * <ul>
 *   <li>{@code actorId}: {@code sub}; {@code clientId}: {@code client_id}.</li>
 *   <li>{@code actorType}: {@code SERVICE} si {@code sub} es el propio {@code client_id} (token
 *       {@code client_credentials} de Cognito), {@code USER} en otro caso (token de M01, cuyo {@code sub} es el
 *       {@code userId}, ADR-029).</li>
 *   <li>{@code sourceIp}: {@code getRemoteAddr()}, que con {@code server.forward-headers-strategy: framework} es la IP
 *       que informó el gateway en {@code X-Forwarded-For}.</li>
 *   <li>{@code route} y {@code operationId}: la ruta con plantilla y la operación del contrato
 *       ({@link OperationIdResolver}); nunca la ruta con valores ni los parámetros de consulta.</li>
 * </ul>
 *
 * <p>Va dentro de la cadena de Spring Security, después de la autorización ({@code SecurityConfig}); no es un
 * {@code @Component} para no registrarse además como filtro del servidor. Deja el contexto también como atributo de
 * la petición para {@link AccessAuditFilter}, que corre por fuera y lo necesita al terminar la respuesta.
 */
public class AuditContextFilter extends OncePerRequestFilter {

    /** Atributo de la petición con el {@link AuditContext} fijado. */
    public static final String AUDIT_CONTEXT_ATTRIBUTE = AuditContext.class.getName();
    private static final String CLIENT_ID_CLAIM = "client_id";

    private final OperationIdResolver operationIdResolver;

    public AuditContextFilter(OperationIdResolver operationIdResolver) {
        this.operationIdResolver = operationIdResolver;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!(authentication instanceof JwtAuthenticationToken token)) {
            filterChain.doFilter(request, response);
            return;
        }
        AuditContext context = toContext(token, request);
        request.setAttribute(AUDIT_CONTEXT_ATTRIBUTE, context);
        runWithin(context, () -> filterChain.doFilter(request, response));
    }

    private AuditContext toContext(JwtAuthenticationToken token, HttpServletRequest request) {
        String subject = token.getToken().getSubject();
        String clientId = token.getToken().getClaimAsString(CLIENT_ID_CLAIM);
        ActorType actorType = clientId != null && clientId.equals(subject) ? ActorType.SERVICE : ActorType.USER;
        OperationIdResolver.ResolvedOperation operation = operationIdResolver.resolve(request);
        return new AuditContext(actorType, subject, clientId, null, request.getRemoteAddr(), operation.route(),
                request.getMethod(), operation.operationId(), MDC.get(CorrelationIdFilter.MDC_KEY));
    }

    /** Ejecuta el resto de la cadena con el contexto fijado, propagando las excepciones del filtro sin envolverlas. */
    static void runWithin(AuditContext context, FilterStep step) throws ServletException, IOException {
        try {
            ScopedValue.where(AuditContext.CURRENT, context).call(() -> {
                step.run();
                return null;
            });
        } catch (IOException | ServletException | RuntimeException | Error exception) {
            throw exception;
        } catch (Throwable unexpected) {
            throw new ServletException(unexpected);
        }
    }

    @FunctionalInterface
    interface FilterStep {
        void run() throws ServletException, IOException;
    }
}
