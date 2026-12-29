package com.workix.inventory.internal.service;

import com.workix.identity.CurrentUser;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.Permission;
import com.workix.identity.UserDirectory;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.inventory.InventoryErrorCode;
import com.workix.inventory.PurchaseRequestStatus;
import com.workix.inventory.internal.domain.PurchaseOrigin;
import com.workix.inventory.internal.domain.PurchaseRequest;
import com.workix.inventory.internal.domain.PurchaseRequest.Item;
import com.workix.inventory.internal.domain.PurchaseRequest.Plan;
import com.workix.inventory.internal.domain.PurchaseRequestLine;
import com.workix.inventory.internal.domain.PurchaseRequestRepository;
import com.workix.inventory.internal.domain.PurchaseRequestRepository.PartQuantity;
import com.workix.inventory.internal.domain.PurchaseRequestRepository.PartRequest;
import com.workix.inventory.internal.domain.PurchaseRequestRepository.StatusCount;
import com.workix.inventory.internal.domain.Quantities;
import com.workix.inventory.internal.domain.SparePart;
import com.workix.inventory.internal.domain.SparePartRepository;
import com.workix.inventory.internal.domain.StockMovement;
import com.workix.inventory.internal.domain.Supplier;
import com.workix.inventory.internal.domain.SupplierRepository;
import com.workix.inventory.internal.domain.Text;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.NotFoundException;
import com.workix.shared.error.StaleVersionException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.OptimisticLockException;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Buying spare parts (US-09.4, FR-08): draft, submit, approve or reject, order, receive into stock and close.
 * <p>
 * Who may (access matrix 5.2): {@code PURCHASE_REQUEST_CREATE} writes requests and submits or cancels their own; with
 * {@code INVENTORY_MANAGE} also those of others. {@code PURCHASE_REQUEST_APPROVE} decides, but never about a request
 * the same person made. {@code INVENTORY_MANAGE} orders, receives and closes.
 * <p>
 * Every step carries the version the user saw and gives the request a new one, so of two people deciding at the same
 * moment, or one clicking "Receive" twice, only the first succeeds.
 */
@Service
public class PurchaseRequestService {

    private static final int MAX_SUGGESTIONS = 200;
    private static final Pattern NUMBER = Pattern.compile("(?:PR-?)?0*(\\d{1,18})", Pattern.CASE_INSENSITIVE);

    private final PurchaseRequestRepository requests;
    private final PurchaseRequestRecords records;
    private final SparePartRepository parts;
    private final SupplierRepository suppliers;
    private final StockReceipts receipts;
    private final UserDirectory users;
    private final CurrentUserProvider currentUser;
    private final EntityManager entityManager;
    private final Clock clock;

    PurchaseRequestService(PurchaseRequestRepository requests, PurchaseRequestRecords records,
            SparePartRepository parts, SupplierRepository suppliers, StockReceipts receipts, UserDirectory users,
            CurrentUserProvider currentUser, EntityManager entityManager, Clock clock) {
        this.requests = requests;
        this.records = records;
        this.parts = parts;
        this.suppliers = suppliers;
        this.receipts = receipts;
        this.users = users;
        this.currentUser = currentUser;
        this.entityManager = entityManager;
        this.clock = clock;
    }

    /** What a user can do with a request now. */
    public enum Action {
        EDIT, SUBMIT, APPROVE, REJECT, ORDER, RECEIVE, CLOSE, CANCEL
    }

    /**
     * Filters for the list; empty or {@code null} means "any".
     *
     * @param query the number ({@code 42}, {@code PR-000042}) or part of the reason, order reference or supplier name
     * @param mine  only what the caller requested
     */
    public record RequestFilter(String query, Set<PurchaseRequestStatus> statuses, UUID supplierId, UUID partId,
            boolean mine) {
    }

    /** @param estimatedUnitCost empty for the part's average cost */
    public record DraftItem(UUID partId, BigDecimal quantity, BigDecimal estimatedUnitCost) {
    }

    public record Draft(UUID supplierId, String reason, LocalDate neededBy, List<DraftItem> items) {
    }

    /** One line of a delivery. */
    public record Arrival(UUID lineId, BigDecimal quantity, BigDecimal unitCost) {
    }

    public record LineView(PurchaseRequestLine line, SparePart part) {
    }

    /**
     * @param supplier empty until one is chosen
     * @param people   everyone the request names, by id
     * @param actions  what the caller may do with it now
     */
    public record RequestView(PurchaseRequest request, Supplier supplier, List<LineView> lines,
            Map<UUID, UserSummary> people, Set<Action> actions) {
    }

    /**
     * @param toDecide waiting for a decision the caller may take
     * @param onOrderCost what the goods that are on their way should cost
     */
    public record Summary(long drafts, long submitted, long toDecide, long approved, long onOrder,
            BigDecimal onOrderCost) {
    }

    /**
     * A part that is low on stock and how much of it to order.
     *
     * @param onOrder  ordered and not here yet
     * @param requests open purchase requests that already ask for it
     */
    public record Suggestion(SparePart part, Supplier supplier, BigDecimal onOrder, BigDecimal quantity,
            List<PartRequest> requests) {
    }

    @Transactional(readOnly = true)
    public Page<RequestView> list(RequestFilter filter, Pageable pageable) {
        CurrentUser user = currentUser.require();
        Page<PurchaseRequest> page = requests.findAll(matching(filter, user), pageable);
        return page.map(views(page.getContent(), user));
    }

    @Transactional(readOnly = true)
    public RequestView get(UUID id) {
        return view(load(id), currentUser.require());
    }

    @Transactional(readOnly = true)
    public Summary summary() {
        CurrentUser user = currentUser.require();
        Map<PurchaseRequestStatus, Long> counts = new EnumMap<>(PurchaseRequestStatus.class);
        for (StatusCount count : requests.countByStatus()) {
            counts.put(count.getStatus(), count.getRequests());
        }
        long toDecide = !user.hasPermission(Permission.PURCHASE_REQUEST_APPROVE) ? 0
                : requests.count((root, q, cb) -> cb.and(
                        cb.equal(root.get("status"), PurchaseRequestStatus.SUBMITTED),
                        cb.notEqual(root.get("requestedBy"), user.userId()),
                        cb.notEqual(root.get("submittedBy"), user.userId())));
        return new Summary(counts.getOrDefault(PurchaseRequestStatus.DRAFT, 0L),
                counts.getOrDefault(PurchaseRequestStatus.SUBMITTED, 0L), toDecide,
                counts.getOrDefault(PurchaseRequestStatus.APPROVED, 0L),
                counts.getOrDefault(PurchaseRequestStatus.ORDERED, 0L)
                        + counts.getOrDefault(PurchaseRequestStatus.PARTIALLY_RECEIVED, 0L),
                Quantities.money(requests.sumOutstandingCost(PurchaseRequestStatus.ON_ORDER)));
    }

    /** The parts that are low on stock, critical spares first, and how much of each to order (FR-08). */
    @Transactional(readOnly = true)
    public List<Suggestion> suggestions() {
        List<SparePart> low = parts.findLowStock(Limit.of(MAX_SUGGESTIONS));
        if (low.isEmpty()) {
            return List.of();
        }
        List<UUID> ids = low.stream().map(SparePart::getId).toList();
        Map<UUID, BigDecimal> onOrder = requests.sumOutstanding(ids, PurchaseRequestStatus.ON_ORDER).stream()
                .collect(Collectors.toMap(PartQuantity::getPartId, PartQuantity::getQuantity));
        Map<UUID, List<PartRequest>> open = requests.findRequestsOf(ids, PurchaseRequestStatus.OPEN).stream()
                .collect(Collectors.groupingBy(PartRequest::getPartId));
        Map<UUID, Supplier> preferred = suppliersOf(low.stream().map(SparePart::getPreferredSupplierId));
        return low.stream().map(part -> {
            BigDecimal ordered = onOrder.getOrDefault(part.getId(), Quantities.ZERO);
            Supplier supplier = part.getPreferredSupplierId() == null ? null
                    : preferred.get(part.getPreferredSupplierId());
            return new Suggestion(part, supplier, ordered, part.suggestedOrder(ordered),
                    open.getOrDefault(part.getId(), List.of()));
        }).toList();
    }

    @Transactional
    public RequestView create(Draft draft) {
        CurrentUser user = currentUser.require();
        PurchaseRequest request = records.create(PurchaseOrigin.MANUAL, plan(draft, null), user.userId());
        return view(request, user);
    }

    @Transactional
    public RequestView update(UUID id, long version, Draft draft) {
        CurrentUser user = currentUser.require();
        PurchaseRequest request = loadForChange(id, version);
        requireOwner(request, user);
        request.change(plan(draft, request));
        return saved(request, user);
    }

    @Transactional
    public RequestView submit(UUID id, long version) {
        return step(id, version, this::requireOwner, null,
                (request, user, now) -> request.submit(user.userId(), now));
    }

    @Transactional
    public RequestView approve(UUID id, long version, String note) {
        return step(id, version, null, note, (request, user, now) -> request.approve(user.userId(), note, now));
    }

    @Transactional
    public RequestView reject(UUID id, long version, String reason) {
        return step(id, version, null, reason, (request, user, now) -> request.reject(user.userId(), reason, now));
    }

    @Transactional
    public RequestView cancel(UUID id, long version, String reason) {
        return step(id, version, this::requireOwner, reason,
                (request, user, now) -> request.cancel(user.userId(), reason, now));
    }

    @Transactional
    public RequestView order(UUID id, long version, UUID supplierId, String reference, LocalDate expectedOn) {
        return step(id, version, null, null, (request, user, now) -> {
            Suppliers.requireActive(suppliers, supplierId);
            request.order(supplierId, reference, expectedOn, user.userId(), now);
        });
    }

    @Transactional
    public RequestView close(UUID id, long version, String reason) {
        return step(id, version, null, reason, (request, user, now) -> request.close(user.userId(), reason, now));
    }

    /**
     * Books a delivery into stock: one receipt per line, all of them or none. The parts are locked in a fixed order,
     * so two deliveries of the same parts wait for each other instead of deadlocking.
     *
     * @param reference the delivery note; without one the movements name the purchase request
     */
    @Transactional
    public RequestView receive(UUID id, long version, List<Arrival> arrivals, String reference, String notes) {
        CurrentUser user = currentUser.require();
        PurchaseRequest request = loadForChange(id, version);
        request.requireReceivable();
        Map<UUID, Arrival> byPart = arrivals.stream().collect(Collectors.toMap(
                arrival -> request.line(arrival.lineId()).getPartId(), Function.identity(), (first, second) -> {
                    throw new BusinessRuleException(InventoryErrorCode.DUPLICATE_PART,
                            "A line can be received only once per delivery. Enter the total quantity.");
                }));
        String source = Objects.requireNonNullElse(Text.blankToNull(reference), request.numberLabel());
        PurchaseRequestStatus previous = request.getStatus();
        for (UUID partId : parts.findIdsInLockOrder(byPart.keySet())) {
            Arrival arrival = byPart.get(partId);
            SparePart part = parts.findLockedById(partId).orElseThrow();
            PurchaseRequestLine line = request.receive(arrival.lineId(), arrival.quantity());
            receipts.book(part, arrival.quantity(), arrival.unitCost(),
                    received -> StockMovement.orderedReceipt(received, line, arrival.quantity(), arrival.unitCost(),
                            source, Text.blankToNull(notes), user.userId()));
        }
        request.received(clock.instant());
        requests.flush();
        if (request.getStatus() != previous) {
            records.announce(request, previous, user.userId(), null);
        }
        return view(request, user);
    }

    @FunctionalInterface
    private interface Step {
        void take(PurchaseRequest request, CurrentUser user, Instant now);
    }

    @FunctionalInterface
    private interface Guard {
        void check(PurchaseRequest request, CurrentUser user);
    }

    private RequestView step(UUID id, long version, Guard guard, String reason, Step step) {
        CurrentUser user = currentUser.require();
        PurchaseRequest request = loadForChange(id, version);
        if (guard != null) {
            guard.check(request, user);
        }
        PurchaseRequestStatus previous = request.getStatus();
        step.take(request, user, clock.instant());
        requests.flush();
        records.announce(request, previous, user.userId(), Text.blankToNull(reason));
        return view(request, user);
    }

    private RequestView saved(PurchaseRequest request, CurrentUser user) {
        requests.flush();
        return view(request, user);
    }

    private PurchaseRequest load(UUID id) {
        return requests.findById(id).orElseThrow(() -> NotFoundException.of("Purchase request", id));
    }

    /**
     * Checks that the caller saw the current state, keeps others away until the transaction ends and gives the request
     * a new version, also when only its lines (rows of another table) change.
     */
    private PurchaseRequest loadForChange(UUID id, long version) {
        PurchaseRequest request = load(id);
        request.checkVersion(version);
        try {
            entityManager.lock(request, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
        } catch (OptimisticLockException e) {
            throw new StaleVersionException("Purchase request", id);
        }
        return request;
    }

    private void requireOwner(PurchaseRequest request, CurrentUser user) {
        if (!mayWrite(request, user)) {
            throw new AccessDeniedException("Only the requester or an inventory manager may change "
                    + request.numberLabel() + ".");
        }
    }

    private static boolean mayWrite(PurchaseRequest request, CurrentUser user) {
        return user.hasPermission(Permission.PURCHASE_REQUEST_CREATE)
                && (request.getRequestedBy().equals(user.userId())
                        || user.hasPermission(Permission.INVENTORY_MANAGE));
    }

    /** Checks the supplier and the parts; what the draft had already may have been deactivated since. */
    private Plan plan(Draft draft, PurchaseRequest current) {
        if (draft.supplierId() != null
                && (current == null || !draft.supplierId().equals(current.getSupplierId()))) {
            Suppliers.requireActive(suppliers, draft.supplierId());
        }
        Set<UUID> known = current == null ? Set.of() : current.getLines().stream()
                .map(PurchaseRequestLine::getPartId).collect(Collectors.toSet());
        Map<UUID, SparePart> found = partsOf(draft.items().stream().map(DraftItem::partId));
        List<Item> items = draft.items().stream().map(item -> {
            SparePart part = found.get(item.partId());
            if (part == null) {
                throw new BusinessRuleException(InventoryErrorCode.UNKNOWN_PART,
                        "Spare part " + item.partId() + " was not found.");
            }
            if (!part.isActive() && !known.contains(part.getId())) {
                throw new BusinessRuleException(InventoryErrorCode.PART_INACTIVE,
                        "Part " + part.getPartNumber() + " is deactivated; it cannot be ordered.");
            }
            return new Item(item.partId(), item.quantity(),
                    Objects.requireNonNullElse(item.estimatedUnitCost(), part.getAverageUnitCost()));
        }).toList();
        return new Plan(draft.supplierId(), draft.reason(), draft.neededBy(), items);
    }

    private RequestView view(PurchaseRequest request, CurrentUser user) {
        return views(List.of(request), user).apply(request);
    }

    private Function<PurchaseRequest, RequestView> views(List<PurchaseRequest> found, CurrentUser user) {
        Map<UUID, Supplier> named = suppliersOf(found.stream().map(PurchaseRequest::getSupplierId));
        Map<UUID, SparePart> ordered = partsOf(found.stream().flatMap(request -> request.getLines().stream())
                .map(PurchaseRequestLine::getPartId));
        Map<UUID, UserSummary> people = users.findUsers(found.stream().flatMap(request -> Stream.of(
                        request.getRequestedBy(), request.getSubmittedBy(), request.getDecidedBy(),
                        request.getOrderedBy(), request.getEndedBy()))
                .filter(Objects::nonNull).collect(Collectors.toSet()));
        return request -> new RequestView(request,
                request.getSupplierId() == null ? null : named.get(request.getSupplierId()),
                request.getLines().stream().map(line -> new LineView(line, ordered.get(line.getPartId()))).toList(),
                people, actions(request, user));
    }

    private static Set<Action> actions(PurchaseRequest request, CurrentUser user) {
        Set<Action> actions = EnumSet.noneOf(Action.class);
        Consumer<Action> ifWriter = action -> {
            if (mayWrite(request, user)) {
                actions.add(action);
            }
        };
        boolean stock = user.hasPermission(Permission.INVENTORY_MANAGE);
        switch (request.getStatus()) {
            case DRAFT -> {
                ifWriter.accept(Action.EDIT);
                ifWriter.accept(Action.SUBMIT);
                ifWriter.accept(Action.CANCEL);
            }
            case SUBMITTED -> {
                if (user.hasPermission(Permission.PURCHASE_REQUEST_APPROVE) && !request.isOwn(user.userId())) {
                    actions.add(Action.APPROVE);
                    actions.add(Action.REJECT);
                }
                ifWriter.accept(Action.CANCEL);
            }
            case APPROVED -> {
                if (stock) {
                    actions.add(Action.ORDER);
                }
                ifWriter.accept(Action.CANCEL);
            }
            case ORDERED, PARTIALLY_RECEIVED -> {
                if (stock) {
                    actions.add(Action.RECEIVE);
                    actions.add(Action.CLOSE);
                }
            }
            case RECEIVED -> {
                if (stock) {
                    actions.add(Action.CLOSE);
                }
            }
            case REJECTED, CLOSED, CANCELLED -> {
                // Nothing left to do.
            }
        }
        return actions;
    }

    private Map<UUID, Supplier> suppliersOf(Stream<UUID> ids) {
        return byId(ids, suppliers::findAllById, Supplier::getId);
    }

    private Map<UUID, SparePart> partsOf(Stream<UUID> ids) {
        return byId(ids, parts::findAllById, SparePart::getId);
    }

    private static <T> Map<UUID, T> byId(Stream<UUID> ids, Function<Collection<UUID>, List<T>> find,
            Function<T, UUID> id) {
        Set<UUID> wanted = ids.filter(Objects::nonNull).collect(Collectors.toCollection(HashSet::new));
        return wanted.isEmpty() ? Map.of()
                : find.apply(wanted).stream().collect(Collectors.toMap(id, Function.identity()));
    }

    private static Specification<PurchaseRequest> matching(RequestFilter filter, CurrentUser user) {
        Specification<PurchaseRequest> spec = Specification.unrestricted();
        String query = Text.blankToNull(filter.query());
        if (query != null) {
            Matcher number = NUMBER.matcher(query);
            Long wanted = number.matches() ? Long.valueOf(number.group(1)) : null;
            String pattern = "%" + Like.escape(query.toLowerCase(Locale.ROOT)) + "%";
            spec = spec.and((root, q, cb) -> {
                var named = q.subquery(UUID.class);
                var supplier = named.from(Supplier.class);
                named.select(supplier.get("id"))
                        .where(cb.like(cb.lower(supplier.get("name")), pattern, Like.ESCAPE));
                var text = cb.or(cb.like(cb.lower(root.get("reason")), pattern, Like.ESCAPE),
                        cb.like(cb.lower(root.get("orderReference")), pattern, Like.ESCAPE),
                        root.get("supplierId").in(named));
                return wanted == null ? text : cb.or(cb.equal(root.get("number"), wanted), text);
            });
        }
        if (filter.statuses() != null && !filter.statuses().isEmpty()) {
            spec = spec.and((root, q, cb) -> root.get("status").in(filter.statuses()));
        }
        if (filter.supplierId() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("supplierId"), filter.supplierId()));
        }
        if (filter.partId() != null) {
            spec = spec.and((root, q, cb) -> {
                var asked = q.subquery(Integer.class);
                var line = asked.from(PurchaseRequestLine.class);
                asked.select(cb.literal(1)).where(cb.equal(line.get("purchaseRequest"), root),
                        cb.equal(line.get("partId"), filter.partId()));
                return cb.exists(asked);
            });
        }
        if (filter.mine()) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("requestedBy"), user.userId()));
        }
        return spec;
    }
}
