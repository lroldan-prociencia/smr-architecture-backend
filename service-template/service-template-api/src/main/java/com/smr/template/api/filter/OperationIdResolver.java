package com.smr.template.api.filter;

import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.HandlerExecutionChain;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Obtiene la operación del contrato para la petición: el {@code operationId}, desde la anotación {@code @Operation}
 * que openapi-generator pone en la interfaz {@code <Tag>Api}, y la ruta con plantilla
 * ({@code /v1/catalog-items/{catalogItemId}}, sin el prefijo de la API), que es la que va a
 * {@code audit_outbox.route} (ADR-030: nunca la ruta con valores). Lo usa {@link AuditContextFilter} antes de que la
 * petición llegue al controlador. Si la ruta no corresponde a ninguna operación, ambos son {@code null}.
 */
public class OperationIdResolver {

    private static final String HANDLER_MAPPING_BEAN = "requestMappingHandlerMapping";

    private final BeanFactory beanFactory;
    private volatile RequestMappingHandlerMapping handlerMapping;

    public OperationIdResolver(BeanFactory beanFactory) {
        this.beanFactory = beanFactory;
    }

    public ResolvedOperation resolve(HttpServletRequest request) {
        try {
            HandlerExecutionChain chain = handlerMapping().getHandler(request);
            if (chain != null && chain.getHandler() instanceof HandlerMethod handlerMethod) {
                Operation operation = AnnotatedElementUtils.findMergedAnnotation(handlerMethod.getMethod(), Operation.class);
                String operationId = operation != null && !operation.operationId().isBlank()
                        ? operation.operationId()
                        : handlerMethod.getMethod().getName();
                Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
                return new ResolvedOperation(operationId, pattern == null ? null : pattern.toString());
            }
        } catch (Exception unresolved) {
            // Sin operación (ruta inexistente, método no permitido): la auditoría sigue sin operationId ni ruta.
        }
        return ResolvedOperation.NONE;
    }

    /**
     * Operación del contrato que atiende la petición.
     *
     * @param operationId {@code operationId} del contrato, o {@code null}
     * @param route ruta con plantilla, o {@code null}
     */
    public record ResolvedOperation(String operationId, String route) {

        public static final ResolvedOperation NONE = new ResolvedOperation(null, null);
    }

    private RequestMappingHandlerMapping handlerMapping() {
        RequestMappingHandlerMapping mapping = handlerMapping;
        if (mapping == null) {
            mapping = beanFactory.getBean(HANDLER_MAPPING_BEAN, RequestMappingHandlerMapping.class);
            handlerMapping = mapping;
        }
        return mapping;
    }
}
