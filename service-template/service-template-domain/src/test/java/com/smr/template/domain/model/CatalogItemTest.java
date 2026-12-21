package com.smr.template.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.smr.template.domain.exception.CatalogItemVersionConflictException;
import com.smr.template.domain.exception.InvalidCatalogItemException;
import com.smr.template.domain.exception.InvalidParentCatalogItemException;
import org.junit.jupiter.api.Test;

class CatalogItemTest {

    private static final CatalogItemId ID = new CatalogItemId(10);
    private static final long CURRENT_VERSION = 3L;

    private static CatalogItemDetails detailsWithParent(CatalogItemId parentId) {
        return new CatalogItemDetails("MONEDA", "PEN", "Sol peruano", null, 1, null, null, parentId);
    }

    private static CatalogItem existingItem(CatalogItemStatus status) {
        return new CatalogItem(ID, detailsWithParent(null), status, CURRENT_VERSION);
    }

    @Test
    void shouldCreateActiveItem() {
        CatalogItem item = CatalogItem.create(ID, detailsWithParent(null));

        assertThat(item.status()).isEqualTo(CatalogItemStatus.ACTIVE);
    }

    @Test
    void shouldKeepSnapshotStatusWhenItemIsDeactivated() {
        CatalogItem item = existingItem(CatalogItemStatus.ACTIVE);
        CatalogItem snapshot = item.snapshot();

        item.deactivate();

        assertThat(snapshot.status()).isEqualTo(CatalogItemStatus.ACTIVE);
    }

    @Test
    void shouldKeepSnapshotVersionWhenItemIsUpdated() {
        CatalogItem item = existingItem(CatalogItemStatus.ACTIVE);
        CatalogItem snapshot = item.snapshot();

        item.update(detailsWithParent(null), CatalogItemStatus.ACTIVE, CURRENT_VERSION);

        assertThat(snapshot.version()).isEqualTo(CURRENT_VERSION);
    }

    @Test
    void shouldCreateItemWithInitialVersion() {
        CatalogItem item = CatalogItem.create(ID, detailsWithParent(null));

        assertThat(item.version()).isEqualTo(CatalogItem.INITIAL_VERSION);
    }

    @Test
    void shouldRejectItemWhenParentIsItself() {
        assertThatThrownBy(() -> CatalogItem.create(ID, detailsWithParent(ID)))
                .isInstanceOf(InvalidParentCatalogItemException.class);
    }

    @Test
    void shouldRejectItemWhenVersionIsNotPositive() {
        assertThatThrownBy(() -> new CatalogItem(ID, detailsWithParent(null), CatalogItemStatus.ACTIVE, 0L))
                .isInstanceOf(InvalidCatalogItemException.class);
    }

    @Test
    void shouldRejectUpdateWhenParentIsItself() {
        CatalogItem item = existingItem(CatalogItemStatus.ACTIVE);

        assertThatThrownBy(() -> item.update(detailsWithParent(ID), CatalogItemStatus.ACTIVE, CURRENT_VERSION))
                .isInstanceOf(InvalidParentCatalogItemException.class);
    }

    @Test
    void shouldRejectUpdateWhenStatusIsMissing() {
        CatalogItem item = existingItem(CatalogItemStatus.ACTIVE);

        assertThatThrownBy(() -> item.update(detailsWithParent(null), null, CURRENT_VERSION))
                .isInstanceOf(InvalidCatalogItemException.class);
    }

    @Test
    void shouldRejectUpdateWhenExpectedVersionIsStale() {
        CatalogItem item = existingItem(CatalogItemStatus.ACTIVE);

        assertThatThrownBy(() -> item.update(detailsWithParent(null), CatalogItemStatus.ACTIVE, CURRENT_VERSION - 1))
                .isInstanceOf(CatalogItemVersionConflictException.class);
    }

    @Test
    void shouldIncrementVersionWhenUpdated() {
        CatalogItem item = existingItem(CatalogItemStatus.ACTIVE);

        item.update(detailsWithParent(null), CatalogItemStatus.ACTIVE, CURRENT_VERSION);

        assertThat(item.version()).isEqualTo(CURRENT_VERSION + 1);
    }

    @Test
    void shouldMarkItemInactiveWhenDeactivated() {
        CatalogItem item = existingItem(CatalogItemStatus.ACTIVE);

        item.deactivate();

        assertThat(item.status()).isEqualTo(CatalogItemStatus.INACTIVE);
    }

    @Test
    void shouldIncrementVersionWhenDeactivated() {
        CatalogItem item = existingItem(CatalogItemStatus.ACTIVE);

        item.deactivate();

        assertThat(item.version()).isEqualTo(CURRENT_VERSION + 1);
    }

    @Test
    void shouldKeepVersionWhenDeactivatingInactiveItem() {
        CatalogItem item = existingItem(CatalogItemStatus.INACTIVE);

        item.deactivate();

        assertThat(item.version()).isEqualTo(CURRENT_VERSION);
    }

    @Test
    void shouldRejectIdentifierWhenValueIsNotPositive() {
        assertThatThrownBy(() -> new CatalogItemId(0)).isInstanceOf(InvalidCatalogItemException.class);
    }
}
