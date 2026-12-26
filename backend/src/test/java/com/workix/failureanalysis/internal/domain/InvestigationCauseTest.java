package com.workix.failureanalysis.internal.domain;

import com.workix.failureanalysis.CauseStatus;
import com.workix.failureanalysis.InvestigationStatus;
import com.workix.failureanalysis.InvestigationTrigger;
import com.workix.failureanalysis.RootCauseCategory;
import com.workix.shared.error.InvalidStateTransitionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The rules of a possible cause on a fishbone diagram (US-10.5), without the database. */
class InvestigationCauseTest {

    static final Instant NOW = Instant.parse("2026-11-02T08:00:00Z");

    final UUID technician = UUID.randomUUID();

    InvestigationCause cause() {
        return new InvestigationCause(UUID.randomUUID(), RootCauseCategory.MACHINE, " Seal worn ", technician);
    }

    @Test
    void itStartsAsPossible() {
        InvestigationCause cause = cause();

        assertThat(cause.getStatus()).isEqualTo(CauseStatus.POSSIBLE);
        assertThat(cause.getDescription()).isEqualTo("Seal worn");
        assertThat(cause.getReviewedAt()).isNull();
        assertThatThrownBy(() -> new InvestigationCause(UUID.randomUUID(), RootCauseCategory.MACHINE, " ", technician))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @EnumSource(value = CauseStatus.class, names = {"CONFIRMED", "RULED_OUT"})
    void aReviewSaysWhoCheckedItAndWhatItShowed(CauseStatus outcome) {
        InvestigationCause cause = cause();
        cause.review(outcome, " Measured 2 mm wear ", technician, NOW);

        assertThat(cause.getStatus()).isEqualTo(outcome);
        assertThat(cause.getReviewNote()).isEqualTo("Measured 2 mm wear");
        assertThat(cause.getReviewedBy()).isEqualTo(technician);
        assertThat(cause.getReviewedAt()).isEqualTo(NOW);
    }

    @Test
    void aReviewCanBeChangedOrTakenBack() {
        InvestigationCause cause = cause();
        cause.review(CauseStatus.RULED_OUT, "Looks fine", technician, NOW);
        cause.review(CauseStatus.CONFIRMED, " ", technician, NOW.plusSeconds(60));
        assertThat(cause.getStatus()).isEqualTo(CauseStatus.CONFIRMED);
        assertThat(cause.getReviewNote()).isNull();

        cause.review(CauseStatus.POSSIBLE, "ignored", technician, NOW.plusSeconds(120));
        assertThat(cause.getStatus()).isEqualTo(CauseStatus.POSSIBLE);
        assertThat(cause.getReviewNote()).isNull();
        assertThat(cause.getReviewedBy()).isNull();
        assertThat(cause.getReviewedAt()).isNull();
    }

    @Test
    void onlyACauseThatWasNotCheckedCanBeReworded() {
        InvestigationCause cause = cause();
        cause.change(RootCauseCategory.MATERIAL, "Wrong seal material");
        assertThat(cause.getHeading()).isEqualTo(RootCauseCategory.MATERIAL);
        assertThat(cause.getDescription()).isEqualTo("Wrong seal material");

        cause.review(CauseStatus.CONFIRMED, null, technician, NOW);
        assertThatThrownBy(() -> cause.change(RootCauseCategory.MACHINE, "Something else"))
                .isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void workingOnTheFishboneStartsTheInvestigation() {
        Investigation investigation = InvestigationTest.investigation(InvestigationTrigger.MANUAL);
        investigation.workOnFishbone();
        assertThat(investigation.getStatus()).isEqualTo(InvestigationStatus.IN_PROGRESS);

        investigation.cancel("Opened by mistake", technician, NOW);
        assertThatThrownBy(investigation::workOnFishbone).isInstanceOf(InvalidStateTransitionException.class);
    }
}
