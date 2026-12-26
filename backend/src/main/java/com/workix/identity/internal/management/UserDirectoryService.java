package com.workix.identity.internal.management;

import com.workix.identity.Permission;
import com.workix.identity.UserDirectory;
import com.workix.identity.internal.domain.UserAccount;
import com.workix.identity.internal.domain.UserAccountRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
class UserDirectoryService implements UserDirectory {

    private final UserAccountRepository users;

    UserDirectoryService(UserAccountRepository users) {
        this.users = users;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, UserSummary> findUsers(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return users.findAllWithRolesById(new HashSet<>(ids)).stream()
                .map(UserDirectoryService::summary)
                .collect(Collectors.toMap(UserSummary::id, Function.identity()));
    }

    @Override
    @Transactional(readOnly = true)
    public List<UserSummary> allUsers() {
        return users.findAllWithRoles().stream().map(UserDirectoryService::summary).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<UserSummary> activeUsersWith(Permission permission) {
        return users.findActiveWithPermission(permission).stream().map(UserDirectoryService::summary).toList();
    }

    private static UserSummary summary(UserAccount user) {
        return new UserSummary(user.getId(), user.getFullName(), user.getEmail(), user.isEnabled(),
                user.getPermissions());
    }
}
