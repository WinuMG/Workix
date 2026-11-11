package com.workix.shared.tenant;

import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * The organization (tenant) the current thread works for. Hibernate reads it when a transaction opens a session
 * and then adds {@code organization_id = ?} to every query and load of an {@link OrganizationOwnedEntity} or
 * {@link OrganizationOwnedRecord}, and fills {@code organization_id} on insert (specification 8.4).
 * <p>
 * Who sets it:
 * <ul>
 *   <li>HTTP requests: the identity module, from the {@code org} claim of the verified access token, for the
 *       whole request. Never from a header, query parameter, path or body.</li>
 *   <li>Event listeners: from {@link OrganizationScopedEvent#organizationId()} of the event being handled.</li>
 *   <li>Scheduled jobs: the job's dispatcher, once per organization it processes.</li>
 * </ul>
 * There is deliberately no {@code set} or {@code clear}: a scope only exists for the duration of
 * {@link #runAs}/{@link #callAs}, and the previous value is restored even when the action throws, so a pooled
 * thread can never carry one organization's scope into the next task.
 * <p>
 * Rules (each violation is an {@link IllegalStateException}):
 * <ul>
 *   <li>A scope cannot be switched to a different organization while one is active. Re-entering the same
 *       organization is allowed.</li>
 *   <li>A scope cannot be started while a transaction is active: Hibernate fixes the organization when the
 *       session opens, so a switch inside a transaction would silently have no effect.</li>
 * </ul>
 * <b>System scope</b> ({@link #callAsSystem}) disables the organization filter, so it can see every organization's
 * records. It exists only to look up which organization a login email or refresh token belongs to, and it may not
 * write organization-owned records. Only allow-listed classes may use it (checked by {@code TenantArchitectureTest}).
 */
public final class TenantContext {

    /**
     * Ids that are never organizations. Hibernate receives {@code NO_ORGANIZATION} when no scope is active (it
     * matches no row, so nothing leaks) and {@code SYSTEM} in system scope.
     */
    static final UUID NO_ORGANIZATION = new UUID(0L, 0L);
    static final UUID SYSTEM = new UUID(-1L, -1L);

    private static final ThreadLocal<Scope> CURRENT = new ThreadLocal<>();

    private TenantContext() {
    }

    /** An action that may throw a checked exception (for example a servlet filter chain). */
    @FunctionalInterface
    public interface Action<T, E extends Throwable> {
        T run() throws E;
    }

    /** {@link Action} without a result. */
    @FunctionalInterface
    public interface VoidAction<E extends Throwable> {
        void run() throws E;
    }

    /** Runs {@code action} for the given organization. */
    public static <E extends Throwable> void runAs(UUID organizationId, VoidAction<E> action) throws E {
        callAs(organizationId, () -> {
            action.run();
            return null;
        });
    }

    /** Runs {@code action} for the given organization and returns its result. */
    public static <T, E extends Throwable> T callAs(UUID organizationId, Action<T, E> action) throws E {
        return call(new Scope.Organization(requireValidOrganizationId(organizationId)), action);
    }

    /**
     * Runs {@code action} without the organization filter. Read-only: writing an organization-owned record in
     * system scope is rejected. Only for allow-listed callers.
     */
    public static <T, E extends Throwable> T callAsSystem(Action<T, E> action) throws E {
        return call(Scope.Unfiltered.INSTANCE, action);
    }

    /** {@link #callAsSystem} without a result. */
    public static <E extends Throwable> void runAsSystem(VoidAction<E> action) throws E {
        callAsSystem(() -> {
            action.run();
            return null;
        });
    }

    /** The organization of the current scope; empty when there is none or in system scope. */
    public static Optional<UUID> currentOrganization() {
        return CURRENT.get() instanceof Scope.Organization(UUID id) ? Optional.of(id) : Optional.empty();
    }

    /** Whether the current thread runs in system scope. */
    public static boolean isSystem() {
        return CURRENT.get() instanceof Scope.Unfiltered;
    }

    /** Whether the current thread runs in any scope (an organization or system). */
    public static boolean isActive() {
        return CURRENT.get() != null;
    }

    /** Whether {@code id} can be an organization id (not null and not one of the reserved values). */
    public static boolean isValidOrganizationId(UUID id) {
        return id != null && !NO_ORGANIZATION.equals(id) && !SYSTEM.equals(id);
    }

    /** The value Hibernate uses as the tenant id of the current thread. */
    static UUID tenantIdentifier() {
        return switch (CURRENT.get()) {
            case null -> NO_ORGANIZATION;
            case Scope.Unfiltered ignored -> SYSTEM;
            case Scope.Organization(UUID id) -> id;
        };
    }

    /**
     * Checks that the current thread may write a record of {@code recordOrganizationId}. Called by the base
     * classes before insert, update and delete.
     *
     * @param recordOrganizationId the record's organization, or {@code null} for a new record that Hibernate will
     *                             fill from the current scope
     */
    static void checkWriteAllowed(UUID recordOrganizationId, Object record) {
        Scope scope = CURRENT.get();
        if (!(scope instanceof Scope.Organization(UUID current))) {
            throw new IllegalStateException((scope == null ? "No organization in context" : "System scope is read-only")
                    + ": cannot write " + record.getClass().getSimpleName() + ". Run the change inside "
                    + "TenantContext.runAs(organizationId, ...).");
        }
        if (recordOrganizationId != null && !recordOrganizationId.equals(current)) {
            throw new IllegalStateException(
                    "Cannot write " + record.getClass().getSimpleName() + " of another organization.");
        }
    }

    private static <T, E extends Throwable> T call(Scope scope, Action<T, E> action) throws E {
        Objects.requireNonNull(action, "action");
        Scope previous = CURRENT.get();
        if (previous != null && !previous.equals(scope)) {
            throw new IllegalStateException("Cannot switch from " + previous + " to " + scope
                    + ": organization scopes cannot be nested.");
        }
        if (previous == null && TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Cannot start " + scope + " inside a transaction: Hibernate fixes the "
                    + "organization when the transaction starts. Start the scope before the transaction.");
        }
        CURRENT.set(scope);
        try {
            return action.run();
        } finally {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }

    private static UUID requireValidOrganizationId(UUID organizationId) {
        if (!isValidOrganizationId(organizationId)) {
            throw new IllegalStateException("Invalid organization id: " + organizationId);
        }
        return organizationId;
    }

    private sealed interface Scope {

        record Organization(UUID id) implements Scope {
            @Override
            public String toString() {
                return "organization " + id;
            }
        }

        enum Unfiltered implements Scope {
            INSTANCE;

            @Override
            public String toString() {
                return "system scope";
            }
        }
    }
}
