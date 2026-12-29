package com.workix.inventory.internal.web;

import com.workix.identity.UserDirectory.UserSummary;
import com.workix.inventory.PurchaseRequestStatus;
import com.workix.inventory.internal.domain.PurchaseOrigin;
import com.workix.inventory.internal.domain.PurchaseRequest;
import com.workix.inventory.internal.domain.PurchaseRequestLine;
import com.workix.inventory.internal.domain.PurchaseRequestRepository.PartRequest;
import com.workix.inventory.internal.domain.Quantities;
import com.workix.inventory.internal.domain.SparePart;
import com.workix.inventory.internal.domain.Supplier;
import com.workix.inventory.internal.domain.SupplierDetails;
import com.workix.inventory.internal.service.PurchaseRequestService.Action;
import com.workix.inventory.internal.service.PurchaseRequestService.Arrival;
import com.workix.inventory.internal.service.PurchaseRequestService.Draft;
import com.workix.inventory.internal.service.PurchaseRequestService.DraftItem;
import com.workix.inventory.internal.service.PurchaseRequestService.LineView;
import com.workix.inventory.internal.service.PurchaseRequestService.RequestView;
import com.workix.inventory.internal.service.PurchaseRequestService.Suggestion;
import com.workix.inventory.internal.service.PurchaseRequestService.Summary;
import com.workix.inventory.internal.web.InventoryDtos.PersonReference;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Request and response bodies of the supplier (US-09.3) and purchase request (US-09.4) APIs. */
final class PurchasingDtos {

    private static final int MAX_LINES = 100;

    private PurchasingDtos() {
    }

    /** @param name unique in the organization, whatever its case */
    record CreateSupplierRequest(
            @NotBlank @Size(max = 200) String name,
            @Size(max = 200) String contactName,
            @Email @Size(max = 254) String email,
            @Size(max = 50) String phone,
            @Size(max = 500) String address,
            @Size(max = 1000) String notes) {

        SupplierDetails toDetails() {
            return new SupplierDetails(name, contactName, email, phone, address, notes);
        }
    }

    /** A supplier's details as they should be; what is left out becomes empty. */
    record UpdateSupplierRequest(
            @NotBlank @Size(max = 200) String name,
            @Size(max = 200) String contactName,
            @Email @Size(max = 254) String email,
            @Size(max = 50) String phone,
            @Size(max = 500) String address,
            @Size(max = 1000) String notes,
            @NotNull Long version) {

        SupplierDetails toDetails() {
            return new SupplierDetails(name, contactName, email, phone, address, notes);
        }
    }

    record SupplierResponse(UUID id, String name, String contactName, String email, String phone, String address,
            String notes, boolean active, Instant createdAt, Instant updatedAt, long version) {

        static SupplierResponse of(Supplier supplier) {
            return new SupplierResponse(supplier.getId(), supplier.getName(), supplier.getContactName(),
                    supplier.getEmail(), supplier.getPhone(), supplier.getAddress(), supplier.getNotes(),
                    supplier.isActive(), supplier.getCreatedAt(), supplier.getUpdatedAt(), supplier.getVersion());
        }
    }

    record SupplierReference(UUID id, String name, boolean active) {

        static SupplierReference of(Supplier supplier) {
            return supplier == null ? null
                    : new SupplierReference(supplier.getId(), supplier.getName(), supplier.isActive());
        }
    }

    /** @param estimatedUnitCost empty for the part's average cost */
    record LineRequest(
            @NotNull UUID partId,
            @NotNull @Positive @Digits(integer = 9, fraction = 3) BigDecimal quantity,
            @DecimalMin("0.0000") @Digits(integer = 10, fraction = 4) BigDecimal estimatedUnitCost) {
    }

    /**
     * A new purchase request, saved as a draft.
     *
     * @param supplierId may stay empty until the order is placed
     * @param reason     why the parts are needed, for the person who approves it
     * @param lines      each part once
     */
    record CreatePurchaseRequest(
            UUID supplierId,
            @Size(max = 1000) String reason,
            LocalDate neededBy,
            @NotEmpty @Size(max = MAX_LINES) List<@NotNull @Valid LineRequest> lines) {

        Draft toDraft() {
            return draft(supplierId, reason, neededBy, lines);
        }
    }

    /** The draft as it should be: lines that are left out are removed. */
    record UpdatePurchaseRequest(
            UUID supplierId,
            @Size(max = 1000) String reason,
            LocalDate neededBy,
            @NotEmpty @Size(max = MAX_LINES) List<@NotNull @Valid LineRequest> lines,
            @NotNull Long version) {

        Draft toDraft() {
            return draft(supplierId, reason, neededBy, lines);
        }
    }

    private static Draft draft(UUID supplierId, String reason, LocalDate neededBy, List<LineRequest> lines) {
        return new Draft(supplierId, reason, neededBy, lines.stream()
                .map(line -> new DraftItem(line.partId(), line.quantity(), line.estimatedUnitCost())).toList());
    }

    /** @param version of the request the user saw */
    record SubmitRequest(@NotNull Long version) {
    }

    record ApproveRequest(@NotNull Long version, @Size(max = 500) String note) {
    }

    record RejectRequest(@NotNull Long version, @NotBlank @Size(max = 500) String reason) {
    }

    /** Used to cancel and to close; closing needs a reason while something is outstanding. */
    record EndRequest(@NotNull Long version, @Size(max = 500) String reason) {
    }

    /**
     * @param reference  the supplier's order or quotation number
     * @param expectedOn when the goods should arrive
     */
    record OrderRequest(@NotNull Long version, @NotNull UUID supplierId, @Size(max = 100) String reference,
            LocalDate expectedOn) {
    }

    /**
     * Goods that arrived for a purchase request.
     *
     * @param reference the delivery note number
     * @param lines     what arrived; lines that are left out did not
     */
    record ReceiveRequest(
            @NotNull Long version,
            @Size(max = 100) String reference,
            @Size(max = 500) String notes,
            @NotEmpty @Size(max = MAX_LINES) List<@NotNull @Valid ArrivalRequest> lines) {

        List<Arrival> toArrivals() {
            return lines.stream().map(line -> new Arrival(line.lineId(), line.quantity(), line.unitCost())).toList();
        }
    }

    /** @param unitCost what was really paid; it changes the part's average cost */
    record ArrivalRequest(
            @NotNull UUID lineId,
            @NotNull @Positive @Digits(integer = 9, fraction = 3) BigDecimal quantity,
            @NotNull @DecimalMin("0.0000") @Digits(integer = 10, fraction = 4) BigDecimal unitCost) {
    }

    /** A purchase request something refers to. */
    record PurchaseRequestReference(UUID id, String numberLabel, PurchaseRequestStatus status) {

        static PurchaseRequestReference of(PurchaseRequest request) {
            return request == null ? null
                    : new PurchaseRequestReference(request.getId(), request.numberLabel(), request.getStatus());
        }

        static PurchaseRequestReference of(PartRequest request) {
            return new PurchaseRequestReference(request.getRequestId(),
                    PurchaseRequest.formatNumber(request.getNumber()), request.getStatus());
        }
    }

    /**
     * A purchase request in the list.
     *
     * @param partCount      how many different parts
     * @param firstPartName  the first of them
     * @param estimatedTotal quantities at their estimated unit cost
     * @param unpricedParts  how many parts have no estimated cost, so are missing from the total
     */
    record PurchaseRequestListItem(UUID id, long number, String numberLabel, PurchaseRequestStatus status,
            PurchaseOrigin origin, SupplierReference supplier, int partCount, String firstPartName,
            BigDecimal estimatedTotal, int unpricedParts, LocalDate neededBy, LocalDate expectedOn,
            PersonReference requestedBy, Instant createdAt, Instant submittedAt) {

        static PurchaseRequestListItem of(RequestView view) {
            PurchaseRequest request = view.request();
            SparePart first = view.lines().getFirst().part();
            return new PurchaseRequestListItem(request.getId(), request.getNumber(), request.numberLabel(),
                    request.getStatus(), request.getOrigin(), SupplierReference.of(view.supplier()),
                    view.lines().size(), first == null ? null : first.getName(), request.estimatedTotal(),
                    request.unpricedParts(), request.getNeededBy(), request.getExpectedOn(), person(request.getRequestedBy(), view.people()),
                    request.getCreatedAt(), request.getSubmittedAt());
        }
    }

    /** @param quantityOutstanding ordered and not here yet, or still to be ordered */
    record PurchaseRequestLineResponse(UUID id, PartOnRequest part, BigDecimal quantity,
            BigDecimal quantityReceived, BigDecimal quantityOutstanding, BigDecimal estimatedUnitCost,
            BigDecimal estimatedCost) {

        static PurchaseRequestLineResponse of(LineView view) {
            PurchaseRequestLine line = view.line();
            return new PurchaseRequestLineResponse(line.getId(), PartOnRequest.of(view.part()), line.getQuantity(),
                    line.getQuantityReceived(), line.outstanding(), line.getEstimatedUnitCost(),
                    line.estimatedCost());
        }
    }

    /** The part with its stock now, so whoever approves sees why it is needed. */
    record PartOnRequest(UUID id, String partNumber, String name, String unit, boolean active, boolean critical,
            BigDecimal quantityOnHand, BigDecimal quantityAvailable, BigDecimal minimumStock,
            BigDecimal maximumStock, BigDecimal averageUnitCost, boolean lowStock) {

        static PartOnRequest of(SparePart part) {
            return part == null ? null : new PartOnRequest(part.getId(), part.getPartNumber(), part.getName(),
                    part.getUnit(), part.isActive(), part.isCritical(), part.getQuantityOnHand(), part.available(),
                    part.getMinimumStock(), part.getMaximumStock(), part.getAverageUnitCost(), part.isLowStock());
        }
    }

    /**
     * One purchase request with every step it took.
     *
     * @param unpricedParts  how many parts have no estimated cost, so are missing from the total
     * @param decisionNote   given with the approval, or why it was rejected
     * @param orderReference the supplier's order number
     * @param endedAt        when it was cancelled or closed, with {@code endNote} saying why
     * @param allowedActions what the caller may do with it now
     */
    record PurchaseRequestResponse(UUID id, long number, String numberLabel, PurchaseRequestStatus status,
            PurchaseOrigin origin, SupplierReference supplier, String reason, LocalDate neededBy,
            List<PurchaseRequestLineResponse> lines, BigDecimal estimatedTotal, int unpricedParts,
            PersonReference requestedBy,
            PersonReference submittedBy, Instant submittedAt, PersonReference decidedBy, Instant decidedAt,
            String decisionNote, PersonReference orderedBy, Instant orderedAt, String orderReference,
            LocalDate expectedOn, Instant lastReceivedAt, PersonReference endedBy, Instant endedAt, String endNote,
            Set<Action> allowedActions, Instant createdAt, Instant updatedAt, long version) {

        static PurchaseRequestResponse of(RequestView view) {
            PurchaseRequest request = view.request();
            Map<UUID, UserSummary> people = view.people();
            return new PurchaseRequestResponse(request.getId(), request.getNumber(), request.numberLabel(),
                    request.getStatus(), request.getOrigin(), SupplierReference.of(view.supplier()),
                    request.getReason(), request.getNeededBy(),
                    view.lines().stream().map(PurchaseRequestLineResponse::of).toList(), request.estimatedTotal(),
                    request.unpricedParts(), person(request.getRequestedBy(), people), person(request.getSubmittedBy(), people),
                    request.getSubmittedAt(), person(request.getDecidedBy(), people), request.getDecidedAt(),
                    request.getDecisionNote(), person(request.getOrderedBy(), people), request.getOrderedAt(),
                    request.getOrderReference(), request.getExpectedOn(), request.getLastReceivedAt(),
                    person(request.getEndedBy(), people), request.getEndedAt(), request.getEndNote(),
                    view.actions(), request.getCreatedAt(), request.getUpdatedAt(), request.getVersion());
        }
    }

    private static PersonReference person(UUID id, Map<UUID, UserSummary> people) {
        return id == null ? null : PersonReference.of(id, people.get(id));
    }

    /**
     * @param toDecide    submitted requests the caller may decide about
     * @param onOrder     ordered and not completely received
     * @param onOrderCost what the outstanding goods should cost
     */
    record PurchaseSummaryResponse(long drafts, long submitted, long toDecide, long approved, long onOrder,
            BigDecimal onOrderCost) {

        static PurchaseSummaryResponse of(Summary summary) {
            return new PurchaseSummaryResponse(summary.drafts(), summary.submitted(), summary.toDecide(),
                    summary.approved(), summary.onOrder(), summary.onOrderCost());
        }
    }

    /**
     * A part to order now.
     *
     * @param quantityOnOrder   ordered and not here yet
     * @param suggestedQuantity zero when enough is on its way
     * @param openRequests      purchase requests that already ask for it
     */
    record SuggestionResponse(PartOnRequest part, SupplierReference preferredSupplier, BigDecimal quantityOnOrder,
            BigDecimal suggestedQuantity, BigDecimal estimatedCost, List<PurchaseRequestReference> openRequests) {

        static SuggestionResponse of(Suggestion suggestion) {
            return new SuggestionResponse(PartOnRequest.of(suggestion.part()),
                    SupplierReference.of(suggestion.supplier()), suggestion.onOrder(), suggestion.quantity(),
                    Quantities.money(suggestion.quantity().multiply(suggestion.part().getAverageUnitCost())),
                    suggestion.requests().stream().map(PurchaseRequestReference::of).toList());
        }
    }
}
