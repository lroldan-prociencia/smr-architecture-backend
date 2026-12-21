package com.smr.template.api.exception;

import com.smr.template.api.exception.ProblemCatalog.CommonProblem;
import com.smr.template.api.filter.AccessAuditFilter;
import com.smr.template.api.filter.CorrelationIdFilter;
import com.smr.template.domain.exception.ConcurrencyConflictException;
import com.smr.template.domain.exception.DomainException;
import com.smr.template.domain.exception.ResourceNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Path;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.slf4j.MDC;
import org.springframework.beans.TypeMismatchException;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Traduce de forma centralizada las excepciones de dominio, de validación, de seguridad y técnicas a
 * {@link ProblemDetail} (RFC 9457) según el catálogo de ADR-016 ({@link ProblemCatalog}):
 *
 * <ul>
 *   <li>{@code type} URN ({@code urn:smr:problem:common:<code>} o {@code urn:smr:problem:<api>:<code>});</li>
 *   <li>{@code title} fijo por tipo y {@code detail} en español;</li>
 *   <li>{@code instance} con la ruta de la petición (sin la consulta) y {@code correlationId};</li>
 *   <li>{@code errors} solo en validación, con {@code pointer}, {@code parameter} o {@code header} y sin el
 *       valor rechazado (puede contener PII).</li>
 * </ul>
 *
 * <p>Nunca expone trazas, nombres de clases ni SQL. Los {@code 4xx} se registran con {@code log.warn} y los
 * {@code 5xx} con {@code log.error}, siempre con {@code type} y sin el {@code detail}.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final String CORRELATION_ID_PROPERTY = "correlationId";
    private static final String ERRORS_PROPERTY = "errors";

    // --- Excepciones de dominio ---

    @ExceptionHandler(DomainException.class)
    ProblemDetail handleDomainException(DomainException exception, HttpServletRequest request) {
        CommonProblem fallback = switch (exception) {
            case ResourceNotFoundException notFound -> CommonProblem.RESOURCE_NOT_FOUND;
            case ConcurrencyConflictException conflict -> CommonProblem.CONCURRENCY_CONFLICT;
            default -> CommonProblem.BUSINESS_RULE_VIOLATION;
        };
        ProblemDetail problemDetail = exception.problemCode()
                .map(code -> problem(fallback.status(), ProblemCatalog.businessType(code),
                        ProblemCatalog.businessTitle(code).orElse(fallback.title()), exception.getMessage(),
                        request.getRequestURI()))
                .orElseGet(() -> problem(fallback, exception.getMessage(), request.getRequestURI()));
        logRejected(problemDetail);
        return problemDetail;
    }

    // --- Validación del contrato ---

    @Override
    protected @Nullable ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException exception, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<Map<String, String>> errors = new ArrayList<>();
        exception.getBindingResult().getFieldErrors()
                .forEach(error -> errors.add(fieldError("pointer", toJsonPointer(error), error.getDefaultMessage())));
        exception.getBindingResult().getGlobalErrors()
                .forEach(error -> errors.add(fieldError("pointer", "#", error.getDefaultMessage())));
        return validationResponse(exception, errors, headers, request);
    }

    @Override
    protected @Nullable ResponseEntity<Object> handleHandlerMethodValidationException(
            HandlerMethodValidationException exception, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<Map<String, String>> errors = new ArrayList<>();
        exception.getParameterValidationResults().forEach(result -> {
            Map.Entry<String, String> location = location(result.getMethodParameter());
            result.getResolvableErrors().forEach(error ->
                    errors.add(fieldError(location.getKey(), location.getValue(), error.getDefaultMessage())));
        });
        return validationResponse(exception, errors, headers, request);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    ProblemDetail handleConstraintViolation(ConstraintViolationException exception, HttpServletRequest request) {
        List<Map<String, String>> errors = exception.getConstraintViolations().stream()
                .map(violation -> fieldError("parameter", lastNodeName(violation.getPropertyPath()), violation.getMessage()))
                .toList();
        ProblemDetail problemDetail = problem(CommonProblem.VALIDATION_ERROR, null, request.getRequestURI());
        problemDetail.setProperty(ERRORS_PROPERTY, errors);
        logRejected(problemDetail);
        return problemDetail;
    }

    // --- Seguridad (lanzadas por @PreAuthorize o delegadas desde la cadena de Spring Security) ---

    @ExceptionHandler(AccessDeniedException.class)
    ProblemDetail handleAccessDenied(AccessDeniedException exception, HttpServletRequest request) {
        ProblemDetail problemDetail = problem(CommonProblem.FORBIDDEN, null, request.getRequestURI());
        logRejected(problemDetail);
        return problemDetail;
    }

    @ExceptionHandler(AuthenticationException.class)
    ProblemDetail handleAuthentication(AuthenticationException exception, HttpServletRequest request) {
        ProblemDetail problemDetail = problem(CommonProblem.UNAUTHENTICATED, null, request.getRequestURI());
        logRejected(problemDetail);
        return problemDetail;
    }

    // --- Fallos técnicos inesperados ---

    @ExceptionHandler(Exception.class)
    ProblemDetail handleUnexpected(Exception exception, HttpServletRequest request) {
        ProblemDetail problemDetail = problem(CommonProblem.INTERNAL_ERROR, null, request.getRequestURI());
        log.error("Error técnico no controlado: type={}, correlationId={}", problemDetail.getType(),
                problemDetail.getProperties().get(CORRELATION_ID_PROPERTY), exception);
        return problemDetail;
    }

    // --- Excepciones estándar de Spring MVC ---

    /**
     * Reemplaza el {@code ProblemDetail} que Spring MVC arma para sus excepciones estándar por el del
     * catálogo común, con su {@code type}, {@code title} y {@code detail} en español.
     */
    @Override
    protected @Nullable ResponseEntity<Object> handleExceptionInternal(
            Exception exception, @Nullable Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
        CommonProblem common = standardProblem(exception, statusCode);
        ProblemDetail problemDetail = problem(common, null, requestPath(request));
        Map<String, String> error = standardFieldError(exception);
        if (error != null) {
            problemDetail.setProperty(ERRORS_PROPERTY, List.of(error));
        }
        logRejected(problemDetail);
        return super.handleExceptionInternal(exception, problemDetail, headers, common.status(), request);
    }

    private @Nullable ResponseEntity<Object> validationResponse(Exception exception, List<Map<String, String>> errors,
            HttpHeaders headers, WebRequest request) {
        ProblemDetail problemDetail = problem(CommonProblem.VALIDATION_ERROR, null, requestPath(request));
        problemDetail.setProperty(ERRORS_PROPERTY, errors);
        logRejected(problemDetail);
        return super.handleExceptionInternal(exception, problemDetail, headers,
                CommonProblem.VALIDATION_ERROR.status(), request);
    }

    private static CommonProblem standardProblem(Exception exception, HttpStatusCode statusCode) {
        if (exception instanceof HttpMessageNotReadableException) {
            return CommonProblem.MALFORMED_REQUEST;
        }
        if (exception instanceof TypeMismatchException || exception instanceof MissingServletRequestParameterException
                || exception instanceof MissingRequestHeaderException) {
            return CommonProblem.VALIDATION_ERROR;
        }
        return switch (statusCode.value()) {
            case 400 -> CommonProblem.MALFORMED_REQUEST;
            case 404 -> CommonProblem.ROUTE_NOT_FOUND;
            case 405 -> CommonProblem.METHOD_NOT_ALLOWED;
            case 406 -> CommonProblem.NOT_ACCEPTABLE;
            case 413 -> CommonProblem.PAYLOAD_TOO_LARGE;
            case 415 -> CommonProblem.UNSUPPORTED_MEDIA_TYPE;
            case 503 -> CommonProblem.DEPENDENCY_UNAVAILABLE;
            default -> statusCode.is4xxClientError() ? CommonProblem.MALFORMED_REQUEST : CommonProblem.INTERNAL_ERROR;
        };
    }

    private static @Nullable Map<String, String> standardFieldError(Exception exception) {
        return switch (exception) {
            case MissingRequestHeaderException missing ->
                    fieldError("header", missing.getHeaderName(), "es obligatorio");
            case MissingServletRequestParameterException missing ->
                    fieldError("parameter", missing.getParameterName(), "es obligatorio");
            case MethodArgumentTypeMismatchException mismatch ->
                    fieldError(location(mismatch.getParameter()).getKey(), location(mismatch.getParameter()).getValue(),
                            "tiene un formato inválido");
            case TypeMismatchException mismatch when mismatch.getPropertyName() != null ->
                    fieldError("parameter", mismatch.getPropertyName(), "tiene un formato inválido");
            default -> null;
        };
    }

    /** Ubicación de un parámetro del controlador: cabecera, parámetro de consulta o de ruta. */
    private static Map.Entry<String, String> location(MethodParameter parameter) {
        RequestHeader header = parameter.getParameterAnnotation(RequestHeader.class);
        if (header != null) {
            return Map.entry("header", firstNonBlank(header.name(), header.value(), parameter.getParameterName()));
        }
        RequestParam requestParam = parameter.getParameterAnnotation(RequestParam.class);
        if (requestParam != null) {
            return Map.entry("parameter",
                    firstNonBlank(requestParam.name(), requestParam.value(), parameter.getParameterName()));
        }
        PathVariable pathVariable = parameter.getParameterAnnotation(PathVariable.class);
        if (pathVariable != null) {
            return Map.entry("parameter",
                    firstNonBlank(pathVariable.name(), pathVariable.value(), parameter.getParameterName()));
        }
        return Map.entry("parameter", firstNonBlank(parameter.getParameterName()));
    }

    private static String firstNonBlank(@Nullable String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) {
                return candidate;
            }
        }
        return "unknown";
    }

    /** Convierte la ruta de un campo de Spring ({@code a.b[0].c}) en JSON Pointer ({@code #/a/b/0/c}). */
    private static String toJsonPointer(FieldError error) {
        String path = error.getField().replace("[", ".").replace("]", "").replace(".", "/");
        return "#/" + path.replace("~", "~0");
    }

    private static String lastNodeName(Path propertyPath) {
        String name = null;
        for (Path.Node node : propertyPath) {
            name = node.getName();
        }
        return firstNonBlank(name);
    }

    private static Map<String, String> fieldError(String locationKind, String location, @Nullable String detail) {
        Map<String, String> error = new LinkedHashMap<>();
        error.put("detail", detail == null ? "no es válido" : detail);
        error.put(locationKind, location);
        return error;
    }

    private static ProblemDetail problem(CommonProblem common, @Nullable String detail, String instance) {
        return problem(common.status(), common.type(), common.title(),
                detail == null ? common.defaultDetail() : detail, instance);
    }

    private static ProblemDetail problem(HttpStatusCode status, URI type, String title, String detail, String instance) {
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(status, detail);
        problemDetail.setType(type);
        problemDetail.setTitle(title);
        problemDetail.setInstance(toUri(instance));
        problemDetail.setProperty(CORRELATION_ID_PROPERTY, correlationId());
        rememberProblemType(type);
        return problemDetail;
    }

    /** Deja el {@code type} en la petición para el {@code WRITE_REQUEST} de la auditoría (ADR-026 §3.2, {@code details}). */
    private static void rememberProblemType(URI type) {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes != null) {
            attributes.setAttribute(AccessAuditFilter.PROBLEM_TYPE_ATTRIBUTE, type.toString(),
                    RequestAttributes.SCOPE_REQUEST);
        }
    }

    private static URI toUri(String path) {
        try {
            return URI.create(path);
        } catch (IllegalArgumentException invalidPath) {
            return URI.create("/");
        }
    }

    /** {@code correlationId} que {@link CorrelationIdFilter} publicó en el MDC para esta petición. */
    private static String correlationId() {
        String correlationId = MDC.get(CorrelationIdFilter.MDC_KEY);
        return correlationId != null ? correlationId : UUID.randomUUID().toString();
    }

    private static String requestPath(WebRequest request) {
        if (request instanceof NativeWebRequest nativeRequest
                && nativeRequest.getNativeRequest(HttpServletRequest.class) instanceof HttpServletRequest servletRequest) {
            return servletRequest.getRequestURI();
        }
        return "/";
    }

    private static void logRejected(ProblemDetail problemDetail) {
        if (problemDetail.getStatus() >= 500) {
            log.error("Solicitud fallida: type={}, correlationId={}", problemDetail.getType(),
                    problemDetail.getProperties().get(CORRELATION_ID_PROPERTY));
        } else {
            log.warn("Solicitud rechazada: type={}, correlationId={}", problemDetail.getType(),
                    problemDetail.getProperties().get(CORRELATION_ID_PROPERTY));
        }
    }
}
