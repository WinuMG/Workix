package com.workix.identity;

import com.workix.identity.internal.domain.RoleRepository;
import com.workix.identity.internal.domain.UserAccount;
import com.workix.identity.internal.domain.UserAccountRepository;
import com.workix.testsupport.MutableClock;
import jakarta.servlet.http.Cookie;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Shared setup for the identity integration tests: a settable clock, a probe endpoint for permission checks,
 * and helpers to create users and log in through the real API.
 */
public final class IdentityTestSupport {

    public static final Instant T0 = Instant.parse("2026-11-02T08:00:00Z");
    public static final String PASSWORD = "Correct-Horse-9";
    public static final String COOKIE = "workix_refresh";

    private IdentityTestSupport() {
    }

    @TestConfiguration(proxyBeanMethods = false)
    public static class Configuration {

        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(T0);
        }

        @Bean
        TestUsers testUsers(UserAccountRepository users, RoleRepository roles, PasswordEncoder passwordEncoder,
                TransactionTemplate tx) {
            return new TestUsers(users, roles, passwordEncoder, tx);
        }
    }

    /**
     * Test-only endpoints protected by permissions, so tests can check what a logged-in user may do. Found by
     * component scanning (test classes under {@code com.workix} are scanned in {@code @SpringBootTest}s).
     */
    @RestController
    @RequestMapping("/api/v1/test/permission-probe")
    public static class PermissionProbeController {

        /** 200 when the user has the named permission, 403 otherwise. */
        @GetMapping("/{permission}")
        @PreAuthorize("hasAuthority(#permission)")
        String check(@PathVariable String permission) {
            return permission;
        }

        /** Protected with the annotation that production code uses. */
        @GetMapping("/annotated/user-manage")
        @RequiresPermission(Permission.USER_MANAGE)
        String annotated() {
            return "ok";
        }
    }

    /** Creates users with a known password directly in the database. */
    public static class TestUsers {

        private final UserAccountRepository users;
        private final RoleRepository roles;
        private final PasswordEncoder passwordEncoder;
        private final TransactionTemplate tx;

        TestUsers(UserAccountRepository users, RoleRepository roles, PasswordEncoder passwordEncoder,
                TransactionTemplate tx) {
            this.users = users;
            this.roles = roles;
            this.passwordEncoder = passwordEncoder;
            this.tx = tx;
        }

        /** A user with a unique email in a new organization. */
        public UserAccount create(String... roleCodes) {
            return create(UUID.randomUUID(), roleCodes);
        }

        public UserAccount create(UUID organizationId, String... roleCodes) {
            String email = "user-" + UUID.randomUUID() + "@example.com";
            return tx.execute(status -> {
                UserAccount user = new UserAccount(organizationId, email, passwordEncoder.encode(PASSWORD), "Test User");
                for (String code : roleCodes) {
                    user.assignRole(roles.findByCode(code).orElseThrow());
                }
                return users.save(user);
            });
        }

        public UserAccount reload(UUID id) {
            return tx.execute(status -> users.findById(id).orElseThrow());
        }

        public void disable(UUID id) {
            tx.executeWithoutResult(status -> users.findById(id).orElseThrow().disable());
        }
    }

    public static ResultActions login(MockMvc mvc, String email, String password) throws Exception {
        return mvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"));
    }

    public static ResultActions refresh(MockMvc mvc, String refreshToken) throws Exception {
        var request = post("/api/v1/auth/refresh");
        if (refreshToken != null) {
            request.cookie(new Cookie(COOKIE, refreshToken));
        }
        return mvc.perform(request);
    }

    /** The refresh token value from the Set-Cookie header, or {@code null} when none was set. */
    public static String refreshCookie(MockHttpServletResponse response) {
        for (String header : response.getHeaders(HttpHeaders.SET_COOKIE)) {
            if (header.startsWith(COOKIE + "=")) {
                return header.substring(COOKIE.length() + 1, header.indexOf(';'));
            }
        }
        return null;
    }

    public static String setCookieHeader(MockHttpServletResponse response) {
        return response.getHeaders(HttpHeaders.SET_COOKIE).stream()
                .filter(header -> header.startsWith(COOKIE + "="))
                .findFirst().orElse(null);
    }
}
