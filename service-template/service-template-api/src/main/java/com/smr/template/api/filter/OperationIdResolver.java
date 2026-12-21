package com.smr.template.api.filter;

import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerExecutionChain;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Obtiene el {@code operationId} del contrato para la petición, desde la anotación {@code @Operation} que
 * openapi-generator pone en la interfaz {@code <Tag>Api}. Lo usa {@link AuditContextFilter} antes de que la petición
 * llegue al controlador. Devuelve {@code null} si la ruta no corresponde a ninguna operación.
 */
public class OperationIdResolver {

    private static final String HANDLER_MAPPING_BEAN = "requestMappingHandlerMapping";

    private final BeanFactory beanFactory;
    private volatile RequestMappingHandlerMapping handlerMapping;

    public OperationIdResolver(BeanFactory beanFactory) {
        this.beanFactory = beanFactory;
    }

    public String resolve(HttpServletRequest request) {
        try {
            HandlerExecutionChain chain = handlerMapping().getHandler(request);
            if (chain != null && chain.getHandler() instanceof HandlerMethod handlerMethod) {
                Operation operation = AnnotatedElementUtils.findMergedAnnotation(handlerMethod.getMethod(), Operation.class);
                return operation != null && !operation.operationId().isBlank()
                        ? operation.operationId()
                        : handlerMethod.getMethod().getName();
            }
        } catch (Exception unresolved) {
            // Sin operación (ruta inexistente, método no permitido): la auditoría sigue sin operationId.
        }
        return null;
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
