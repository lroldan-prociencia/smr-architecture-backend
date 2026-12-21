package com.smr.template.infrastructure.audit;

import static org.assertj.core.api.Assertions.assertThat;

import com.smr.template.domain.port.AuditFieldChange;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RowChangesTest {

    private static final Set<String> IGNORED = Set.of("id", "version");

    record SampleRow(Integer id, String code, String description, Long version) {
    }

    @Test
    void shouldReturnOnlyChangedFields() {
        List<AuditFieldChange> changes = RowChanges.between(new SampleRow(1, "PEN", "Sol", 1L),
                new SampleRow(1, "PEN", "Sol peruano", 2L), IGNORED);

        assertThat(changes).containsExactly(new AuditFieldChange("description", "Sol", "Sol peruano"));
    }

    @Test
    void shouldReturnNoChangesWhenOnlyVersionChanged() {
        List<AuditFieldChange> changes = RowChanges.between(new SampleRow(1, "PEN", "Sol", 1L),
                new SampleRow(1, "PEN", "Sol", 2L), IGNORED);

        assertThat(changes).isEmpty();
    }

    @Test
    void shouldReturnEveryNonNullFieldWhenThereIsNoPreviousRow() {
        List<AuditFieldChange> changes = RowChanges.between(null, new SampleRow(1, "PEN", null, 1L), IGNORED);

        assertThat(changes).containsExactly(new AuditFieldChange("code", null, "PEN"));
    }
}
