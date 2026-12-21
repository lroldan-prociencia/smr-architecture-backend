package com.smr.template.config;

import com.smr.template.infrastructure.audit.AuditProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Habilita la configuración validada de la auditoría ({@code smr.audit}, ADR-026): sin clave pública de M0 o sin
 * catálogo de agregados la aplicación no arranca. Los adaptadores ({@code OutboxAuditTrail},
 * {@code OutboxFailedWriteAudit}) y los filtros se registran por escaneo de componentes y en {@link SecurityConfig}.
 */
@Configuration
@EnableConfigurationProperties(AuditProperties.class)
public class AuditConfig {
}
