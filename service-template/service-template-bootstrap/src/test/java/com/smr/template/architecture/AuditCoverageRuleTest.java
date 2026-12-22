package com.smr.template.architecture;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.smr.template.architecture.fixture.domain.port.SampleRepository;
import com.smr.template.architecture.fixture.infrastructure.AuditedSampleAdapter;
import com.smr.template.architecture.fixture.infrastructure.ExemptSampleAdapter;
import com.smr.template.architecture.fixture.infrastructure.UnauditedSampleAdapter;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.Test;

/** Comprueba que la regla de auditoría opt-out (ADR-026 §3.6) distingue los adaptadores que no auditan. */
class AuditCoverageRuleTest {

    private final ArchRule rule = HexagonalArchitectureTest
            .auditEveryAggregateRepositoryAdapter("com.smr.template.architecture.fixture.infrastructure..");

    @Test
    void shouldRejectRepositoryAdapterThatNeitherAuditsNorIsExempt() {
        var classes = new ClassFileImporter().importClasses(SampleRepository.class, UnauditedSampleAdapter.class);

        assertThatThrownBy(() -> rule.check(classes)).isInstanceOf(AssertionError.class)
                .hasMessageContaining(UnauditedSampleAdapter.class.getName());
    }

    @Test
    void shouldAcceptRepositoryAdapterThatUsesAuditTrail() {
        var classes = new ClassFileImporter().importClasses(SampleRepository.class, AuditedSampleAdapter.class);

        assertThatCode(() -> rule.check(classes)).doesNotThrowAnyException();
    }

    @Test
    void shouldAcceptRepositoryAdapterAnnotatedWithAuditExempt() {
        var classes = new ClassFileImporter().importClasses(SampleRepository.class, ExemptSampleAdapter.class);

        assertThatCode(() -> rule.check(classes)).doesNotThrowAnyException();
    }
}
