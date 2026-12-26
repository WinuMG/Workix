package com.workix.identity.internal.auth;

import com.workix.identity.LoginFailed;
import com.workix.identity.RefreshTokenReuseDetected;
import com.workix.identity.UserLoggedIn;
import com.workix.identity.internal.auth.AccessTokenService.AccessToken;
import com.workix.identity.internal.auth.AuthenticationService.Session;
import com.workix.identity.internal.auth.AuthenticationService.SessionUser;
import com.workix.identity.internal.domain.AccountReference;
import com.workix.identity.internal.domain.RefreshToken;
import com.workix.identity.internal.domain.RefreshTokenRepository;
import com.workix.identity.internal.domain.UserAccount;
import com.workix.identity.internal.domain.UserAccountRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * The transactional steps of {@link AuthenticationService}. {@link AuthenticationService} runs the lookups in
 * system scope and everything else in the user's organization scope, and a scope must start before its transaction
 * does, so the transactions live in this separate bean.
 * <p>
 * Refused attempts throw {@link AuthenticationFailedException}. The transaction still commits in that case
 * ({@code noRollbackFor}) so failure counters and revocations are saved, together with the audit entries of
 * {@link UserLoggedIn}, {@link LoginFailed} and {@link RefreshTokenReuseDetected} (US-14.1).
 */
@Component
class AuthenticationTransactions {

    private static final Logger log = LoggerFactory.getLogger(AuthenticationTransactions.class);

    private final UserAccountRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final AccessTokenService accessTokens;
    private final PasswordEncoder passwordEncoder;
    private final IdentityProperties properties;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    AuthenticationTransactions(UserAccountRepository users, RefreshTokenRepository refreshTokens,
            AccessTokenService accessTokens, PasswordEncoder passwordEncoder, IdentityProperties properties,
            Clock clock, ApplicationEventPublisher events) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.accessTokens = accessTokens;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
        this.clock = clock;
        this.events = events;
    }

    /** System scope: which user and organization the email belongs to. */
    @Transactional(readOnly = true)
    public Optional<AccountReference> findAccount(String normalizedEmail) {
        return users.findReferenceByEmail(normalizedEmail);
    }

    /** System scope: which organization the refresh token belongs to. */
    @Transactional(readOnly = true)
    public Optional<UUID> findTokenOrganization(String refreshTokenValue) {
        return refreshTokens.findOrganizationIdByTokenHash(RefreshTokenValues.hash(refreshTokenValue));
    }

    /** Organization scope: checks the password and lockout, then starts a session. */
    @Transactional(noRollbackFor = AuthenticationFailedException.class)
    public Session login(UUID userId, String password) {
        UserAccount user = users.findById(userId).orElseThrow(AuthenticationFailedException::invalidCredentials);
        Instant now = clock.instant();

        if (user.isLocked(now)) {
            loginFailed(user, LoginFailed.Reason.ACCOUNT_LOCKED);
            throw AuthenticationFailedException.tooManyAttempts(Duration.between(now, user.getLockedUntil()));
        }
        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            IdentityProperties.Login limits = properties.login();
            if (user.recordFailedLogin(now, limits.maxFailedAttempts(), limits.lockDuration())) {
                log.warn("User {} locked after {} failed logins", user.getId(), limits.maxFailedAttempts());
                loginFailed(user, LoginFailed.Reason.LOCKED_OUT);
                throw AuthenticationFailedException.tooManyAttempts(limits.lockDuration());
            }
            loginFailed(user, LoginFailed.Reason.WRONG_PASSWORD);
            throw AuthenticationFailedException.invalidCredentials();
        }
        if (!user.isEnabled()) {
            loginFailed(user, LoginFailed.Reason.ACCOUNT_DISABLED);
            throw AuthenticationFailedException.accountDisabled();
        }

        user.recordSuccessfulLogin(now);
        events.publishEvent(new UserLoggedIn(UUID.randomUUID(), user.getOrganizationId(), user.getId()));
        return startSession(user, UUID.randomUUID(), now);
    }

    /** Organization scope: replaces the refresh token, or ends the session when an old one is reused. */
    @Transactional(noRollbackFor = AuthenticationFailedException.class)
    public Session refresh(String refreshTokenValue) {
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
            events.publishEvent(new RefreshTokenReuseDetected(UUID.randomUUID(), token.getUser().getOrganizationId(),
                    token.getUser().getId(), token.getFamilyId()));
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

    /** Organization scope: revokes the session the refresh token belongs to. */
    @Transactional
    public void logout(String refreshTokenValue) {
        refreshTokens.findByTokenHash(RefreshTokenValues.hash(refreshTokenValue))
                .ifPresent(token -> refreshTokens.revokeFamily(token.getFamilyId(), clock.instant()));
    }

    private void loginFailed(UserAccount user, LoginFailed.Reason reason) {
        events.publishEvent(new LoginFailed(UUID.randomUUID(), user.getOrganizationId(), user.getId(), reason));
    }

    private Session startSession(UserAccount user, UUID familyId, Instant now) {
        String refreshValue = RefreshTokenValues.newValue();
        Instant refreshExpiresAt = now.plus(properties.refreshToken().ttl());
        refreshTokens.save(new RefreshToken(user, familyId, RefreshTokenValues.hash(refreshValue), refreshExpiresAt));
        AccessToken accessToken = accessTokens.issue(user);
        return new Session(accessToken, refreshValue, refreshExpiresAt, SessionUser.of(user));
    }
}
