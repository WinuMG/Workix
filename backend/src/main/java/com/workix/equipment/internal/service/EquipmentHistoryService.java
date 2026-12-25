package com.workix.equipment.internal.service;

import com.workix.equipment.EquipmentHistorySource;
import com.workix.equipment.EquipmentHistorySource.Entry;
import com.workix.equipment.EquipmentHistorySource.Kind;
import com.workix.equipment.internal.domain.EquipmentRepository;
import com.workix.identity.CurrentUser;
import com.workix.identity.CurrentUserProvider;
import com.workix.shared.error.NotFoundException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Everything that happened to one piece of equipment, in one list, newest first (US-04.2, sub-task 04.2.1). Works the
 * same for retired equipment: its history stays readable.
 */
@Service
public class EquipmentHistoryService {

    /** Newest first; at the same moment a repair is listed above the breakdown that caused it. */
    private static final Comparator<HistoryItem> NEWEST_FIRST =
            Comparator.comparing((HistoryItem item) -> item.entry().at()).reversed()
                    .thenComparing(HistoryItem::kind);

    private final EquipmentRepository equipment;
    private final ObjectProvider<EquipmentHistorySource> sources;
    private final CurrentUserProvider currentUser;

    EquipmentHistoryService(EquipmentRepository equipment, ObjectProvider<EquipmentHistorySource> sources,
            CurrentUserProvider currentUser) {
        this.equipment = equipment;
        this.sources = sources;
        this.currentUser = currentUser;
    }

    public record HistoryItem(Kind kind, Entry entry) {
    }

    /**
     * One page of the history. Any record on the page is among the newest {@code offset + size} of its own kind, so
     * each source is asked for that many and the merged list is cut to the page.
     *
     * @param kinds which records to include; empty or {@code null} for all. Kinds the user may not read are left out.
     */
    @Transactional(readOnly = true)
    public Page<HistoryItem> history(UUID equipmentId, Set<Kind> kinds, Pageable pageable) {
        if (!equipment.existsById(equipmentId)) {
            throw NotFoundException.of("Equipment", equipmentId);
        }
        CurrentUser user = currentUser.require();
        List<EquipmentHistorySource> readable = sources.stream()
                .filter(source -> kinds == null || kinds.isEmpty() || kinds.contains(source.kind()))
                .filter(source -> user.hasPermission(source.readPermission()))
                .toList();
        long total = readable.stream().mapToLong(source -> source.count(equipmentId)).sum();
        if (pageable.getOffset() >= total) {
            return new PageImpl<>(List.of(), pageable, total);
        }
        int limit = Math.toIntExact(Math.min(total, pageable.getOffset() + pageable.getPageSize()));
        List<HistoryItem> newest = new ArrayList<>();
        for (EquipmentHistorySource source : readable) {
            source.newest(equipmentId, limit).forEach(entry -> newest.add(new HistoryItem(source.kind(), entry)));
        }
        // A stable sort: records of one kind keep the order their source gave them, so pages never overlap.
        newest.sort(NEWEST_FIRST);
        return new PageImpl<>(newest.stream().skip(pageable.getOffset()).limit(pageable.getPageSize()).toList(),
                pageable, total);
    }
}
