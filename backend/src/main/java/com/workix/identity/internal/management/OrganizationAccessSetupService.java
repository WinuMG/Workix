package com.workix.identity.internal.management;

import com.workix.identity.OrganizationAccessSetup;
import com.workix.identity.internal.domain.RoleRepository;
import com.workix.identity.internal.domain.UserAccount;
import com.workix.shared.tenant.TenantContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
class OrganizationAccessSetupService implements OrganizationAccessSetup {

    private final StandardRoles standardRoles;
    private final RoleRepository roles;
    private final AccessGuards guards;
    private final PasswordEncoder passwordEncoder;

    OrganizationAccessSetupService(StandardRoles standardRoles, RoleRepository roles, AccessGuards guards,
            PasswordEncoder passwordEncoder) {
        this.standardRoles = standardRoles;
        this.roles = roles;
        this.guards = guards;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID createStandardRolesAndAdministrator(String email, String fullName, String password) {
        UUID organizationId = TenantContext.currentOrganization()
                .orElseThrow(() -> new IllegalStateException("Run inside the new organization's scope."));
        standardRoles.provision();
        UserAccount administrator =
                new UserAccount(organizationId, email, passwordEncoder.encode(password), fullName.trim());
        administrator.assignRole(roles.findByCode(StandardRoles.SYSTEM_ADMIN).orElseThrow());
        return guards.saveUser(administrator).getId();
    }
}
