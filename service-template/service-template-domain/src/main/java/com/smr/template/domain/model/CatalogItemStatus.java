package com.smr.template.domain.model;

/** Estado de un ítem de catálogo. La eliminación es lógica: el ítem pasa a {@link #INACTIVE}. */
public enum CatalogItemStatus {
    ACTIVE,
    INACTIVE
}
