package com.workix.failureanalysis.internal.domain;

import com.workix.failureanalysis.DowntimeReason;
import com.workix.failureanalysis.ProductionImpact;
import com.workix.failureanalysis.internal.domain.DowntimeEvent.Details;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.InvalidStateTransitionException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DowntimeEventTest {

    static final Instant EIGHT = Instant.parse("2026-11-02T08:00:00Z");
    static final Instant NINE = EIGHT.plus(Duration.ofHours(1));
    static final Instant TEN = EIGHT.plus(Duration.ofHours(2));

    final UUID press = UUID.randomUUID();
    final UUID manager = UUID.randomUUID();

    static Details details(DowntimeReason reason) {
        return new Details(reason, ProductionImpact.STOPPED, null, null);
    }

    DowntimeEvent open() {
        return new DowntimeEvent(press, EIGHT, null, details(DowntimeReason.BREAKDOWN), DowntimeSource.MANUAL,
                manager);
    }

    @Test
    void aBreakdownOpensUnplannedDowntimeLinkedToItsReportAndWorkOrder() {
        UUID report = UUID.randomUUID();
        UUID order = UUID.randomUUID();
        UUID event = UUID.randomUUID();
        DowntimeEvent downtime = DowntimeEvent.openedByBreakdown(press, EIGHT, ProductionImpact.REDUCED, report,
                order, event, manager);

        assertThat(downtime.isOpen()).isTrue();
        assertThat(downtime.getReason()).isEqualTo(DowntimeReason.BREAKDOWN);
        assertThat(downtime.getReason().planned()).isFalse();
        assertThat(downtime.getSource()).isEqualTo(DowntimeSource.BREAKDOWN);
        assertThat(downtime.getFailureReportId()).isEqualTo(report);
        assertThat(downtime.getWorkOrderId()).isEqualTo(order);
        assertThat(downtime.getSourceEventId()).isEqualTo(event);
        assertThat(downtime.getClosedBy()).isNull();
    }

    @Test
    void closingEndsThePeriodOnce() {
        DowntimeEvent downtime = open();
        downtime.close(NINE, manager);

        assertThat(downtime.isOpen()).isFalse();
        assertThat(downtime.getEndedAt()).isEqualTo(NINE);
        assertThat(downtime.getClosedBy()).isEqualTo(manager);
        assertThat(downtime.duration(TEN)).isEqualTo(Duration.ofHours(1));
        assertThatThrownBy(() -> downtime.close(TEN, manager)).isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void aPeriodEndsAfterItStarts() {
        assertThatThrownBy(() -> open().close(EIGHT, manager))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("A downtime period must end after it starts.");
        assertThatThrownBy(() -> new DowntimeEvent(press, NINE, EIGHT, details(DowntimeReason.BREAKDOWN),
                DowntimeSource.MANUAL, manager)).isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void anOpenEventLastsUntilNow() {
        assertThat(open().duration(TEN)).isEqualTo(Duration.ofHours(2));
        assertThat(open().duration(EIGHT.minusSeconds(60))).isEqualTo(Duration.ZERO);
    }

    @Test
    void splittingLeavesNoGapAndNoOverlap() {
        UUID report = UUID.randomUUID();
        DowntimeEvent first = new DowntimeEvent(press, EIGHT, TEN, details(DowntimeReason.BREAKDOWN),
                DowntimeSource.MANUAL, manager);
        first.link(report, null);
        Details waiting = new Details(DowntimeReason.WAITING_FOR_PARTS, ProductionImpact.STOPPED,
                new BigDecimal("120"), "Bearing on order");

        DowntimeEvent second = first.splitAt(NINE, waiting, manager);

        assertThat(first.getEndedAt()).isEqualTo(NINE).isEqualTo(second.getStartedAt());
        assertThat(second.getEndedAt()).isEqualTo(TEN);
        assertThat(second.getSource()).isEqualTo(DowntimeSource.SPLIT);
        assertThat(second.getReason()).isEqualTo(DowntimeReason.WAITING_FOR_PARTS);
        assertThat(second.getLostProduction()).isEqualByComparingTo("120");
        assertThat(second.getFailureReportId()).isEqualTo(report);
        assertThat(first.getReason()).isEqualTo(DowntimeReason.BREAKDOWN);
    }

    @Test
    void anOpenEventSplitsIntoAClosedAndAnOpenPart() {
        DowntimeEvent first = open();
        DowntimeEvent second = first.splitAt(NINE, details(DowntimeReason.WAITING_FOR_TECHNICIAN), manager);

        assertThat(first.isOpen()).isFalse();
        assertThat(second.isOpen()).isTrue();
        assertThat(second.getClosedBy()).isNull();
    }

    @Test
    void splitsHappenStrictlyInsideThePeriod() {
        DowntimeEvent closed = new DowntimeEvent(press, EIGHT, TEN, details(DowntimeReason.BREAKDOWN),
                DowntimeSource.MANUAL, manager);
        for (Instant outside : new Instant[] {EIGHT, TEN, EIGHT.minusSeconds(1), TEN.plusSeconds(1)}) {
            assertThatThrownBy(() -> closed.splitAt(outside, details(DowntimeReason.BREAKDOWN), manager))
                    .isInstanceOf(BusinessRuleException.class)
                    .extracting("errorCode").hasToString("SPLIT_OUTSIDE_PERIOD");
        }
    }

    @Test
    void reschedulingKeepsAnOpenEventOpenAndAClosedOneClosed() {
        DowntimeEvent downtime = open();
        assertThatThrownBy(() -> downtime.reschedule(EIGHT, NINE)).isInstanceOf(BusinessRuleException.class);
        downtime.reschedule(NINE, null);
        assertThat(downtime.getStartedAt()).isEqualTo(NINE);

        downtime.close(TEN, manager);
        assertThatThrownBy(() -> downtime.reschedule(NINE, null)).isInstanceOf(BusinessRuleException.class);
        downtime.reschedule(EIGHT, NINE);
        assertThat(downtime.getEndedAt()).isEqualTo(NINE);
    }

    @Test
    void theReasonOtherNeedsANote() {
        assertThatThrownBy(() -> new Details(DowntimeReason.OTHER, ProductionImpact.NONE, null, "  "))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("errorCode").hasToString("DOWNTIME_NOTE_REQUIRED");
        assertThat(new Details(DowntimeReason.OTHER, ProductionImpact.NONE, null, " Fire drill ").notes())
                .isEqualTo("Fire drill");
    }

    @Test
    void plannedReasonsAreTheOnesTheFactoryChose() {
        assertThat(DowntimeReason.PLANNED_MAINTENANCE.planned()).isTrue();
        assertThat(DowntimeReason.SETUP_CHANGEOVER.planned()).isTrue();
        assertThat(DowntimeReason.WAITING_FOR_PARTS.planned()).isFalse();
    }

    @Test
    void theBreakdownImpactRatingMapsToAProductionImpact() {
        assertThat(ProductionImpact.ofRating(1)).isEqualTo(ProductionImpact.NONE);
        assertThat(ProductionImpact.ofRating(2)).isEqualTo(ProductionImpact.REDUCED);
        assertThat(ProductionImpact.ofRating(3)).isEqualTo(ProductionImpact.REDUCED);
        assertThat(ProductionImpact.ofRating(4)).isEqualTo(ProductionImpact.STOPPED);
        assertThat(ProductionImpact.ofRating(5)).isEqualTo(ProductionImpact.STOPPED);
        assertThatThrownBy(() -> ProductionImpact.ofRating(6)).isInstanceOf(IllegalArgumentException.class);
    }
}
