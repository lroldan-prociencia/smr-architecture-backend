package com.smr.template.api.filter;

import com.smr.template.application.audit.AuditContext;
import com.smr.template.application.audit.AuditOutcome;
import com.smr.template.application.audit.FailedWriteAudit;
import com.smr.template.application.audit.FailedWriteRequest;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Auditoría de cada petición al terminar la respuesta (ADR-024 §3.3 y ADR-026 §3.5.2):
 *
 * <ul>
 *   <li>{@code 401} y {@code 403}: logger {@code AUDIT} (CloudWatch);</li>
 *   <li>escritura ({@code POST}, {@code PUT}, {@code PATCH}, {@code DELETE}) que falló ({@code 4xx} o {@code 5xx}):
 *       {@code WRITE_REQUEST} a {@code audit_outbox} con {@link FailedWriteAudit}, que no bloquea la respuesta. Si la
 *       petición no corresponde a ninguna operación del contrato (sin ruta con plantilla), va al logger
 *       {@code AUDIT}: su ruta con valores no se guarda en la base;</li>
 *   <li>escritura exitosa: logger {@code AUDIT}; su cambio ya queda como {@code DATA_CHANGE} si el agregado se
 *       audita.</li>
 * </ul>
 *
 * Nunca registra cuerpos, parámetros de consulta, {@code Authorization} ni cookies. Va justo después de
 * {@link CorrelationIdFilter} y por fuera de Spring Security, para ver también los {@code 401} y {@code 403} de la
 * cadena de seguridad. El actor lo toma del {@link AuditContext} que dejó {@link AuditContextFilter}.
 *
 * <p>Pendiente: las lecturas de operaciones marcadas {@code x-smr-personal-data} o {@code x-smr-export}, que se
 * agregan cuando la API tenga la primera.
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class AccessAuditFilter extends OncePerRequestFilter {

    /** Atributo con el {@code type} del {@code ProblemDetail} de la respuesta, que deja {@code GlobalExceptionHandler}. */
    public static final String PROBLEM_TYPE_ATTRIBUTE = AccessAuditFilter.class.getName() + ".problemType";
    private static final Logger AUDIT = LoggerFactory.getLogger("AUDIT");
    private static final Set<String> WRITE_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");

    private final FailedWriteAudit failedWriteAudit;

    public AccessAuditFilter(FailedWriteAudit failedWriteAudit) {
        this.failedWriteAudit = failedWriteAudit;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        Instant occurredAt = Instant.now();
        long start = System.nanoTime();
        boolean failed = true;
        try {
            filterChain.doFilter(request, response);
            failed = false;
        } finally {
            int status = failed ? HttpServletResponse.SC_INTERNAL_SERVER_ERROR : response.getStatus();
            long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            try {
                audit(request, status, occurredAt, durationMs);
            } catch (RuntimeException exception) {
                log.warn("No se pudo auditar la petición: reason={}", exception.getClass().getSimpleName());
            }
        }
    }

    private void audit(HttpServletRequest request, int status, Instant occurredAt, long durationMs) {
        boolean write = WRITE_METHODS.contains(request.getMethod());
        AuditContext context = request.getAttribute(AuditContextFilter.AUDIT_CONTEXT_ATTRIBUTE) instanceof AuditContext found
                ? found : null;
        String problemType = request.getAttribute(PROBLEM_TYPE_ATTRIBUTE) instanceof String type ? type : null;

        if (status == HttpServletResponse.SC_UNAUTHORIZED || status == HttpServletResponse.SC_FORBIDDEN) {
            access(request, context, status, durationMs);
        } else if (write && status >= 400) {
            if (context != null && context.route() != null) {
                failedWriteAudit.record(new FailedWriteRequest(context, occurredAt, status, durationMs, problemType));
            } else {
                access(request, null, status, durationMs);
            }
        } else if (write) {
            access(request, context, status, durationMs);
        }
    }

    private static void access(HttpServletRequest request, AuditContext context, int status, long durationMs) {
        AUDIT.atInfo()
                .addKeyValue("operationId", context == null ? null : context.operationId())
                .addKeyValue("httpMethod", request.getMethod())
                .addKeyValue("requestPath", request.getRequestURI())
                .addKeyValue("actorType", context == null ? null : context.actorType())
                .addKeyValue("actorId", context == null ? null : context.actorId())
                .addKeyValue("clientId", context == null ? null : context.clientId())
                .addKeyValue("sourceIp", request.getRemoteAddr())
                .addKeyValue("status", status)
                .addKeyValue("outcome", AuditOutcome.fromHttpStatus(status))
                .addKeyValue("durationMs", durationMs)
                .log("Acceso auditado");
    }
}
