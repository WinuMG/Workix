package com.workix.identity.internal.management;

import com.workix.identity.CurrentUserProvider;
import com.workix.identity.IdentityErrorCode;
import com.workix.identity.UserActivated;
import com.workix.identity.UserDeactivated;
import com.workix.identity.UserRolesChanged;
import com.workix.identity.internal.domain.RefreshTokenRepository;
import com.workix.identity.internal.domain.Role;
import com.workix.identity.internal.domain.RoleRepository;
import com.workix.identity.internal.domain.UserAccount;
import com.workix.identity.internal.domain.UserAccountRepository;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.NotFoundException;
import jakarta.persistence.criteria.JoinType;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Creating, editing, listing, deactivating and activating users (US-03.1). Users are never deleted, because
 * history refers to them. Deactivating a user ends every session they have and blocks their login.
 */
@Service
public class UserManagementService {

    private final UserAccountRepository users;
    private final RoleRepository roles;
    private final RefreshTokenRepository refreshTokens;
    private final AccessGuards guards;
    private final PasswordEncoder passwordEncoder;
    private final CurrentUserProvider currentUser;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    UserManagementService(UserAccountRepository users, RoleRepository roles, RefreshTokenRepository refreshTokens,
            AccessGuards guards, PasswordEncoder passwordEncoder, CurrentUserProvider currentUser,
            ApplicationEventPublisher events, Clock clock) {
        this.users = users;
        this.roles = roles;
        this.refreshTokens = refreshTokens;
        this.guards = guards;
        this.passwordEncoder = passwordEncoder;
        this.currentUser = currentUser;
        this.events = events;
        this.clock = clock;
    }

    /** Filters for the user list; {@code null} means "any". */
    public record UserFilter(String query, Boolean active, UUID roleId) {
    }

    @Transactional(readOnly = true)
    public Page<UserAccount> list(UserFilter filter, Pageable pageable) {
        return users.findAll(matching(filter), pageable);
    }

    @Transactional(readOnly = true)
    public UserAccount get(UUID id) {
        return load(id);
    }

    @Transactional
    public UserAccount create(String email, String fullName, String password, Set<UUID> roleIds) {
        UserAccount user = new UserAccount(currentUser.require().organizationId(), email,
                passwordEncoder.encode(password), fullName.trim());
        List<Role> assigned = loadRoles(roleIds);
        user.replaceRoles(assigned);
        UserAccount saved = guards.saveUser(user);
        if (!assigned.isEmpty()) {
            publishRolesChanged(saved, Set.of());
        }
        return saved;
    }

    @Transactional
    public UserAccount update(UUID id, long version, String email, String fullName, Set<UUID> roleIds) {
        UserAccount user = load(id);
        user.checkVersion(version);
        Set<String> previousRoles = user.getRoleCodes();
        user.changeDetails(email, fullName);
        user.replaceRoles(loadRoles(roleIds));
        UserAccount saved = guards.saveUser(user);
        if (!previousRoles.equals(saved.getRoleCodes())) {
            guards.requireAdministratorRemains();
            publishRolesChanged(saved, previousRoles);
        }
        return saved;
    }

    @Transactional
    public UserAccount deactivate(UUID id) {
        UserAccount user = load(id);
        UUID actor = currentUser.require().userId();
        if (user.getId().equals(actor)) {
            throw new BusinessRuleException(IdentityErrorCode.CANNOT_DEACTIVATE_YOURSELF,
                    "You cannot deactivate your own account.");
        }
        if (!user.isEnabled()) {
            return user;
        }
        user.disable();
        users.saveAndFlush(user);
        refreshTokens.revokeAllOfUser(user.getId(), clock.instant());
        guards.requireAdministratorRemains();
        events.publishEvent(new UserDeactivated(UUID.randomUUID(), user.getOrganizationId(), user.getId(), actor));
        return user;
    }

    @Transactional
    public UserAccount activate(UUID id) {
        UserAccount user = load(id);
        if (user.isEnabled()) {
            return user;
        }
        user.enable();
        UserAccount saved = users.saveAndFlush(user);
        events.publishEvent(new UserActivated(UUID.randomUUID(), saved.getOrganizationId(), saved.getId(),
                currentUser.require().userId()));
        return saved;
    }

    private UserAccount load(UUID id) {
        return users.findById(id).orElseThrow(() -> NotFoundException.of("User", id));
    }

    /** The roles must all belong to the organization; another organization's role is simply not found. */
    private List<Role> loadRoles(Set<UUID> roleIds) {
        if (roleIds.isEmpty()) {
            return List.of();
        }
        List<Role> found = roles.findAllById(roleIds);
        if (found.size() != roleIds.size()) {
            throw new BusinessRuleException(IdentityErrorCode.ROLE_NOT_FOUND, "One or more roles were not found.");
        }
        return found;
    }

    private void publishRolesChanged(UserAccount user, Set<String> previousRoles) {
        events.publishEvent(new UserRolesChanged(UUID.randomUUID(), user.getOrganizationId(), user.getId(),
                currentUser.require().userId(), previousRoles, user.getRoleCodes()));
    }

    private static Specification<UserAccount> matching(UserFilter filter) {
        Specification<UserAccount> spec = Specification.unrestricted();
        if (filter.query() != null && !filter.query().isBlank()) {
            String pattern = "%" + escapeLike(filter.query().trim().toLowerCase(Locale.ROOT)) + "%";
            spec = spec.and((root, query, cb) -> cb.or(
                    cb.like(cb.lower(root.get("fullName")), pattern, '\\'),
                    cb.like(root.get("email"), pattern, '\\')));
        }
        if (filter.active() != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("enabled"), filter.active()));
        }
        if (filter.roleId() != null) {
            spec = spec.and((root, query, cb) ->
                    cb.equal(root.join("roles", JoinType.INNER).get("id"), filter.roleId()));
        }
        return spec;
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
