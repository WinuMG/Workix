package com.workix.identity.internal.auth;

import com.workix.identity.Permission;
import com.workix.identity.internal.auth.AccessTokenService.AccessToken;
import com.workix.identity.internal.domain.RefreshToken;
import com.workix.identity.internal.domain.RefreshTokenRepository;
import com.workix.identity.internal.domain.UserAccount;
import com.workix.identity.internal.domain.UserAccountRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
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
 * Refused attempts throw {@link AuthenticationFailedException}. The transaction still commits in that case
 * ({@code noRollbackFor}) so failure counters and revocations are saved.
 */
@Service
public class AuthenticationService {

    private static final Logger log = LoggerFactory.getLogger(AuthenticationService.class);

    private final UserAccountRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final AccessTokenService accessTokens;
    private final PasswordEncoder passwordEncoder;
    private final IdentityProperties properties;
    private final Clock clock;
    /** Checked when the email is unknown, so that case takes as long as a wrong password. */
    private final String dummyPasswordHash;

    AuthenticationService(UserAccountRepository users, RefreshTokenRepository refreshTokens,
            AccessTokenService accessTokens, PasswordEncoder passwordEncoder, IdentityProperties properties,
            Clock clock) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.accessTokens = accessTokens;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
        this.clock = clock;
        this.dummyPasswordHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    @Transactional(noRollbackFor = AuthenticationFailedException.class)
    public Session login(String email, String password) {
        Optional<UserAccount> found = users.findByEmail(UserAccount.normalizeEmail(email));
        if (found.isEmpty()) {
            passwordEncoder.matches(password, dummyPasswordHash);
            throw AuthenticationFailedException.invalidCredentials();
        }
        UserAccount user = found.get();
        Instant now = clock.instant();

        if (user.isLocked(now)) {
            throw AuthenticationFailedException.tooManyAttempts(Duration.between(now, user.getLockedUntil()));
        }
        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            IdentityProperties.Login limits = properties.login();
            if (user.recordFailedLogin(now, limits.maxFailedAttempts(), limits.lockDuration())) {
                log.warn("User {} locked after {} failed logins", user.getId(), limits.maxFailedAttempts());
                throw AuthenticationFailedException.tooManyAttempts(limits.lockDuration());
            }
            throw AuthenticationFailedException.invalidCredentials();
        }
        if (!user.isEnabled()) {
            throw AuthenticationFailedException.accountDisabled();
        }

        user.recordSuccessfulLogin(now);
        return startSession(user, UUID.randomUUID(), now);
    }

    @Transactional(noRollbackFor = AuthenticationFailedException.class)
    public Session refresh(String refreshTokenValue) {
        if (refreshTokenValue == null || refreshTokenValue.isBlank()) {
            throw AuthenticationFailedException.invalidRefreshToken();
        }
        RefreshToken token = refreshTokens.findForUpdateByTokenHash(RefreshTokenValues.hash(refreshTokenValue))
                .orElseThrow(AuthenticationFailedException::invalidRefreshToken);
        Instant now = clock.instant();

        if (token.isRevoked()) {
            throw AuthenticationFailedException.invalidRefreshToken();
        }
        if (token.isUsed()) {
            if (now.isBefore(token.getUsedAt().plus(properties.refreshToken().reuseGrace()))) {
                throw AuthenticationFailedException.refreshTokenRotated();
            }
            log.warn("Refresh token reuse detected for user {}; revoking session {}",
                    token.getUser().getId(), token.getFamilyId());
            refreshTokens.revokeFamily(token.getFamilyId(), now);
            throw AuthenticationFailedException.refreshTokenReused();
        }
        if (token.isExpired(now)) {
            token.revoke(now);
            throw AuthenticationFailedException.invalidRefreshToken();
        }
        UserAccount user = token.getUser();
        if (!user.isEnabled()) {
            refreshTokens.revokeFamily(token.getFamilyId(), now);
            throw AuthenticationFailedException.invalidRefreshToken();
        }

        token.markUsed(now);
        return startSession(user, token.getFamilyId(), now);
    }

    /** Ends the session the refresh token belongs to. Unknown or missing tokens are ignored. */
    @Transactional
    public void logout(String refreshTokenValue) {
        if (refreshTokenValue == null || refreshTokenValue.isBlank()) {
            return;
        }
        refreshTokens.findByTokenHash(RefreshTokenValues.hash(refreshTokenValue))
                .ifPresent(token -> refreshTokens.revokeFamily(token.getFamilyId(), clock.instant()));
    }

    private Session startSession(UserAccount user, UUID familyId, Instant now) {
        String refreshValue = RefreshTokenValues.newValue();
        Instant refreshExpiresAt = now.plus(properties.refreshToken().ttl());
        refreshTokens.save(new RefreshToken(user, familyId, RefreshTokenValues.hash(refreshValue), refreshExpiresAt));
        AccessToken accessToken = accessTokens.issue(user);
        return new Session(accessToken, refreshValue, refreshExpiresAt, SessionUser.of(user));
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
