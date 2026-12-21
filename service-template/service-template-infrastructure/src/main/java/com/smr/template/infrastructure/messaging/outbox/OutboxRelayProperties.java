package com.smr.template.infrastructure.messaging.outbox;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Parámetros del relay del outbox ({@code smr.outbox.relay}, ADR-011 §3.4).
 *
 * @param enabled permite apagarlo por instancia sin desplegar
 * @param pollInterval espera entre ciclos cuando el lote anterior no vino lleno
 * @param batchSize registros por lote; acota cuánto se retienen los bloqueos y la conexión
 * @param confirmTimeout espera máxima de las confirmaciones del broker, por lote
 * @param maxAttempts intentos antes de pasar a {@code FAILED}
 * @param initialBackoff espera del primer reintento; se duplica en cada intento, con jitter
 * @param maxBackoff tope de la espera entre reintentos
 */
@Validated
@ConfigurationProperties("smr.outbox.relay")
public record OutboxRelayProperties(
        @DefaultValue("true") boolean enabled,
        @NotNull @DefaultValue("1s") Duration pollInterval,
        @Min(1) @Max(1000) @DefaultValue("100") int batchSize,
        @NotNull @DefaultValue("5s") Duration confirmTimeout,
        @Min(1) @DefaultValue("10") int maxAttempts,
        @NotNull @DefaultValue("1s") Duration initialBackoff,
        @NotNull @DefaultValue("10m") Duration maxBackoff) {
}
