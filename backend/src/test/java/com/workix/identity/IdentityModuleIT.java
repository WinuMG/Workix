package com.workix.identity;

import com.workix.identity.internal.auth.AccessTokenService;
import com.workix.identity.internal.auth.AuthenticationService;
import com.workix.identity.internal.auth.AuthenticationService.Session;
import com.workix.identity.internal.domain.Role;
import com.workix.identity.internal.domain.UserAccount;
import com.workix.identity.internal.management.RoleManagementService;
import com.workix.identity.internal.management.UserManagementService;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.tenant.TenantContext;
import com.workix.testsupport.MutableClock;
import com.workix.testsupport.WorkixModuleTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.event.AuthorizationDeniedEvent;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.modulith.test.Scenario;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

/**
 * Module test of identity (sub-task 01.3.4): the module starts on its own and publishes {@link UserDeactivated},
 * {@link UserActivated}, {@link UserRolesChanged} and {@link RoleChanged} for its organization, and nothing when a
 * change is refused. For the audit trail (US-14.1) it also publishes {@link UserLoggedIn}, {@link LoginFailed},
 * {@link RefreshTokenReuseDetected} and {@link PermissionDenied}. The detailed rules are in {@code UserManagementIT} and {@code RoleManagementIT}.
 */
@WorkixModuleTest
@RecordApplicationEvents
class IdentityModuleIT {

    static final String PASSWORD = "Module-Test-2026";

    /** Refresh token reuse is only detected after the grace period, so the test moves the clock. */
    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {

        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(Instant.now());
        }
    }

    @MockitoBean
    CurrentUserProvider currentUser;

    @Autowired
    AuthenticationService authentication;

    @Autowired
    ApplicationEventPublisher publisher;

    @Autowired
    MutableClock clock;

    @Autowired
    UserManagementService users;

    @Autowired
    RoleManagementService roles;

    UUID organization;
    Role administrators;
    UserAccount administrator;
    UserAccount technician;

    @BeforeEach
    void createAdministratorAndTechnician() {
        organization = UUID.randomUUID();
        actAs(UUID.randomUUID());
        TenantContext.runAs(organization, () -> {
            administrators = roles.create("Administrators " + organization, "Manage users and roles",
                    EnumSet.of(Permission.USER_MANAGE, Permission.ROLE_MANAGE));
            administrator = users.create(email(), "Admin", PASSWORD, Set.of(administrators.getId()));
            technician = users.create(email(), "Technician", PASSWORD, Set.of());
        });
        actAs(administrator.getId());
    }

    @Test
    void deactivatingAUserPublishesUserDeactivated(Scenario scenario) {
        scenario.stimulate((tx, events) -> {
                    return TenantContext.callAs(organization, () -> users.deactivate(technician.getId()));
                })
                .andWaitForEventOfType(UserDeactivated.class)
                .matching(event -> event.userId().equals(technician.getId()))
                .toArriveAndVerify(event -> {
                    assertThat(event.eventId()).isNotNull();
                    assertThat(event.organizationId()).isEqualTo(organization);
                    assertThat(event.deactivatedBy()).isEqualTo(administrator.getId());
                });
    }

    @Test
    void activatingAUserPublishesUserActivated(Scenario scenario) {
        TenantContext.runAs(organization, () -> users.deactivate(technician.getId()));

        scenario.stimulate((tx, events) -> {
                    return TenantContext.callAs(organization, () -> users.activate(technician.getId()));
                })
                .andWaitForEventOfType(UserActivated.class)
                .matching(event -> event.userId().equals(technician.getId()))
                .toArriveAndVerify(event -> {
                    assertThat(event.organizationId()).isEqualTo(organization);
                    assertThat(event.activatedBy()).isEqualTo(administrator.getId());
                });
    }

    @Test
    void givingAUserRolesPublishesUserRolesChanged(Scenario scenario) {
        scenario.stimulate((tx, events) -> {
                    return TenantContext.callAs(organization,
                            () -> users.create(email(), "Planner", PASSWORD, Set.of(administrators.getId())));
                })
                .andWaitForEventOfType(UserRolesChanged.class)
                .matching(event -> event.changedBy().equals(administrator.getId()))
                .toArriveAndVerify((event, created) -> {
                    assertThat(event.userId()).isEqualTo(created.getId());
                    assertThat(event.organizationId()).isEqualTo(organization);
                    assertThat(event.previousRoles()).isEmpty();
                    assertThat(event.newRoles()).containsExactly(administrators.getCode());
                });
    }

    @Test
    void creatingARolePublishesRoleChanged(Scenario scenario) {
        scenario.stimulate((tx, events) -> {
                    return TenantContext.callAs(organization, () -> roles.create("Planners " + organization,
                            "Plan maintenance", EnumSet.of(Permission.MAINTENANCE_PLAN_MANAGE)));
                })
                .andWaitForEventOfType(RoleChanged.class)
                .matching(event -> event.change() == RoleChanged.Change.CREATED
                        && event.roleCode().startsWith("PLANNERS"))
                .toArriveAndVerify(event -> {
                    assertThat(event.organizationId()).isEqualTo(organization);
                    assertThat(event.previousPermissions()).isEmpty();
                    assertThat(event.newPermissions()).containsExactly(Permission.MAINTENANCE_PLAN_MANAGE);
                });
    }

    @Test
    void refusedChangePublishesNothing(ApplicationEvents events) {
        events.clear();

        assertThatThrownBy(() -> TenantContext.runAs(organization, () -> users.deactivate(administrator.getId())))
                .isInstanceOf(BusinessRuleException.class);

        assertThat(events.stream(UserDeactivated.class)).isEmpty();
    }

    @Test
    void loggingInPublishesUserLoggedIn(Scenario scenario) {
        scenario.stimulate((tx, events) -> {
                    return authentication.login(administrator.getEmail(), PASSWORD);
                })
                .andWaitForEventOfType(UserLoggedIn.class)
                .matching(event -> event.userId().equals(administrator.getId()))
                .toArriveAndVerify(event -> {
                    assertThat(event.eventId()).isNotNull();
                    assertThat(event.organizationId()).isEqualTo(organization);
                });
    }

    @Test
    void aWrongPasswordPublishesLoginFailed(ApplicationEvents events) {
        assertThatThrownBy(() -> authentication.login(technician.getEmail(), "wrong-password"))
                .isInstanceOf(RuntimeException.class);

        assertThat(events.stream(LoginFailed.class)).singleElement().satisfies(event -> {
            assertThat(event.organizationId()).isEqualTo(organization);
            assertThat(event.userId()).isEqualTo(technician.getId());
            assertThat(event.reason()).isEqualTo(LoginFailed.Reason.WRONG_PASSWORD);
        });
        assertThat(events.stream(UserLoggedIn.class)).isEmpty();
    }

    @Test
    void reusingAReplacedRefreshTokenPublishesRefreshTokenReuseDetected(ApplicationEvents events) {
        Session first = authentication.login(technician.getEmail(), PASSWORD);
        authentication.refresh(first.refreshToken());
        clock.set(clock.instant().plus(Duration.ofMinutes(1)));

        assertThatThrownBy(() -> authentication.refresh(first.refreshToken())).isInstanceOf(RuntimeException.class);

        assertThat(events.stream(RefreshTokenReuseDetected.class)).singleElement().satisfies(event -> {
            assertThat(event.organizationId()).isEqualTo(organization);
            assertThat(event.userId()).isEqualTo(technician.getId());
            assertThat(event.sessionId()).isNotNull();
        });
    }

    @Test
    void aDeniedRequestOfALoggedInUserPublishesPermissionDenied(ApplicationEvents events) {
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "HS256")
                .subject(technician.getId().toString())
                .claim(AccessTokenService.ORGANIZATION_CLAIM, organization.toString())
                .build();
        JwtAuthenticationToken caller = new JwtAuthenticationToken(jwt, java.util.List.of());

        publisher.publishEvent(new AuthorizationDeniedEvent<>(() -> caller, new Object(),
                new AuthorizationDecision(false)));

        assertThat(events.stream(PermissionDenied.class)).singleElement().satisfies(event -> {
            assertThat(event.organizationId()).isEqualTo(organization);
            assertThat(event.userId()).isEqualTo(technician.getId());
        });
    }

    private void actAs(UUID userId) {
        CurrentUser user = new CurrentUser(userId, organization, "admin@example.com", EnumSet.allOf(Permission.class));
        given(currentUser.require()).willReturn(user);
        given(currentUser.current()).willReturn(Optional.of(user));
    }

    private static String email() {
        return "user-" + UUID.randomUUID() + "@example.com";
    }
}
