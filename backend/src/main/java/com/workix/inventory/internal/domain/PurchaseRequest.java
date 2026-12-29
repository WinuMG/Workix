package com.workix.inventory.internal.domain;

import com.workix.inventory.InventoryErrorCode;
import com.workix.inventory.PurchaseRequestStatus;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.InvalidStateTransitionException;
import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import org.hibernate.annotations.BatchSize;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * A request to buy spare parts (US-09.4) and the rules of its lifecycle (FR-08): it is drafted, submitted, approved or
 * rejected by someone other than the requester, ordered, received in one or more deliveries and closed. Who may take a
 * step is decided by the service; whether the step is possible is decided here.
 */
@Entity
@Table(name = "purchase_request")
public class PurchaseRequest extends OrganizationOwnedEntity {

    private static final Set<PurchaseRequestStatus> CANCELLABLE = EnumSet.of(PurchaseRequestStatus.DRAFT,
            PurchaseRequestStatus.SUBMITTED, PurchaseRequestStatus.APPROVED);

    @Column(name = "number", nullable = false, updatable = false)
    private long number;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private PurchaseRequestStatus status = PurchaseRequestStatus.DRAFT;

    @Enumerated(EnumType.STRING)
    @Column(name = "origin", nullable = false, length = 20, updatable = false)
    private PurchaseOrigin origin;

    @Column(name = "supplier_id")
    private UUID supplierId;

    @Column(name = "reason", length = 1000)
    private String reason;

    @Column(name = "needed_by")
    private LocalDate neededBy;

    @Column(name = "requested_by", nullable = false)
    private UUID requestedBy;

    @Column(name = "submitted_by")
    private UUID submittedBy;

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(name = "decided_by")
    private UUID decidedBy;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Column(name = "decision_note", length = 500)
    private String decisionNote;

    @Column(name = "ordered_by")
    private UUID orderedBy;

    @Column(name = "ordered_at")
    private Instant orderedAt;

    @Column(name = "order_reference", length = 100)
    private String orderReference;

    @Column(name = "expected_on")
    private LocalDate expectedOn;

    @Column(name = "last_received_at")
    private Instant lastReceivedAt;

    @Column(name = "ended_by")
    private UUID endedBy;

    @Column(name = "ended_at")
    private Instant endedAt;

    @Column(name = "end_note", length = 500)
    private String endNote;

    @OneToMany(mappedBy = "purchaseRequest", cascade = CascadeType.ALL, orphanRemoval = true)
    @BatchSize(size = 100)
    @OrderBy("position")
    private List<PurchaseRequestLine> lines = new ArrayList<>();

    protected PurchaseRequest() {
    }

    public PurchaseRequest(long number, PurchaseOrigin origin, UUID requestedBy, Plan plan) {
        this.number = number;
        this.origin = Objects.requireNonNull(origin, "origin");
        this.requestedBy = Objects.requireNonNull(requestedBy, "requestedBy");
        apply(plan);
    }

    /** What one line asks for. */
    public record Item(UUID partId, BigDecimal quantity, BigDecimal estimatedUnitCost) {

        public Item {
            Objects.requireNonNull(partId, "partId");
            Objects.requireNonNull(quantity, "quantity");
            Objects.requireNonNull(estimatedUnitCost, "estimatedUnitCost");
        }
    }

    /**
     * What a draft says.
     *
     * @param supplierId empty until someone knows where to buy
     * @param items      at least one, each part once
     */
    public record Plan(UUID supplierId, String reason, LocalDate neededBy, List<Item> items) {

        public Plan {
            reason = Text.blankToNull(reason);
            items = List.copyOf(items);
            if (items.isEmpty()) {
                throw new IllegalArgumentException("A purchase request needs at least one part");
            }
            Set<UUID> seen = new HashSet<>();
            if (!items.stream().allMatch(item -> seen.add(item.partId()))) {
                throw new BusinessRuleException(InventoryErrorCode.DUPLICATE_PART,
                        "A part can be on a purchase request only once. Enter the total quantity on one line.");
            }
        }
    }

    public static String formatNumber(long number) {
        return String.format(Locale.ROOT, "PR-%06d", number);
    }

    public String numberLabel() {
        return formatNumber(number);
    }

    public void change(Plan plan) {
        require(EnumSet.of(PurchaseRequestStatus.DRAFT), "edit");
        apply(plan);
    }

    /** Lines of parts that stay are kept: a new row for the same part would break the "each part once" rule. */
    private void apply(Plan plan) {
        supplierId = plan.supplierId();
        reason = plan.reason();
        neededBy = plan.neededBy();
        Set<UUID> wanted = plan.items().stream().map(Item::partId).collect(Collectors.toSet());
        lines.removeIf(line -> !wanted.contains(line.getPartId()));
        for (int position = 0; position < plan.items().size(); position++) {
            Item item = plan.items().get(position);
            PurchaseRequestLine line = lines.stream().filter(known -> known.getPartId().equals(item.partId()))
                    .findFirst().orElseGet(() -> {
                        PurchaseRequestLine added = new PurchaseRequestLine(this, item.partId());
                        lines.add(added);
                        return added;
                    });
            line.plan(position, item.quantity(), item.estimatedUnitCost());
        }
        lines.sort((a, b) -> Integer.compare(a.getPosition(), b.getPosition()));
    }

    /**
     * Hands the draft in for approval. Whoever submits a draft that came from a recommendation becomes its requester:
     * the manager who accepted the recommendation only pointed at the shortage and may still decide about the money.
     */
    public void submit(UUID by, Instant at) {
        require(EnumSet.of(PurchaseRequestStatus.DRAFT), "submit");
        submittedBy = Objects.requireNonNull(by, "by");
        if (origin == PurchaseOrigin.RECOMMENDATION) {
            requestedBy = by;
        }
        status = PurchaseRequestStatus.SUBMITTED;
        submittedAt = Objects.requireNonNull(at, "at");
    }

    public void approve(UUID by, String note, Instant at) {
        decide(PurchaseRequestStatus.APPROVED, "approve", by, note, at);
    }

    /** @param why required, so the requester knows what to change */
    public void reject(UUID by, String why, Instant at) {
        Objects.requireNonNull(Text.blankToNull(why), "why");
        decide(PurchaseRequestStatus.REJECTED, "reject", by, why, at);
    }

    private void decide(PurchaseRequestStatus decision, String action, UUID by, String note, Instant at) {
        require(EnumSet.of(PurchaseRequestStatus.SUBMITTED), action);
        if (isOwn(by)) {
            throw new BusinessRuleException(InventoryErrorCode.OWN_PURCHASE_REQUEST,
                    "You requested " + numberLabel() + " yourself; someone else must decide about it.");
        }
        status = decision;
        decidedBy = Objects.requireNonNull(by, "by");
        decidedAt = Objects.requireNonNull(at, "at");
        decisionNote = Text.blankToNull(note);
    }

    /** Whether this person requested it or handed it in, and so may not decide about it. */
    public boolean isOwn(UUID person) {
        return requestedBy.equals(person) || person.equals(submittedBy);
    }

    /** The order was sent to the supplier. */
    public void order(UUID supplierId, String reference, LocalDate expectedOn, UUID by, Instant at) {
        require(EnumSet.of(PurchaseRequestStatus.APPROVED), "order");
        this.supplierId = Objects.requireNonNull(supplierId, "supplierId");
        this.orderReference = Text.blankToNull(reference);
        this.expectedOn = expectedOn;
        this.orderedBy = Objects.requireNonNull(by, "by");
        this.orderedAt = Objects.requireNonNull(at, "at");
        this.status = PurchaseRequestStatus.ORDERED;
    }

    /** Goods can only be received for an order that is still waiting for some. */
    public void requireReceivable() {
        require(PurchaseRequestStatus.ON_ORDER, "receive goods for");
    }

    /** Part of a line arrived; call {@link #received} after the last line of the delivery. */
    public PurchaseRequestLine receive(UUID lineId, BigDecimal quantity) {
        requireReceivable();
        PurchaseRequestLine line = line(lineId);
        line.receive(quantity);
        return line;
    }

    public void received(Instant at) {
        requireReceivable();
        lastReceivedAt = Objects.requireNonNull(at, "at");
        status = lines.stream().allMatch(line -> line.outstanding().signum() == 0)
                ? PurchaseRequestStatus.RECEIVED : PurchaseRequestStatus.PARTIALLY_RECEIVED;
    }

    /** Withdraws the request before it was ordered. */
    public void cancel(UUID by, String why, Instant at) {
        require(CANCELLABLE, "cancel");
        end(PurchaseRequestStatus.CANCELLED, by, why, at);
    }

    /**
     * Files the request away once everything arrived. While something is outstanding a reason is required: the rest is
     * no longer expected and stops counting as on order.
     */
    public void close(UUID by, String why, Instant at) {
        require(EnumSet.of(PurchaseRequestStatus.ORDERED, PurchaseRequestStatus.PARTIALLY_RECEIVED,
                PurchaseRequestStatus.RECEIVED), "close");
        if (status != PurchaseRequestStatus.RECEIVED && Text.blankToNull(why) == null) {
            throw new BusinessRuleException(InventoryErrorCode.CLOSING_REASON_REQUIRED,
                    "Not everything has arrived. Say why the rest is no longer expected.");
        }
        end(PurchaseRequestStatus.CLOSED, by, why, at);
    }

    private void end(PurchaseRequestStatus end, UUID by, String why, Instant at) {
        status = end;
        endedBy = Objects.requireNonNull(by, "by");
        endedAt = Objects.requireNonNull(at, "at");
        endNote = Text.blankToNull(why);
    }

    private void require(Set<PurchaseRequestStatus> allowed, String action) {
        if (!allowed.contains(status)) {
            throw new InvalidStateTransitionException("purchase request " + numberLabel(), status, action);
        }
    }

    public PurchaseRequestLine line(UUID lineId) {
        return lines.stream().filter(line -> lineId.equals(line.getId())).findFirst()
                .orElseThrow(() -> new BusinessRuleException(InventoryErrorCode.UNKNOWN_PURCHASE_REQUEST_LINE,
                        "This line is not on " + numberLabel() + "."));
    }

    /** Nothing will arrive because of it: rejected, cancelled, or given up before anything came. */
    public boolean isWithdrawn() {
        return status == PurchaseRequestStatus.REJECTED || status == PurchaseRequestStatus.CANCELLED
                || status == PurchaseRequestStatus.CLOSED
                        && lines.stream().allMatch(line -> line.getQuantityReceived().signum() == 0);
    }

    public BigDecimal estimatedTotal() {
        return lines.stream().map(PurchaseRequestLine::estimatedCost)
                .reduce(Quantities.money(BigDecimal.ZERO), BigDecimal::add);
    }

    /** Parts nobody knows the cost of yet, so the estimated total is too low by them. */
    public int unpricedParts() {
        return (int) lines.stream().filter(line -> line.getEstimatedUnitCost().signum() == 0).count();
    }

    public long getNumber() {
        return number;
    }

    public PurchaseRequestStatus getStatus() {
        return status;
    }

    public PurchaseOrigin getOrigin() {
        return origin;
    }

    public UUID getSupplierId() {
        return supplierId;
    }

    public String getReason() {
        return reason;
    }

    public LocalDate getNeededBy() {
        return neededBy;
    }

    public UUID getRequestedBy() {
        return requestedBy;
    }

    public UUID getSubmittedBy() {
        return submittedBy;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public UUID getDecidedBy() {
        return decidedBy;
    }

    public Instant getDecidedAt() {
        return decidedAt;
    }

    public String getDecisionNote() {
        return decisionNote;
    }

    public UUID getOrderedBy() {
        return orderedBy;
    }

    public Instant getOrderedAt() {
        return orderedAt;
    }

    public String getOrderReference() {
        return orderReference;
    }

    public LocalDate getExpectedOn() {
        return expectedOn;
    }

    public Instant getLastReceivedAt() {
        return lastReceivedAt;
    }

    public UUID getEndedBy() {
        return endedBy;
    }

    public Instant getEndedAt() {
        return endedAt;
    }

    public String getEndNote() {
        return endNote;
    }

    public List<PurchaseRequestLine> getLines() {
        return Collections.unmodifiableList(lines);
    }
}
