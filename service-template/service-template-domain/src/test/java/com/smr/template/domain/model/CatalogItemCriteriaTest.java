package com.smr.template.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.smr.template.domain.exception.InvalidCatalogItemException;
import org.junit.jupiter.api.Test;

class CatalogItemCriteriaTest {

    @Test
    void shouldComputeOffsetFromPageAndSize() {
        CatalogItemCriteria criteria = new CatalogItemCriteria(null, null, 3, 50);

        assertThat(criteria.offset()).isEqualTo(150L);
    }

    @Test
    void shouldRejectCriteriaWhenPageIsNegative() {
        assertThatThrownBy(() -> new CatalogItemCriteria(null, null, -1, 50))
                .isInstanceOf(InvalidCatalogItemException.class);
    }

    @Test
    void shouldRejectCriteriaWhenSizeExceedsMaximum() {
        assertThatThrownBy(() -> new CatalogItemCriteria(null, null, 0, CatalogItemCriteria.MAX_PAGE_SIZE + 1))
                .isInstanceOf(InvalidCatalogItemException.class);
    }
}
