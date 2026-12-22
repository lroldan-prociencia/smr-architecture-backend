package com.smr.template.infrastructure.audit;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Configuración de la auditoría hacia M0 (ADR-026). Sin valores válidos la aplicación no arranca.
 *
 * <p>La API no decide qué se guarda ni si un agregado es obligatorio: audita por defecto todos sus agregados de negocio
 * (regla opt-out, ADR-026 §3.6, 22/12/2026) y M0 lo decide con {@code ssg_audit.audit_policies}. Por eso el catálogo
 * lleva todo agregado cuyo adaptador use {@code AuditTrail}, es decir, todos salvo los marcados con
 * {@link AuditExempt}; aquí solo se declara cómo se protege cada campo.
 *
 * @param sourceApi código de la API dueña del esquema ({@code M01} … {@code M11}); la base solo acepta el suyo en
 *     {@code audit_outbox.source_api}
 * @param exchange exchange {@code direct} {@code smr.<api>.audit}
 * @param routingKey routing key del mensaje ({@code audit-entry.v1})
 * @param aggregates catálogo de agregados auditables de la API, por {@code aggregateType}
 */
@Validated
@ConfigurationProperties("smr.audit")
public record AuditProperties(
        @NotBlank @Pattern(regexp = "M(0[1-9]|1[01])") String sourceApi,
        @NotBlank String exchange,
        @NotBlank String routingKey,
        @NotEmpty Map<String, @Valid @NotNull AggregatePolicy> aggregates) {

    /**
     * Protección de los campos de un agregado (ADR-026 §3.4: la auditoría nunca protege un dato menos que su tabla).
     * Los nombres son los de las columnas ({@code snake_case}). Además de los declarados, las columnas
     * {@code *_enc} se registran como {@code "changed"} y las {@code *_hash} solo si están en {@code hashFields}.
     *
     * @param secretFields columnas que nunca se registran (contraseñas, tokens)
     * @param maskedFields datos sensibles en claro en su tabla (salud, discapacidad, ingresos): se registra
     *     {@code "changed"}, sin el valor
     * @param lastFourFields números de cuenta: se registran {@code *****} y los últimos 4 caracteres
     * @param hashFields columnas {@code *_hash} (HMAC, ADR-030) que sí se registran, para que la UTI pueda comprobar
     *     un valor sin leerlo (ADR-026 §3.4); se decide al definir lo auditado del módulo
     */
    public record AggregatePolicy(
            Set<String> secretFields,
            Set<String> maskedFields,
            Set<String> lastFourFields,
            Set<String> hashFields) {

        public AggregatePolicy {
            secretFields = secretFields == null ? Set.of() : Set.copyOf(secretFields);
            maskedFields = maskedFields == null ? Set.of() : Set.copyOf(maskedFields);
            lastFourFields = lastFourFields == null ? Set.of() : Set.copyOf(lastFourFields);
            hashFields = hashFields == null ? Set.of() : Set.copyOf(hashFields);
        }
    }

    /**
     * Protección del agregado.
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
