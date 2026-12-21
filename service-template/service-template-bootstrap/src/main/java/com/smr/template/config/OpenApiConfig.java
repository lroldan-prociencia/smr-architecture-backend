package com.smr.template.config;

import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import org.springframework.context.annotation.Configuration;

/**
 * Declara en la especificación que publica springdoc ({@code /v3/api-docs}) el esquema de seguridad
 * {@code bearerAuth} del contrato {@code service-template-v1.yaml}.
 *
 * <p>springdoc construye la especificación desde las interfaces generadas: estas referencian
 * {@code bearerAuth} en cada operación, pero no definen el esquema. Sin él, Swagger UI no muestra el
 * botón <em>Authorize</em>. Debe mantenerse igual a {@code components.securitySchemes} del contrato.
 */
@Configuration
@SecurityScheme(
        name = "bearerAuth",
        type = SecuritySchemeType.HTTP,
        scheme = "bearer",
        bearerFormat = "JWT",
        description = "Token JWT emitido por el servidor de autorización OAuth2/OIDC.")
public class OpenApiConfig {
}
