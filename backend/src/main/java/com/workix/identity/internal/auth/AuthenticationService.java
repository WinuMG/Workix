package com.workix.identity.internal.auth;

import com.workix.identity.Permission;
import com.workix.identity.internal.auth.AccessTokenService.AccessToken;
import com.workix.identity.internal.domain.AccountReference;
import com.workix.identity.internal.domain.UserAccount;
import com.workix.shared.tenant.TenantContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Login, token refresh and logout.
 * <ul>
 *   <li><b>Login</b> checks the password, counts failures and locks the account after too many, then starts a
 *       new session: a short-lived access token plus a refresh token (a new "family").</li>
 *   <li><b>Refresh</b> replaces the refresh token on every use. Presenting a token that was already replaced
 *       means someone holds a copy, so the whole family is revoked and everyone using it must log in again.</li>
 *   <li><b>Logout</b> revokes the family.</li>
 * </ul>
 * These are the only requests that start without an organization: users and refresh tokens belong to one
 * organization and are invisible outside it. So each call first looks up, in a short read-only system-scope step,
 * which organization the email or refresh token belongs to, and does everything else (password check, counters,
 * token rotation) in that organization's scope ({@link AuthenticationTransactions}).
 */
@Service
public class AuthenticationService {

    private final AuthenticationTransactions transactions;
    private final PasswordEncoder passwordEncoder;
    private final SecurityMetrics metrics;
    /** Checked when the email is unknown, so that case takes as long as a wrong password. */
    private final String dummyPasswordHash;

    AuthenticationService(AuthenticationTransactions transactions, PasswordEncoder passwordEncoder,
            SecurityMetrics metrics) {
        this.transactions = transactions;
        this.passwordEncoder = passwordEncoder;
        this.metrics = metrics;
        this.dummyPasswordHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    public Session login(String email, String password) {
        String normalizedEmail = UserAccount.normalizeEmail(email);
        Optional<AccountReference> account =
                TenantContext.callAsSystem(() -> transactions.findAccount(normalizedEmail));
        if (account.isEmpty()) {
            passwordEncoder.matches(password, dummyPasswordHash);
            metrics.unknownEmail();
            throw AuthenticationFailedException.invalidCredentials();
        }
        AccountReference found = account.get();
        return TenantContext.callAs(found.organizationId(), () -> transactions.login(found.userId(), password));
    }

    public Session refresh(String refreshTokenValue) {
        if (refreshTokenValue == null || refreshTokenValue.isBlank()) {
            throw AuthenticationFailedException.invalidRefreshToken();
        }
        UUID organizationId = TenantContext.callAsSystem(() -> transactions.findTokenOrganization(refreshTokenValue))
                .orElseThrow(AuthenticationFailedException::invalidRefreshToken);
        return TenantContext.callAs(organizationId, () -> transactions.refresh(refreshTokenValue));
    }

    /** Ends the session the refresh token belongs to. Unknown or missing tokens are ignored. */
    public void logout(String refreshTokenValue) {
        if (refreshTokenValue == null || refreshTokenValue.isBlank()) {
            return;
        }
        Optional<UUID> organizationId =
                TenantContext.callAsSystem(() -> transactions.findTokenOrganization(refreshTokenValue));
        if (organizationId.isPresent()) {
            TenantContext.runAs(organizationId.get(), () -> transactions.logout(refreshTokenValue));
        }
    }

    /**
     * A started or renewed session.
     *
     * @param refreshToken the raw refresh token value; only ever sent to the browser in an HttpOnly cookie
     */
    public record Session(AccessToken accessToken, String refreshToken, Instant refreshTokenExpiresAt,
            SessionUser user) {
    }

    public record SessionUser(UUID id, UUID organizationId, String email, String fullName, Set<String> roles,
            Set<Permission> permissions) {

        static SessionUser of(UserAccount user) {
            return new SessionUser(user.getId(), user.getOrganizationId(), user.getEmail(), user.getFullName(),
                    user.getRoleCodes(), user.getPermissions());
        }
    }
}
