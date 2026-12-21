package com.smr.template.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.smr.template.domain.exception.InvalidCatalogItemException;
import org.junit.jupiter.api.Test;

class CatalogItemDetailsTest {

    @Test
    void shouldAcceptDetailsWhenOnlyRequiredFieldsArePresent() {
        CatalogItemDetails details = new CatalogItemDetails("MONEDA", null, "Sol peruano", null, null, null, null, null);

        assertThat(details.catalogType()).isEqualTo("MONEDA");
    }

    @Test
    void shouldRejectDetailsWhenCatalogTypeIsBlank() {
        assertThatThrownBy(() -> new CatalogItemDetails(" ", null, "Sol peruano", null, null, null, null, null))
                .isInstanceOf(InvalidCatalogItemException.class);
    }

    @Test
    void shouldRejectDetailsWhenDescriptionExceedsMaxLength() {
        String description = "X".repeat(CatalogItemDetails.DESCRIPTION_MAX_LENGTH + 1);

        assertThatThrownBy(() -> new CatalogItemDetails("MONEDA", null, description, null, null, null, null, null))
                .isInstanceOf(InvalidCatalogItemException.class);
    }

    @Test
    void shouldRejectDetailsWhenCatalogTypeExceedsMaxLength() {
        String catalogType = "X".repeat(CatalogItemDetails.CATALOG_TYPE_MAX_LENGTH + 1);

        assertThatThrownBy(() -> new CatalogItemDetails(catalogType, null, "Sol peruano", null, null, null, null, null))
                .isInstanceOf(InvalidCatalogItemException.class);
    }

    @Test
    void shouldRejectDetailsWhenOptionalCodeExceedsMaxLength() {
        String code = "X".repeat(CatalogItemDetails.CODE_MAX_LENGTH + 1);

        assertThatThrownBy(() -> new CatalogItemDetails("MONEDA", code, "Sol peruano", null, null, null, null, null))
                .isInstanceOf(InvalidCatalogItemException.class);
    }
}
