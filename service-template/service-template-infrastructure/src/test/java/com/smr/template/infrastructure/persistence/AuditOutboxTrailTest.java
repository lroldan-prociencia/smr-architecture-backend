package com.smr.template.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;

import com.smr.template.application.audit.AuditContext;
import com.smr.template.domain.port.AuditEntry;
import com.smr.template.domain.port.AuditFieldChange;
import com.smr.template.infrastructure.audit.AuditOutboxRowFactory;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AuditOutboxTrailTest {

    private static final String ITEM_ID = "0f8e7d6c-5b4a-4392-8170-6f5e4d3c2b1a";
    private static final AuditContext CONTEXT = AuditContext.forSystem("test-task", "corr-1");
    private static final AuditEntry CHANGE = new AuditEntry("CatalogItem", ITEM_ID, 1L, 2L, "UPDATE",
            List.of(new AuditFieldChange("description", "Sol", "Sol peruano")));
    private static final AuditOutboxRow ROW = new AuditOutboxRow("id", OffsetDateTime.now(), "DATA_CHANGE", "M01",
            "test-task", null, "corr-1", null, null, null, null, "OK", "CatalogItem", ITEM_ID, "UPDATE", 1L, 2L, "[]",
            null, "{}");

    @Mock
    private AuditOutboxRowFactory auditOutboxRowFactory;

    @Mock
    private AuditOutboxMapper auditOutboxMapper;

    @InjectMocks
    private AuditOutboxTrail auditTrail;

    @Test
    void shouldFailWhenAuditContextIsMissing() {
        assertThatThrownBy(() -> auditTrail.record(CHANGE)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void shouldInsertEntryIntoAuditOutbox() {
        given(auditOutboxRowFactory.dataChange(CHANGE, CONTEXT)).willReturn(Optional.of(ROW));

        ScopedValue.where(AuditContext.CURRENT, CONTEXT).run(() -> auditTrail.record(CHANGE));

        then(auditOutboxMapper).should().insert(ROW);
    }

    @Test
    void shouldSkipEntryWithoutChanges() {
        AuditEntry noChanges = new AuditEntry("CatalogItem", ITEM_ID, 1L, 2L, "UPDATE", List.of());

        ScopedValue.where(AuditContext.CURRENT, CONTEXT).run(() -> auditTrail.record(noChanges));

        then(auditOutboxMapper).should(never()).insert(any());
    }
}
