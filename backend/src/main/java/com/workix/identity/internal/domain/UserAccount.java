package com.workix.identity.internal.domain;

import com.workix.identity.Permission;
import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.Table;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * A person who can log in. Belongs to exactly one organization ({@code organization_id}), so it is only visible
 * inside that organization's scope. Login looks the email up in system scope first to learn the organization.
 * <p>
 * Also tracks failed logins: after {@code maxFailedAttempts} wrong passwords in a row the account is locked
 * for {@code lockDuration}; a successful login resets the counter.
 */
@Entity
@Table(name = "app_user")
public class UserAccount extends OrganizationOwnedEntity {

    @Column(name = "email", nullable = false, length = 254)
    private String email;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @Column(name = "full_name", nullable = false, length = 200)
    private String fullName;

    @Column(name = "enabled", nullable = false)
    private boolean enabled = true;

    @Column(name = "failed_login_attempts", nullable = false)
    private int failedLoginAttempts;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    @ManyToMany(fetch = FetchType.EAGER)
    @JoinTable(name = "user_role",
            joinColumns = @JoinColumn(name = "user_id"),
            inverseJoinColumns = @JoinColumn(name = "role_id"))
    private Set<Role> roles = new HashSet<>();

    protected UserAccount() {
    }

    public UserAccount(UUID organizationId, String email, String passwordHash, String fullName) {
        super(organizationId);
        this.email = normalizeEmail(email);
        this.passwordHash = Objects.requireNonNull(passwordHash, "passwordHash");
        this.fullName = Objects.requireNonNull(fullName, "fullName");
    }

    /** Emails are compared case-insensitively, so they are stored in lower case. */
    public static String normalizeEmail(String email) {
        return Objects.requireNonNull(email, "email").trim().toLowerCase(Locale.ROOT);
    }

    public boolean isLocked(Instant now) {
        return lockedUntil != null && now.isBefore(lockedUntil);
    }

    /**
     * Counts a wrong password. Locks the account when the limit is reached.
     *
     * @return {@code true} if this attempt locked the account
     */
    public boolean recordFailedLogin(Instant now, int maxFailedAttempts, Duration lockDuration) {
        if (lockedUntil != null && !now.isBefore(lockedUntil)) {
            // The previous lock has run out: start counting again.
            lockedUntil = null;
            failedLoginAttempts = 0;
        }
        failedLoginAttempts++;
        if (failedLoginAttempts >= maxFailedAttempts) {
            lockedUntil = now.plus(lockDuration);
            failedLoginAttempts = 0;
            return true;
        }
        return false;
    }

    public void recordSuccessfulLogin(Instant now) {
        failedLoginAttempts = 0;
        lockedUntil = null;
        lastLoginAt = now;
    }

    public void assignRole(Role role) {
        roles.add(Objects.requireNonNull(role, "role"));
    }

    public void replaceRoles(Collection<Role> newRoles) {
        roles.clear();
        newRoles.forEach(this::assignRole);
    }

    public void changeDetails(String email, String fullName) {
        this.email = normalizeEmail(email);
        this.fullName = Objects.requireNonNull(fullName, "fullName").trim();
    }

    /** Deactivated users cannot log in or refresh; they are never deleted because history refers to them. */
    public void disable() {
        enabled = false;
    }

    public void enable() {
        enabled = true;
    }

    /** All permissions granted through the user's roles. */
    public Set<Permission> getPermissions() {
        Set<Permission> permissions = EnumSet.noneOf(Permission.class);
        roles.forEach(role -> permissions.addAll(role.getPermissions()));
        return Collections.unmodifiableSet(permissions);
    }

    public Set<String> getRoleCodes() {
        return roles.stream().map(Role::getCode).collect(Collectors.toUnmodifiableSet());
    }

    public Set<Role> getRoles() {
        return Collections.unmodifiableSet(roles);
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public String getFullName() {
        return fullName;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public int getFailedLoginAttempts() {
        return failedLoginAttempts;
    }

    public Instant getLockedUntil() {
        return lockedUntil;
    }

    public Instant getLastLoginAt() {
        return lastLoginAt;
    }
}
