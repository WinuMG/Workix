package com.workix.equipment.internal.web;

import com.workix.equipment.EquipmentHistorySource.Kind;
import com.workix.equipment.internal.service.EquipmentHistoryService;
import com.workix.equipment.internal.service.EquipmentHistoryService.HistoryItem;
import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.shared.web.ApiPaths;
import com.workix.shared.web.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.V1 + "/equipment/{id}/history")
@Tag(name = "Equipment")
class EquipmentHistoryController {

    private final EquipmentHistoryService history;

    EquipmentHistoryController(EquipmentHistoryService history) {
        this.history = history;
    }

    @GetMapping
    @RequiresPermission(Permission.EQUIPMENT_READ)
    @Operation(summary = "Get the history of one piece of equipment", description = """
            Its work orders, breakdowns, investigations and downtime in one list, always newest first (US-04.2); sort \
            is ignored. Also for retired equipment. Records the caller may not read elsewhere are left out: work \
            orders need WORK_ORDER_READ, breakdowns and investigations FAILURE_READ and downtime DOWNTIME_READ; \
            technicians see only the investigations they investigate or own an action in. Repeat kind to include \
            several.""")
    PageResponse<HistoryEntryResponse> history(@PathVariable UUID id,
            @RequestParam(name = "kind", required = false) Set<Kind> kinds, @ParameterObject Pageable pageable) {
        return PageResponse.of(history.history(id, kinds, pageable), HistoryEntryResponse::of);
    }

    /**
     * One record of the history.
     *
     * @param id        the work order, breakdown report, investigation or downtime event
     * @param reference for example {@code WO-000042}; downtime has none
     * @param title     the work order's title, the symptoms, the downtime's notes or the root cause found
     * @param category  work order type, failure category or downtime reason
     * @param status    work order, failure report or investigation status, or OPEN or CLOSED for downtime
     * @param at        when it happened; the list is in this order
     * @param until     when it was over
     */
    record HistoryEntryResponse(Kind kind, UUID id, String reference, String title, String category, String status,
            Instant at, Instant until) {

        static HistoryEntryResponse of(HistoryItem item) {
            return new HistoryEntryResponse(item.kind(), item.entry().id(), item.entry().reference(),
                    item.entry().title(), item.entry().category(), item.entry().status(), item.entry().at(),
                    item.entry().until());
        }
    }
}
