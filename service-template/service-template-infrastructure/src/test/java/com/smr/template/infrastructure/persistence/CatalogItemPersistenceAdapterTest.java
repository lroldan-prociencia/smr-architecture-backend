package com.smr.template.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;

import com.smr.template.domain.exception.CatalogItemVersionConflictException;
import com.smr.template.domain.model.CatalogItem;
import com.smr.template.domain.model.CatalogItemDetails;
import com.smr.template.domain.model.CatalogItemId;
import com.smr.template.domain.model.CatalogItemStatus;
import com.smr.template.domain.port.AuditEntry;
import com.smr.template.domain.port.AuditFieldChange;
import com.smr.template.domain.port.AuditTrail;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class CatalogItemPersistenceAdapterTest {

    private static final CatalogItemId ID = new CatalogItemId(10);

    @Mock
    private CatalogItemMapper catalogItemMapper;

    @Mock
    private AuditTrail auditTrail;

    @InjectMocks
    private CatalogItemPersistenceAdapter adapter;

    private static CatalogItem item(String description, long version) {
        return new CatalogItem(ID, new CatalogItemDetails("MONEDA", "PEN", description, null, 1, null, null, null),
                CatalogItemStatus.ACTIVE, version);
    }

    @Test
    void shouldAuditOnlyChangedFieldsWhenUpdating() {
        given(catalogItemMapper.update(any())).willReturn(1);
        ArgumentCaptor<AuditEntry> entry = ArgumentCaptor.forClass(AuditEntry.class);

        adapter.update(item("Sol", 3), item("Sol peruano", 4));

        then(auditTrail).should().record(entry.capture());
        assertThat(entry.getValue().changes()).containsExactly(new AuditFieldChange("description", "Sol", "Sol peruano"));
    }

    @Test
    void shouldNotAuditWhenVersionConflicts() {
        given(catalogItemMapper.update(any())).willReturn(0);

        assertThatThrownBy(() -> adapter.update(item("Sol", 3), item("Sol peruano", 4)))
                .isInstanceOf(CatalogItemVersionConflictException.class);
        then(auditTrail).should(never()).record(any());
    }

    @Test
    void shouldAuditDeactivationAsStatusChange() {
        CatalogItem previous = item("Sol", 3);
        CatalogItem deactivated = previous.snapshot();
        deactivated.deactivate();
        given(catalogItemMapper.updateStatus(10, 0, 4)).willReturn(1);
        ArgumentCaptor<AuditEntry> entry = ArgumentCaptor.forClass(AuditEntry.class);

        adapter.updateStatus(previous, deactivated);

        then(auditTrail).should().record(entry.capture());
        assertThat(entry.getValue().changes()).containsExactly(new AuditFieldChange("statusCode", 1, 0));
    }
}
