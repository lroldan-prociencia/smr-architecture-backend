package com.smr.template.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;

import com.smr.template.application.command.CreateCatalogItemCommand;
import com.smr.template.application.command.DeactivateCatalogItemCommand;
import com.smr.template.application.command.UpdateCatalogItemCommand;
import com.smr.template.application.query.GetCatalogItemQuery;
import com.smr.template.domain.exception.CatalogItemNotFoundException;
import com.smr.template.domain.exception.CatalogItemVersionConflictException;
import com.smr.template.domain.exception.InvalidParentCatalogItemException;
import com.smr.template.domain.model.CatalogItem;
import com.smr.template.domain.model.CatalogItemDetails;
import com.smr.template.domain.model.CatalogItemId;
import com.smr.template.domain.model.CatalogItemStatus;
import com.smr.template.domain.port.CatalogItemRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class CatalogItemServiceTest {

    private static final CatalogItemId ITEM_ID = new CatalogItemId(10);
    private static final CatalogItemId PARENT_ID = new CatalogItemId(5);
    private static final CatalogItemId CHILD_ID = new CatalogItemId(20);
    private static final long CURRENT_VERSION = 3L;

    @Mock
    private CatalogItemRepository catalogItemRepository;

    @InjectMocks
    private CatalogItemService catalogItemService;

    private static CatalogItem item(CatalogItemId id, CatalogItemId parentId, CatalogItemStatus status) {
        return new CatalogItem(id, new CatalogItemDetails("MONEDA", null, "Sol peruano", null, null, null, null, parentId),
                status, CURRENT_VERSION);
    }

    private static CreateCatalogItemCommand createCommand(Integer parentId) {
        return new CreateCatalogItemCommand("MONEDA", "PEN", "Sol peruano", null, 1, null, null, parentId);
    }

    private static UpdateCatalogItemCommand updateCommand(Integer parentId) {
        return updateCommand(parentId, CURRENT_VERSION);
    }

    private static UpdateCatalogItemCommand updateCommand(Integer parentId, long version) {
        return new UpdateCatalogItemCommand(ITEM_ID.value(), "MONEDA", "PEN", "Sol peruano", null, 1, null, null,
                parentId, CatalogItemStatus.ACTIVE, version);
    }

    @Test
    void shouldAssignReservedIdWhenCreatingCatalogItem() {
        given(catalogItemRepository.nextId()).willReturn(ITEM_ID);

        CatalogItem created = catalogItemService.createCatalogItem(createCommand(null));

        assertThat(created.id()).isEqualTo(ITEM_ID);
    }

    @Test
    void shouldPersistCatalogItemWhenCreating() {
        given(catalogItemRepository.nextId()).willReturn(ITEM_ID);

        CatalogItem created = catalogItemService.createCatalogItem(createCommand(null));

        then(catalogItemRepository).should().insert(created);
    }

    @Test
    void shouldRejectCreationWhenParentDoesNotExist() {
        given(catalogItemRepository.findById(PARENT_ID)).willReturn(Optional.empty());

        assertThatThrownBy(() -> catalogItemService.createCatalogItem(createCommand(PARENT_ID.value())))
                .isInstanceOf(InvalidParentCatalogItemException.class);
    }

    @Test
    void shouldThrowNotFoundWhenGettingMissingCatalogItem() {
        given(catalogItemRepository.findById(ITEM_ID)).willReturn(Optional.empty());

        assertThatThrownBy(() -> catalogItemService.getCatalogItem(new GetCatalogItemQuery(ITEM_ID.value())))
                .isInstanceOf(CatalogItemNotFoundException.class);
    }

    @Test
    void shouldThrowNotFoundWhenUpdatingMissingCatalogItem() {
        given(catalogItemRepository.findById(ITEM_ID)).willReturn(Optional.empty());

        assertThatThrownBy(() -> catalogItemService.updateCatalogItem(updateCommand(null)))
                .isInstanceOf(CatalogItemNotFoundException.class);
    }

    @Test
    void shouldRejectUpdateWhenParentIsDescendantOfItem() {
        given(catalogItemRepository.findById(ITEM_ID))
                .willReturn(Optional.of(item(ITEM_ID, null, CatalogItemStatus.ACTIVE)));
        given(catalogItemRepository.findById(CHILD_ID))
                .willReturn(Optional.of(item(CHILD_ID, ITEM_ID, CatalogItemStatus.ACTIVE)));

        assertThatThrownBy(() -> catalogItemService.updateCatalogItem(updateCommand(CHILD_ID.value())))
                .isInstanceOf(InvalidParentCatalogItemException.class);
    }

    @Test
    void shouldPersistCatalogItemWhenUpdateIsValid() {
        given(catalogItemRepository.findById(ITEM_ID))
                .willReturn(Optional.of(item(ITEM_ID, null, CatalogItemStatus.ACTIVE)));

        CatalogItem updated = catalogItemService.updateCatalogItem(updateCommand(null));

        then(catalogItemRepository).should().update(any(), eq(updated));
    }

    @Test
    void shouldPassLoadedStateAsPreviousWhenUpdating() {
        given(catalogItemRepository.findById(ITEM_ID))
                .willReturn(Optional.of(item(ITEM_ID, null, CatalogItemStatus.ACTIVE)));

        catalogItemService.updateCatalogItem(updateCommand(null));

        then(catalogItemRepository).should().update(
                argThat(previous -> previous.version() == CURRENT_VERSION && previous.details().code() == null), any());
    }

    @Test
    void shouldStoreInactiveStatusWhenDeactivatingActiveItem() {
        given(catalogItemRepository.findById(ITEM_ID))
                .willReturn(Optional.of(item(ITEM_ID, null, CatalogItemStatus.ACTIVE)));

        catalogItemService.deactivateCatalogItem(new DeactivateCatalogItemCommand(ITEM_ID.value()));

        then(catalogItemRepository).should()
                .updateStatus(any(), argThat(item -> item.status() == CatalogItemStatus.INACTIVE));
    }

    @Test
    void shouldPassActiveStateAsPreviousWhenDeactivating() {
        given(catalogItemRepository.findById(ITEM_ID))
                .willReturn(Optional.of(item(ITEM_ID, null, CatalogItemStatus.ACTIVE)));

        catalogItemService.deactivateCatalogItem(new DeactivateCatalogItemCommand(ITEM_ID.value()));

        then(catalogItemRepository).should()
                .updateStatus(argThat(previous -> previous.status() == CatalogItemStatus.ACTIVE), any());
    }

    @Test
    void shouldSkipWriteWhenDeactivatingAlreadyInactiveItem() {
        given(catalogItemRepository.findById(ITEM_ID))
                .willReturn(Optional.of(item(ITEM_ID, null, CatalogItemStatus.INACTIVE)));

        catalogItemService.deactivateCatalogItem(new DeactivateCatalogItemCommand(ITEM_ID.value()));

        then(catalogItemRepository).should(never()).updateStatus(any(), any());
    }

    @Test
    void shouldRejectUpdateWhenVersionIsStale() {
        given(catalogItemRepository.findById(ITEM_ID))
                .willReturn(Optional.of(item(ITEM_ID, null, CatalogItemStatus.ACTIVE)));

        assertThatThrownBy(() -> catalogItemService.updateCatalogItem(updateCommand(null, CURRENT_VERSION - 1)))
                .isInstanceOf(CatalogItemVersionConflictException.class);
    }

    @Test
    void shouldNotPersistWhenVersionIsStale() {
        given(catalogItemRepository.findById(ITEM_ID))
                .willReturn(Optional.of(item(ITEM_ID, null, CatalogItemStatus.ACTIVE)));

        try {
            catalogItemService.updateCatalogItem(updateCommand(null, CURRENT_VERSION - 1));
        } catch (CatalogItemVersionConflictException expected) {
            // la regla verificada es que no se escribe
        }

        then(catalogItemRepository).should(never()).update(any(), any());
    }
}
