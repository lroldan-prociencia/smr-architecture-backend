package com.smr.template.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;

import com.smr.template.application.audit.AuditContext;
import com.smr.template.domain.port.AuditEntry;
import com.smr.template.domain.port.AuditFieldChange;
import com.smr.template.infrastructure.audit.AuditMessageFactory;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class OutboxAuditTrailTest {

    private static final AuditContext CONTEXT = AuditContext.forSystem("test-task", "corr-1");
    private static final AuditEntry CHANGE = new AuditEntry("CatalogItem", "10", 2, "UPDATE",
            List.of(new AuditFieldChange("description", "Sol", "Sol peruano")));
    private static final OutboxEventRow ROW = new OutboxEventRow("id", "CatalogItem", "10", "x", "y", "{}", null,
            OffsetDateTime.now());

    @Mock
    private AuditMessageFactory auditMessageFactory;

    @Mock
    private OutboxEventMapper outboxEventMapper;

    @InjectMocks
    private OutboxAuditTrail auditTrail;

    @Test
    void shouldFailWhenAuditContextIsMissing() {
        assertThatThrownBy(() -> auditTrail.record(CHANGE)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void shouldInsertEntryIntoOutbox() {
        given(auditMessageFactory.dataChange(CHANGE, CONTEXT)).willReturn(Optional.of(ROW));

        ScopedValue.where(AuditContext.CURRENT, CONTEXT).run(() -> auditTrail.record(CHANGE));

        then(outboxEventMapper).should().insert(ROW);
    }

    @Test
    void shouldSkipEntryWithoutChanges() {
        AuditEntry noChanges = new AuditEntry("CatalogItem", "10", 2, "UPDATE", List.of());

        ScopedValue.where(AuditContext.CURRENT, CONTEXT).run(() -> auditTrail.record(noChanges));

        then(outboxEventMapper).should(never()).insert(any());
    }
}
