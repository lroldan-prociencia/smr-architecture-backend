package com.smr.template.infrastructure.audit;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.io.Resource;
import org.springframework.validation.annotation.Validated;

/**
 * Configuración de la auditoría hacia M0 (ADR-026). Sin valores válidos la aplicación no arranca.
 *
 * @param producer nombre técnico de la API ({@code <api>})
 * @param exchange exchange {@code direct} {@code smr.<api>.audit}
 * @param routingKey routing key del mensaje ({@code audit-entry.v1})
 * @param publicKeyLocation clave pública RSA de M0 en PEM (X.509); en desarrollo, en {@code backend-config}
 * @param keyVersion versión de la clave pública, que viaja en el mensaje para la rotación
 * @param aggregates catálogo de agregados auditables de la API, por {@code aggregateType}
 */
@Validated
@ConfigurationProperties("smr.audit")
public record AuditProperties(
        @NotBlank String producer,
        @NotBlank String exchange,
        @NotBlank String routingKey,
        @NotNull Resource publicKeyLocation,
        @NotBlank String keyVersion,
        @NotEmpty Map<String, @Valid @NotNull AggregatePolicy> aggregates) {

    /**
     * Agregado auditable y protección de sus campos (ADR-026 §3.4). Los nombres de campo son los de la fila que se
     * persiste ({@code *Row}).
     *
     * @param auditClass obligatorio u opcional
     * @param defaultActive si un opcional se audita mientras M0 no tenga otra política
     * @param secretFields campos que nunca se registran (contraseñas, tokens)
     * @param maskedFields datos sensibles (salud, discapacidad, ingresos): se registra que cambiaron, sin el valor
     * @param lastFourFields números de cuenta: se registran solo los últimos 4 caracteres
     */
    public record AggregatePolicy(
            @NotNull AuditClass auditClass,
            boolean defaultActive,
            Set<String> secretFields,
            Set<String> maskedFields,
            Set<String> lastFourFields) {

        public AggregatePolicy {
            secretFields = secretFields == null ? Set.of() : Set.copyOf(secretFields);
            maskedFields = maskedFields == null ? Set.of() : Set.copyOf(maskedFields);
            lastFourFields = lastFourFields == null ? Set.of() : Set.copyOf(lastFourFields);
        }
    }

    /**
     * Política del agregado.
     *
     * @throws IllegalStateException si el agregado no está en el catálogo: auditar uno no declarado es un error de
     *     programación
     */
    public AggregatePolicy policyOf(String aggregateType) {
        AggregatePolicy policy = aggregates.get(aggregateType);
        if (policy == null) {
            throw new IllegalStateException(
                    "El agregado %s no está en smr.audit.aggregates.".formatted(aggregateType));
        }
        return policy;
    }
}
