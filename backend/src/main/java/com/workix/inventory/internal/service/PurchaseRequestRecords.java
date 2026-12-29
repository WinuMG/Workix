package com.workix.inventory.internal.service;

import com.workix.inventory.DraftPurchaseRequests;
import com.workix.inventory.InventoryErrorCode;
import com.workix.inventory.PurchaseRequestStatus;
import com.workix.inventory.PurchaseRequestStatusChanged;
import com.workix.inventory.internal.domain.PurchaseOrigin;
import com.workix.inventory.internal.domain.PurchaseRequest;
import com.workix.inventory.internal.domain.PurchaseRequest.Item;
import com.workix.inventory.internal.domain.PurchaseRequest.Plan;
import com.workix.inventory.internal.domain.PurchaseRequestRepository;
import com.workix.inventory.internal.domain.SparePart;
import com.workix.inventory.internal.domain.SparePartRepository;
import com.workix.inventory.internal.domain.Supplier;
import com.workix.inventory.internal.domain.SupplierRepository;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.tenant.TenantContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Creates purchase requests, by hand or for an accepted recommendation (US-13.3), and announces their steps. Numbers
 * are handed out one at a time per organization, under a lock that is held until the request is saved.
 */
@Component
class PurchaseRequestRecords implements DraftPurchaseRequests {

    private static final int REASON_LENGTH = 1000;

    private final PurchaseRequestRepository requests;
    private final SparePartRepository parts;
    private final SupplierRepository suppliers;
    private final ApplicationEventPublisher events;

    PurchaseRequestRecords(PurchaseRequestRepository requests, SparePartRepository parts,
            SupplierRepository suppliers, ApplicationEventPublisher events) {
        this.requests = requests;
        this.parts = parts;
        this.suppliers = suppliers;
        this.events = events;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    PurchaseRequest create(PurchaseOrigin origin, Plan plan, UUID requestedBy) {
        lockNumbers();
        return save(origin, plan, requestedBy);
    }

    /** Two recommendations at the same moment cannot both draft one: the look for an open request is under the lock. */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID create(UUID partId, BigDecimal quantity, String reason, UUID requestedBy) {
        lockNumbers();
        List<PurchaseRequest> open = requests.findCovering(partId, PurchaseRequestStatus.OPEN, Limit.of(1));
        if (!open.isEmpty()) {
            return open.getFirst().getId();
        }
        SparePart part = parts.findById(partId).orElseThrow(() -> new BusinessRuleException(
                InventoryErrorCode.UNKNOWN_PART, "Spare part " + partId + " was not found."));
        UUID supplier = part.getPreferredSupplierId() == null ? null
                : suppliers.findById(part.getPreferredSupplierId()).filter(Supplier::isActive).map(Supplier::getId)
                        .orElse(null);
        String text = reason != null && reason.length() > REASON_LENGTH ? reason.substring(0, REASON_LENGTH) : reason;
        return save(PurchaseOrigin.RECOMMENDATION, new Plan(supplier, text, null,
                List.of(new Item(partId, quantity, part.getAverageUnitCost()))), requestedBy).getId();
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, PurchaseRequestSummary> findAll(Collection<UUID> ids) {
        return ids.isEmpty() ? Map.of() : requests.findAllById(ids).stream()
                .collect(Collectors.toMap(PurchaseRequest::getId, request -> new PurchaseRequestSummary(
                        request.getId(), request.numberLabel(), request.getStatus().name(), request.isWithdrawn())));
    }

    private PurchaseRequest save(PurchaseOrigin origin, Plan plan, UUID requestedBy) {
        PurchaseRequest request = requests.saveAndFlush(
                new PurchaseRequest(requests.findHighestNumber() + 1, origin, requestedBy, plan));
        announce(request, null, requestedBy, null);
        return request;
    }

    /** Call it after the change was flushed. */
    void announce(PurchaseRequest request, PurchaseRequestStatus previous, UUID by, String reason) {
        events.publishEvent(new PurchaseRequestStatusChanged(UUID.randomUUID(), request.getOrganizationId(),
                request.getId(), request.getNumber(), previous, request.getStatus(), request.getRequestedBy(), by,
                reason));
    }

    private void lockNumbers() {
        UUID organization = TenantContext.currentOrganization().orElseThrow(
                () -> new IllegalStateException("Purchase request numbers need an organization scope"));
        requests.lockUntilCommit("purchase_request_number:" + organization);
    }
}
