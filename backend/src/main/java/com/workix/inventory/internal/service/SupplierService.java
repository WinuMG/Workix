package com.workix.inventory.internal.service;

import com.workix.identity.CurrentUserProvider;
import com.workix.inventory.InventoryErrorCode;
import com.workix.inventory.SupplierChanged;
import com.workix.inventory.SupplierChanged.Change;
import com.workix.inventory.internal.domain.Supplier;
import com.workix.inventory.internal.domain.SupplierDetails;
import com.workix.inventory.internal.domain.SupplierRepository;
import com.workix.inventory.internal.domain.Text;
import com.workix.shared.error.ConflictException;
import com.workix.shared.error.NotFoundException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.UUID;

/** The suppliers parts are bought from (US-09.3). Names are unique in the organization. */
@Service
public class SupplierService {

    static final String NAME_CONSTRAINT = "uk_supplier_organization_name";

    private final SupplierRepository suppliers;
    private final CurrentUserProvider currentUser;
    private final ApplicationEventPublisher events;

    SupplierService(SupplierRepository suppliers, CurrentUserProvider currentUser, ApplicationEventPublisher events) {
        this.suppliers = suppliers;
        this.currentUser = currentUser;
        this.events = events;
    }

    /**
     * Filters for the list; {@code null} means "any".
     *
     * @param query part of the name, contact, email or phone number
     */
    public record SupplierFilter(String query, Boolean active) {
    }

    @Transactional(readOnly = true)
    public Page<Supplier> list(SupplierFilter filter, Pageable pageable) {
        return suppliers.findAll(matching(filter), pageable);
    }

    @Transactional(readOnly = true)
    public Supplier get(UUID id) {
        return load(id);
    }

    @Transactional
    public Supplier create(SupplierDetails details) {
        requireNameFree(details.name(), null);
        Supplier supplier = save(new Supplier(details));
        publish(supplier, Change.CREATED, null);
        return supplier;
    }

    /** @throws com.workix.shared.error.StaleVersionException when {@code version} is not the current one */
    @Transactional
    public Supplier update(UUID id, long version, SupplierDetails details) {
        Supplier supplier = load(id);
        supplier.checkVersion(version);
        requireNameFree(details.name(), id);
        SupplierDetails previous = supplier.details();
        if (!previous.equals(details)) {
            supplier.change(details);
            save(supplier);
            publish(supplier, Change.UPDATED, previous.name());
        }
        return supplier;
    }

    /** Nothing new is bought there any more. It stays on its parts and on past purchase requests. */
    @Transactional
    public Supplier deactivate(UUID id) {
        Supplier supplier = load(id);
        if (supplier.isActive()) {
            supplier.deactivate();
            suppliers.saveAndFlush(supplier);
            publish(supplier, Change.DEACTIVATED, supplier.getName());
        }
        return supplier;
    }

    @Transactional
    public Supplier activate(UUID id) {
        Supplier supplier = load(id);
        if (!supplier.isActive()) {
            supplier.activate();
            suppliers.saveAndFlush(supplier);
            publish(supplier, Change.ACTIVATED, supplier.getName());
        }
        return supplier;
    }

    private Supplier load(UUID id) {
        return suppliers.findById(id).orElseThrow(() -> NotFoundException.of("Supplier", id));
    }

    private Supplier save(Supplier supplier) {
        try {
            return suppliers.saveAndFlush(supplier);
        } catch (DataIntegrityViolationException e) {
            if (Constraints.violates(e, NAME_CONSTRAINT)) {
                throw nameTaken(supplier.getName());
            }
            throw e;
        }
    }

    private void requireNameFree(String name, UUID exceptId) {
        boolean taken = exceptId == null ? suppliers.existsByNameIgnoreCase(name)
                : suppliers.existsByNameIgnoreCaseAndIdNot(name, exceptId);
        if (taken) {
            throw nameTaken(name);
        }
    }

    private static ConflictException nameTaken(String name) {
        return new ConflictException(InventoryErrorCode.SUPPLIER_NAME_TAKEN,
                "A supplier named '" + name + "' already exists.");
    }

    private void publish(Supplier supplier, Change change, String previousName) {
        events.publishEvent(new SupplierChanged(UUID.randomUUID(), supplier.getOrganizationId(), supplier.getId(),
                change, previousName, supplier.getName(), currentUser.require().userId()));
    }

    private static Specification<Supplier> matching(SupplierFilter filter) {
        Specification<Supplier> spec = Specification.unrestricted();
        String query = Text.blankToNull(filter.query());
        if (query != null) {
            String pattern = "%" + Like.escape(query.toLowerCase(Locale.ROOT)) + "%";
            spec = spec.and((root, q, cb) -> cb.or(
                    cb.like(cb.lower(root.get("name")), pattern, Like.ESCAPE),
                    cb.like(cb.lower(root.get("contactName")), pattern, Like.ESCAPE),
                    cb.like(cb.lower(root.get("email")), pattern, Like.ESCAPE),
                    cb.like(cb.lower(root.get("phone")), pattern, Like.ESCAPE)));
        }
        if (filter.active() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("active"), filter.active()));
        }
        return spec;
    }
}
