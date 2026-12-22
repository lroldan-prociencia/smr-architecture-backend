package com.smr.template.config;

import com.smr.template.infrastructure.audit.AuditProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Habilita la configuración validada de la auditoría ({@code smr.audit}, ADR-026): sin código de la API, exchange o
 * catálogo de agregados la aplicación no arranca. Los adaptadores ({@code AuditOutboxTrail},
 * {@code AuditOutboxFailedWriteAudit}) y los filtros se registran por escaneo de componentes y en
 * {@link SecurityConfig}.
 */
@Configuration
@EnableConfigurationProperties(AuditProperties.class)
public class AuditConfig {
}
