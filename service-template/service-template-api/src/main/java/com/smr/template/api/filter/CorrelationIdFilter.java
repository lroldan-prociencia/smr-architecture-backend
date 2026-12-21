package com.smr.template.api.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Propaga el identificador de correlación de cada solicitud: reutiliza el encabezado
 * {@code X-Correlation-Id} entrante si es válido o genera uno nuevo, lo publica en el MDC
 * ({@code correlationId}) para los logs estructurados y lo devuelve en la respuesta.
 *
 * <p>Se ejecuta antes que la cadena de Spring Security para que también las respuestas
 * {@code 401}/{@code 403} queden correlacionadas. Los clientes HTTP salientes deben reenviar
 * {@link #CORRELATION_ID_HEADER} leyendo {@link #MDC_KEY}.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdFilter extends OncePerRequestFilter {

    public static final String CORRELATION_ID_HEADER = "X-Correlation-Id";
    public static final String MDC_KEY = "correlationId";

    /** Evita inyección en logs: solo caracteres seguros y longitud acotada. */
    private static final Pattern VALID_CORRELATION_ID = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String correlationId = resolveCorrelationId(request.getHeader(CORRELATION_ID_HEADER));
        MDC.put(MDC_KEY, correlationId);
        response.setHeader(CORRELATION_ID_HEADER, correlationId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_KEY);
        }
    }

    static String resolveCorrelationId(String incomingCorrelationId) {
        if (incomingCorrelationId != null && VALID_CORRELATION_ID.matcher(incomingCorrelationId).matches()) {
            return incomingCorrelationId;
        }
        return UUID.randomUUID().toString();
    }
}
