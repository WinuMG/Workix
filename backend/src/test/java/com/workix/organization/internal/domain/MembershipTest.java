package com.workix.organization.internal.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

class MembershipTest {

    private static final Instant JOINED = Instant.parse("2026-11-02T08:00:00Z");

    private final UUID manager = UUID.randomUUID();
    private final TeamMember member = new TeamMember(UUID.randomUUID(), UUID.randomUUID(), JOINED, manager);

    @Test
    void endingKeepsWhenItBeganAndWhoEndedIt() {
        UUID other = UUID.randomUUID();
        assertThat(member.isCurrent()).isTrue();

        member.end(JOINED.plusSeconds(3600), other);

        assertThat(member.isCurrent()).isFalse();
        assertThat(member.getJoinedAt()).isEqualTo(JOINED);
        assertThat(member.getAddedBy()).isEqualTo(manager);
        assertThat(member.getLeftAt()).isEqualTo(JOINED.plusSeconds(3600));
        assertThat(member.getRemovedBy()).isEqualTo(other);
    }

    @Test
    void anEndedMembershipIsHistoryAndCannotBeEndedAgain() {
        member.end(JOINED.plusSeconds(60), manager);

        assertThatIllegalStateException().isThrownBy(() -> member.end(JOINED.plusSeconds(120), manager));
        assertThat(member.getLeftAt()).isEqualTo(JOINED.plusSeconds(60));
    }

    @Test
    void neverEndsBeforeItBegan() {
        member.end(JOINED.minusSeconds(1), manager);

        assertThat(member.getLeftAt()).isEqualTo(JOINED);
    }
}
