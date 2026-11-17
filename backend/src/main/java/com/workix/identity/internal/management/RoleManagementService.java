package com.workix.identity.internal.management;

import com.workix.identity.CurrentUserProvider;
import com.workix.identity.IdentityErrorCode;
import com.workix.identity.Permission;
import com.workix.identity.RoleChanged;
import com.workix.identity.RoleChanged.Change;
import com.workix.identity.internal.domain.Role;
import com.workix.identity.internal.domain.RoleRepository;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.ConflictException;
import com.workix.shared.error.NotFoundException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.Collection;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Creating, editing and deleting an organization's roles and choosing their permissions (US-03.4). Users get the
 * new permissions at their next token refresh, because the access token carries them.
 * <ul>
 *   <li>The six standard roles can be edited but not deleted.</li>
 *   <li>A role that is still assigned to users cannot be deleted.</li>
 *   <li>No change may leave the organization without an active user who can manage users and roles.</li>
 * </ul>
 */
@Service
public class RoleManagementService {

    private static final int MAX_CODE_LENGTH = 64;

    private final RoleRepository roles;
    private final AccessGuards guards;
    private final CurrentUserProvider currentUser;
    private final ApplicationEventPublisher events;

    RoleManagementService(RoleRepository roles, AccessGuards guards, CurrentUserProvider currentUser,
            ApplicationEventPublisher events) {
        this.roles = roles;
        this.guards = guards;
        this.currentUser = currentUser;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public Page<Role> list(Pageable pageable) {
        return roles.findAll(pageable);
    }

    @Transactional(readOnly = true)
    public Role get(UUID id) {
        return load(id);
    }

    /** How many users hold each of the roles. */
    @Transactional(readOnly = true)
    public Map<UUID, Long> userCounts(Collection<UUID> roleIds) {
        Map<UUID, Long> counts = new HashMap<>();
        if (!roleIds.isEmpty()) {
            roles.countUsersByRole(roleIds).forEach(row -> counts.put((UUID) row[0], (Long) row[1]));
        }
        return counts;
    }

    @Transactional
    public Role create(String name, String description, Set<Permission> permissions) {
        String trimmedName = name.trim();
        requireNameFree(trimmedName, null);
        Role role = roles.saveAndFlush(new Role(uniqueCode(trimmedName), trimmedName, description.trim(), false,
                permissions));
        publish(role, Change.CREATED, Set.of(), role.getPermissions());
        return role;
    }

    @Transactional
    public Role update(UUID id, long version, String name, String description, Set<Permission> permissions) {
        Role role = load(id);
        role.checkVersion(version);
        String trimmedName = name.trim();
        requireNameFree(trimmedName, role.getId());
        Set<Permission> previous = role.getPermissions();
        role.describe(trimmedName, description.trim());
        role.replacePermissions(permissions);
        Role saved = roles.saveAndFlush(role);
        if (!previous.equals(saved.getPermissions())) {
            guards.requireAdministratorRemains();
        }
        publish(saved, Change.UPDATED, previous, saved.getPermissions());
        return saved;
    }

    @Transactional
    public void delete(UUID id) {
        Role role = load(id);
        if (role.isStandard()) {
            throw new BusinessRuleException(IdentityErrorCode.STANDARD_ROLE_NOT_DELETABLE,
                    "Standard roles cannot be deleted. Change their permissions instead.");
        }
        long holders = roles.countUsers(role.getId());
        if (holders > 0) {
            throw new BusinessRuleException(IdentityErrorCode.ROLE_IN_USE, "This role is assigned to " + holders
                    + (holders == 1 ? " user" : " users") + ". Remove it from them before deleting it.");
        }
        roles.delete(role);
        publish(role, Change.DELETED, role.getPermissions(), Set.of());
    }

    private Role load(UUID id) {
        return roles.findById(id).orElseThrow(() -> NotFoundException.of("Role", id));
    }

    private void requireNameFree(String name, UUID exceptId) {
        boolean taken = exceptId == null
                ? roles.existsByNameIgnoreCase(name)
                : roles.existsByNameIgnoreCaseAndIdNot(name, exceptId);
        if (taken) {
            throw new ConflictException(IdentityErrorCode.ROLE_NAME_TAKEN, "A role named '" + name + "' already exists.");
        }
    }

    /** {@code "Shift Lead (Night)"} becomes {@code SHIFT_LEAD_NIGHT}, then {@code SHIFT_LEAD_NIGHT_2} if taken. */
    private String uniqueCode(String name) {
        String base = Normalizer.normalize(name, Normalizer.Form.NFKD)
                .replaceAll("\\p{M}", "")
                .toUpperCase(Locale.ROOT)
                .replaceAll("[^A-Z0-9]+", "_")
                .replaceAll("^_+|_+$", "");
        if (base.isEmpty() || !Character.isLetter(base.charAt(0))) {
            base = "ROLE_" + base;
        }
        base = trimTrailingUnderscores(truncate(base, MAX_CODE_LENGTH - 4));
        String code = base;
        for (int suffix = 2; roles.existsByCode(code); suffix++) {
            code = base + "_" + suffix;
        }
        return code;
    }

    private static String truncate(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    private static String trimTrailingUnderscores(String value) {
        return value.replaceAll("_+$", "");
    }

    private void publish(Role role, Change change, Set<Permission> previous, Set<Permission> current) {
        events.publishEvent(new RoleChanged(UUID.randomUUID(), role.getOrganizationId(), role.getId(),
                role.getCode(), change, currentUser.require().userId(), previous, current));
    }
}
