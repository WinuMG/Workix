package com.workix.equipment.internal.service;

import com.workix.equipment.EquipmentHistorySource;
import com.workix.equipment.EquipmentHistorySource.Entry;
import com.workix.equipment.EquipmentHistorySource.Kind;
import com.workix.equipment.internal.domain.EquipmentRepository;
import com.workix.equipment.internal.service.EquipmentHistoryService.HistoryItem;
import com.workix.identity.CurrentUser;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.Permission;
import com.workix.shared.error.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/** Merging the sources of an equipment's history into one paged list (US-04.2). */
class EquipmentHistoryServiceTest {

    static final UUID PRESS = UUID.randomUUID();
    static final Instant T0 = Instant.parse("2026-11-02T08:00:00Z");

    final EquipmentRepository equipment = mock(EquipmentRepository.class);
    final CurrentUserProvider currentUser = mock(CurrentUserProvider.class);
    final List<EquipmentHistorySource> sources = new ArrayList<>();
    EquipmentHistoryService service;

    @BeforeEach
    void setUp() {
        @SuppressWarnings("unchecked")
        ObjectProvider<EquipmentHistorySource> provider = mock(ObjectProvider.class);
        given(provider.stream()).willAnswer(call -> sources.stream());
        given(equipment.existsById(PRESS)).willReturn(true);
        userMay(Permission.WORK_ORDER_READ, Permission.FAILURE_READ, Permission.DOWNTIME_READ);
        service = new EquipmentHistoryService(equipment, provider, currentUser);
    }

    void userMay(Permission... permissions) {
        given(currentUser.require()).willReturn(new CurrentUser(UUID.randomUUID(), UUID.randomUUID(),
                "user@example.com", Set.of(permissions)));
    }

    /** A source whose records are named {@code title} and happened this many hours after {@link #T0}, newest first. */
    void source(Kind kind, Permission permission, String title, int... hours) {
        List<Entry> entries = Arrays.stream(hours)
                .mapToObj(hour -> new Entry(UUID.randomUUID(), null, title + hour, "X", "Y", T0.plusSeconds(hour * 3600L),
                        null))
                .toList();
        sources.add(new EquipmentHistorySource() {
            @Override
            public Kind kind() {
                return kind;
            }

            @Override
            public Permission readPermission() {
                return permission;
            }

            @Override
            public long count(UUID equipmentId) {
                return entries.size();
            }

            @Override
            public List<Entry> newest(UUID equipmentId, int limit) {
                return entries.stream().limit(limit).toList();
            }

            @Override
            public long countBetween(Instant from, Instant to, UUID equipmentId) {
                throw new UnsupportedOperationException("only for reports");
            }

            @Override
            public List<EquipmentEntry> between(Instant from, Instant to, UUID equipmentId) {
                throw new UnsupportedOperationException("only for reports");
            }
        });
    }

    void threeSources() {
        source(Kind.BREAKDOWN, Permission.FAILURE_READ, "breakdown", 9, 5, 1);
        source(Kind.DOWNTIME, Permission.DOWNTIME_READ, "downtime", 9, 1);
        source(Kind.WORK_ORDER, Permission.WORK_ORDER_READ, "order", 10, 6, 2);
    }

    static List<String> titles(Page<HistoryItem> page) {
        return page.getContent().stream().map(item -> item.entry().title()).toList();
    }

    @Test
    void mergesTheSourcesNewestFirst() {
        threeSources();

        Page<HistoryItem> page = service.history(PRESS, null, PageRequest.of(0, 20));

        assertThat(titles(page)).containsExactly("order10", "downtime9", "breakdown9", "order6", "breakdown5",
                "order2", "downtime1", "breakdown1");
        assertThat(page.getTotalElements()).isEqualTo(8);
    }

    @Test
    void pagesShowEveryRecordOnce() {
        threeSources();

        List<String> all = new ArrayList<>();
        for (int page = 0; page < 3; page++) {
            all.addAll(titles(service.history(PRESS, Set.of(), PageRequest.of(page, 3))));
        }

        assertThat(all).isEqualTo(titles(service.history(PRESS, null, PageRequest.of(0, 20))));
        assertThat(service.history(PRESS, null, PageRequest.of(3, 3))).isEmpty();
        assertThat(service.history(PRESS, null, PageRequest.of(Integer.MAX_VALUE, 100)).getTotalElements())
                .isEqualTo(8);
    }

    @Test
    void recordsOfTheSameMomentKeepTheirOrderAcrossPages() {
        source(Kind.WORK_ORDER, Permission.WORK_ORDER_READ, "order", 3, 3, 3, 3);
        List<UUID> inOrder = service.history(PRESS, null, PageRequest.of(0, 4)).stream()
                .map(item -> item.entry().id()).toList();

        assertThat(service.history(PRESS, null, PageRequest.of(1, 2)).stream().map(item -> item.entry().id()))
                .containsExactlyElementsOf(inOrder.subList(2, 4));
    }

    @Test
    void leavesOutWhatTheUserMayNotRead() {
        threeSources();
        userMay(Permission.DOWNTIME_READ);

        Page<HistoryItem> page = service.history(PRESS, null, PageRequest.of(0, 20));

        assertThat(titles(page)).containsExactly("downtime9", "downtime1");
        assertThat(page.getTotalElements()).isEqualTo(2);
    }

    @Test
    void includesOnlyTheAskedKinds() {
        threeSources();

        assertThat(titles(service.history(PRESS, Set.of(Kind.BREAKDOWN, Kind.INVESTIGATION), PageRequest.of(0, 20))))
                .containsExactly("breakdown9", "breakdown5", "breakdown1");
    }

    @Test
    void equipmentWithoutHistoryHasAnEmptyList() {
        assertThat(service.history(PRESS, null, PageRequest.of(0, 20))).isEmpty();
    }

    @Test
    void unknownEquipmentIsNotFound() {
        assertThatThrownBy(() -> service.history(UUID.randomUUID(), null, PageRequest.of(0, 20)))
                .isInstanceOf(NotFoundException.class);
    }
}
