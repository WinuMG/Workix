package com.workix.identity.internal.bootstrap;

import com.workix.identity.internal.domain.RoleRepository;
import com.workix.identity.internal.domain.UserAccount;
import com.workix.identity.internal.domain.UserAccountRepository;
import com.workix.identity.internal.management.StandardRoles;
import com.workix.shared.tenant.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

/**
 * Local development only ({@code local} profile): gives the demo organization its standard roles, and creates one
 * demo user per standard role when it has no users yet, for example {@code admin@workix.local}. All use the password
 * from {@code workix.identity.demo.password} (see {@code application-local.yml}). The organization module creates the
 * demo organization's details and settings.
 */
@Component
@Profile("local")
class LocalDemoUsers implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(LocalDemoUsers.class);

    /** role code, email, display name */
    private static final List<List<String>> DEMO_USERS = List.of(
            List.of("SYSTEM_ADMIN", "admin@workix.local", "Demo System Administrator"),
            List.of("FACTORY_MANAGER", "factory.manager@workix.local", "Demo Factory Manager"),
            List.of("MAINTENANCE_MANAGER", "maintenance.manager@workix.local", "Demo Maintenance Manager"),
            List.of("MAINTENANCE_TECHNICIAN", "technician@workix.local", "Demo Maintenance Technician"),
            List.of("INVENTORY_MANAGER", "inventory.manager@workix.local", "Demo Inventory Manager"),
            List.of("PRODUCTION_SUPERVISOR", "production.supervisor@workix.local", "Demo Production Supervisor"));

    private final UserAccountRepository users;
    private final RoleRepository roles;
    private final StandardRoles standardRoles;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate tx;
    private final UUID organizationId;
    private final String password;

    LocalDemoUsers(UserAccountRepository users, RoleRepository roles, StandardRoles standardRoles,
            PasswordEncoder passwordEncoder, TransactionTemplate tx,
            @Value("${workix.identity.demo.organization-id}") UUID organizationId,
            @Value("${workix.identity.demo.password}") String password) {
        this.users = users;
        this.roles = roles;
        this.standardRoles = standardRoles;
        this.passwordEncoder = passwordEncoder;
        this.tx = tx;
        this.organizationId = organizationId;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        TenantContext.runAs(organizationId, () -> tx.executeWithoutResult(status -> createDemoUsers()));
    }

    private void createDemoUsers() {
        standardRoles.provision();
        if (users.count() > 0) {
            return;
        }
        String passwordHash = passwordEncoder.encode(password);
        for (List<String> demo : DEMO_USERS) {
            UserAccount user = new UserAccount(organizationId, demo.get(1), passwordHash, demo.get(2));
            roles.findByCode(demo.get(0)).ifPresent(user::assignRole);
            users.save(user);
        }
        log.info("Created local demo users ({}@workix.local, ...); password is workix.identity.demo.password",
                "admin");
    }
}
