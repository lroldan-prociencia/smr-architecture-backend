package com.smr.template.api.exception;

import java.net.URI;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpStatus;

/**
 * Catálogo de tipos de problema de la API (ADR-016): los comunes a todas las APIs de SMR y los de
 * negocio de {@code service-template}. Es parte del contrato: debe coincidir con
 * {@code service-template-v1.yaml}. Agregar un tipo es compatible; quitarlo, renombrarlo o cambiar su
 * estado no lo es.
 */
public final class ProblemCatalog {

    /** Nombre técnico de la API, el mismo de su exchange (ADR-010). */
    public static final String API_NAME = "service-template";

    private static final String COMMON_PREFIX = "urn:smr:problem:common:";
    private static final String API_PREFIX = "urn:smr:problem:" + API_NAME + ":";

    /** Títulos fijos de los problemas de negocio, por código declarado en las excepciones de dominio. */
    private static final Map<String, String> BUSINESS_TITLES = Map.of(
            "catalog-item-not-found", "Ítem de catálogo no encontrado",
            "catalog-item-id-conflict", "Identificador de ítem de catálogo en uso",
            "invalid-catalog-item", "Ítem de catálogo inválido",
            "invalid-parent-catalog-item", "Ítem de catálogo superior inválido");

    /** Problemas comunes a todas las APIs ({@code urn:smr:problem:common:<code>}). */
    public enum CommonProblem {
        VALIDATION_ERROR("validation-error", HttpStatus.BAD_REQUEST, "Solicitud inválida",
                "La solicitud tiene campos o parámetros inválidos."),
        MALFORMED_REQUEST("malformed-request", HttpStatus.BAD_REQUEST, "Solicitud mal formada",
                "El cuerpo de la solicitud no se puede leer o tiene tipos incompatibles."),
        UNAUTHENTICATED("unauthenticated", HttpStatus.UNAUTHORIZED, "No autenticado",
                "Se requiere un token de acceso válido."),
        FORBIDDEN("forbidden", HttpStatus.FORBIDDEN, "Acceso denegado",
                "No tiene permisos para realizar esta operación."),
        RESOURCE_NOT_FOUND("resource-not-found", HttpStatus.NOT_FOUND, "Recurso no encontrado",
                "El recurso solicitado no existe."),
        ROUTE_NOT_FOUND("route-not-found", HttpStatus.NOT_FOUND, "Ruta no encontrada",
                "La ruta solicitada no existe."),
        METHOD_NOT_ALLOWED("method-not-allowed", HttpStatus.METHOD_NOT_ALLOWED, "Método no permitido",
                "El método HTTP no está soportado para esta ruta."),
        NOT_ACCEPTABLE("not-acceptable", HttpStatus.NOT_ACCEPTABLE, "Formato no aceptable",
                "No es posible generar una respuesta en el formato solicitado."),
        CONCURRENCY_CONFLICT("concurrency-conflict", HttpStatus.CONFLICT, "Conflicto de concurrencia",
                "El recurso fue modificado por otra operación. Consulte su versión vigente e intente nuevamente."),
        IDEMPOTENCY_REQUEST_IN_PROGRESS("idempotency-request-in-progress", HttpStatus.CONFLICT, "Solicitud en curso",
                "Una solicitud con la misma clave de idempotencia sigue en proceso."),
        PAYLOAD_TOO_LARGE("payload-too-large", HttpStatus.CONTENT_TOO_LARGE, "Contenido demasiado grande",
                "El cuerpo de la solicitud excede el tamaño permitido."),
        UNSUPPORTED_MEDIA_TYPE("unsupported-media-type", HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                "Tipo de contenido no soportado", "El tipo de contenido de la solicitud no está soportado."),
        BUSINESS_RULE_VIOLATION("business-rule-violation", HttpStatus.UNPROCESSABLE_CONTENT,
                "Regla de negocio no cumplida", "La solicitud no cumple una regla de negocio."),
        IDEMPOTENCY_KEY_REUSED("idempotency-key-reused", HttpStatus.UNPROCESSABLE_CONTENT,
                "Clave de idempotencia reutilizada", "La clave de idempotencia ya se usó con otro contenido."),
        RATE_LIMITED("rate-limited", HttpStatus.TOO_MANY_REQUESTS, "Demasiadas solicitudes",
                "Se superó el límite de solicitudes. Intente nuevamente más tarde."),
        INTERNAL_ERROR("internal-error", HttpStatus.INTERNAL_SERVER_ERROR, "Error interno",
                "Ocurrió un error inesperado. Intente nuevamente más tarde."),
        DEPENDENCY_UNAVAILABLE("dependency-unavailable", HttpStatus.SERVICE_UNAVAILABLE,
                "Servicio no disponible temporalmente", "Un servicio requerido no está disponible. Intente nuevamente más tarde.");

        private final String code;
        private final HttpStatus status;
        private final String title;
        private final String defaultDetail;

        CommonProblem(String code, HttpStatus status, String title, String defaultDetail) {
            this.code = code;
            this.status = status;
            this.title = title;
            this.defaultDetail = defaultDetail;
        }

        public URI type() {
            return URI.create(COMMON_PREFIX + code);
        }

        public HttpStatus status() {
            return status;
        }

        public String title() {
            return title;
        }

        public String defaultDetail() {
            return defaultDetail;
        }
    }

    private ProblemCatalog() {
    }

    /** Tipo URN de un problema de negocio de esta API. */
    public static URI businessType(String code) {
        return URI.create(API_PREFIX + code);
    }

    /** Título fijo de un problema de negocio, si el código está registrado en el catálogo. */
    public static Optional<String> businessTitle(String code) {
        return Optional.ofNullable(BUSINESS_TITLES.get(code));
    }
}
