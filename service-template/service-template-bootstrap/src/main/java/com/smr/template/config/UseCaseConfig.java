package com.smr.template.config;

import com.smr.template.application.service.CatalogItemService;
import com.smr.template.domain.port.CatalogItemRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Registra los servicios de aplicación (clases planas sin Spring) inyectando los adaptadores de sus puertos. */
@Configuration
public class UseCaseConfig {

    @Bean
    CatalogItemService catalogItemService(CatalogItemRepository catalogItemRepository) {
        return new CatalogItemService(catalogItemRepository);
    }
}
