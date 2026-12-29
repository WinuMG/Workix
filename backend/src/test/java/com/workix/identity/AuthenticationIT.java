package com.workix.identity;

import com.jayway.jsonpath.JsonPath;
import com.workix.TestcontainersConfiguration;
import com.workix.identity.IdentityTestSupport.TestUsers;
import com.workix.identity.internal.domain.UserAccount;
import com.workix.testsupport.MutableClock;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.util.Map;
import java.util.stream.Collectors;

import static com.workix.identity.IdentityTestSupport.PASSWORD;
import static com.workix.identity.IdentityTestSupport.T0;
import static com.workix.identity.IdentityTestSupport.login;
import static com.workix.identity.IdentityTestSupport.refresh;
import static com.workix.identity.IdentityTestSupport.refreshCookie;
import static com.workix.identity.IdentityTestSupport.setCookieHeader;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Login, token expiry, refresh token replacement, reuse of an old refresh token, logout and the failed-login
 * limit, through the real HTTP API against PostgreSQL (US-02.1, sub-task 02.1.4).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class AuthenticationIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    MutableClock clock;

    @Autowired
    TestUsers testUsers;

    @Autowired
    MeterRegistry metrics;

    UserAccount user;

    @BeforeEach
    void setUp() {
        clock.set(T0);
        user = testUsers.create("MAINTENANCE_TECHNICIAN");
    }

    @Nested
    class Login {

        @Test
        void returnsAccessTokenAndSetsRefreshCookie() throws Exception {
            MockHttpServletResponse response = login(mvc, user.getEmail(), PASSWORD)
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                    .andExpect(jsonPath("$.tokenType").value("Bearer"))
                    .andExpect(jsonPath("$.accessToken").isNotEmpty())
                    .andExpect(jsonPath("$.expiresIn").value(900))
                    .andExpect(jsonPath("$.user.id").value(user.getId().toString()))
                    .andExpect(jsonPath("$.user.organizationId").value(user.getOrganizationId().toString()))
                    .andExpect(jsonPath("$.user.roles[0]").value("MAINTENANCE_TECHNICIAN"))
                    .andExpect(jsonPath("$.user.permissions", hasItem("WORK_ORDER_EXECUTE")))
                    .andExpect(jsonPath("$.user.permissions", not(hasItem("USER_MANAGE"))))
                    .andExpect(content().string(not(containsString("refreshToken"))))
                    .andReturn().getResponse();

            String cookie = setCookieHeader(response);
            assertThat(cookie).contains("HttpOnly", "SameSite=Strict", "Secure", "Path=/api/v1/auth");
            assertThat(refreshCookie(response)).hasSizeGreaterThanOrEqualTo(43);
        }

        @Test
        void emailIsCaseInsensitive() throws Exception {
            login(mvc, user.getEmail().toUpperCase(), PASSWORD).andExpect(status().isOk());
        }

        @Test
        void wrongPasswordIsRejected() throws Exception {
            expectProblem(login(mvc, user.getEmail(), "wrong-password"), 401, "INVALID_CREDENTIALS")
                    .andExpect(jsonPath("$.detail").value("The email or password is incorrect."))
                    .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
        }

        @Test
        void unknownEmailGetsTheSameAnswerAsAWrongPassword() throws Exception {
            expectProblem(login(mvc, "nobody@example.com", PASSWORD), 401, "INVALID_CREDENTIALS")
                    .andExpect(jsonPath("$.detail").value("The email or password is incorrect."));
        }

        @Test
        void disabledAccountCannotLogIn() throws Exception {
            testUsers.disable(user.getId());

            expectProblem(login(mvc, user.getEmail(), PASSWORD), 401, "ACCOUNT_DISABLED");
        }

        @Test
        void invalidRequestIsRejected() throws Exception {
            expectProblem(login(mvc, "not-an-email", ""), 400, "VALIDATION_FAILED");
        }
    }

    @Nested
    class FailedLoginLimit {

        @Test
        void fifthWrongPasswordLocksTheAccount() throws Exception {
            for (int i = 1; i <= 4; i++) {
                expectProblem(login(mvc, user.getEmail(), "wrong-" + i), 401, "INVALID_CREDENTIALS");
            }

            expectProblem(login(mvc, user.getEmail(), "wrong-5"), 429, "TOO_MANY_LOGIN_ATTEMPTS")
                    .andExpect(header().string(HttpHeaders.RETRY_AFTER, "900"));
        }

        @Test
        void lockedAccountRejectsEvenTheCorrectPassword() throws Exception {
            lockAccount();
            clock.advance(Duration.ofMinutes(5));

            expectProblem(login(mvc, user.getEmail(), PASSWORD), 429, "TOO_MANY_LOGIN_ATTEMPTS")
                    .andExpect(header().string(HttpHeaders.RETRY_AFTER, "600"))
                    .andExpect(jsonPath("$.detail").value("Too many failed login attempts. Try again in 10 minutes."));
        }

        @Test
        void accountUnlocksAfterTheLockDuration() throws Exception {
            lockAccount();
            clock.advance(Duration.ofMinutes(15));

            login(mvc, user.getEmail(), PASSWORD).andExpect(status().isOk());
        }

        @Test
        void successfulLoginResetsTheCount() throws Exception {
            for (int i = 0; i < 4; i++) {
                login(mvc, user.getEmail(), "wrong");
            }
            login(mvc, user.getEmail(), PASSWORD).andExpect(status().isOk());

            assertThat(testUsers.reload(user.getId()).getFailedLoginAttempts()).isZero();
            expectProblem(login(mvc, user.getEmail(), "wrong"), 401, "INVALID_CREDENTIALS");
        }

        @Test
        void failuresOfOneUserDoNotLockAnother() throws Exception {
            UserAccount other = testUsers.create("MAINTENANCE_TECHNICIAN");
            lockAccount();

            login(mvc, other.getEmail(), PASSWORD).andExpect(status().isOk());
        }

        private void lockAccount() throws Exception {
            for (int i = 0; i < 5; i++) {
                login(mvc, user.getEmail(), "wrong");
            }
        }
    }

    @Nested
    class AccessToken {

        @Test
        void validTokenGivesAccess() throws Exception {
            String token = accessToken(login(mvc, user.getEmail(), PASSWORD));

            mvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.email").value(user.getEmail()))
                    .andExpect(jsonPath("$.organizationId").value(user.getOrganizationId().toString()));
        }

        @Test
        void expiredTokenIsRejected() throws Exception {
            String token = accessToken(login(mvc, user.getEmail(), PASSWORD));
            clock.advance(Duration.ofMinutes(15).plusSeconds(1));

            expectProblem(mvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)),
                    401, "AUTHENTICATION_REQUIRED")
                    .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"));
        }

        @Test
        void missingTokenIsRejected() throws Exception {
            expectProblem(mvc.perform(get("/api/v1/auth/me")), 401, "AUTHENTICATION_REQUIRED");
        }

        @Test
        void garbageTokenIsRejected() throws Exception {
            expectProblem(mvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer abc.def.ghi")),
                    401, "AUTHENTICATION_REQUIRED");
        }
    }

    @Nested
    class RefreshTokenReplacement {

        @Test
        void refreshIssuesNewAccessTokenAndReplacesTheRefreshToken() throws Exception {
            MockHttpServletResponse first = login(mvc, user.getEmail(), PASSWORD).andReturn().getResponse();
            String firstRefresh = refreshCookie(first);
            clock.advance(Duration.ofMinutes(14));

            MockHttpServletResponse second = refresh(mvc, firstRefresh)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.accessToken").isNotEmpty())
                    .andExpect(jsonPath("$.user.id").value(user.getId().toString()))
                    .andReturn().getResponse();

            String secondRefresh = refreshCookie(second);
            assertThat(secondRefresh).isNotBlank().isNotEqualTo(firstRefresh);
            assertThat(JsonPath.<String>read(second.getContentAsString(), "$.accessToken"))
                    .isNotEqualTo(JsonPath.<String>read(first.getContentAsString(), "$.accessToken"));
        }

        @Test
        void sessionCanBeKeptAliveByRefreshingRepeatedly() throws Exception {
            String token = refreshCookie(login(mvc, user.getEmail(), PASSWORD).andReturn().getResponse());

            for (int i = 0; i < 3; i++) {
                clock.advance(Duration.ofMinutes(14));
                token = refreshCookie(refresh(mvc, token).andExpect(status().isOk()).andReturn().getResponse());
            }
        }

        @Test
        void missingCookieIsRejected() throws Exception {
            expectProblem(refresh(mvc, null), 401, "INVALID_REFRESH_TOKEN");
        }

        @Test
        void unknownTokenIsRejectedAndCookieCleared() throws Exception {
            MockHttpServletResponse response = expectProblem(refresh(mvc, "made-up-token"), 401, "INVALID_REFRESH_TOKEN")
                    .andReturn().getResponse();

            assertThat(setCookieHeader(response)).contains("Max-Age=0");
        }

        @Test
        void expiredRefreshTokenIsRejected() throws Exception {
            String token = refreshCookie(login(mvc, user.getEmail(), PASSWORD).andReturn().getResponse());
            clock.advance(Duration.ofDays(7));

            expectProblem(refresh(mvc, token), 401, "INVALID_REFRESH_TOKEN");
        }

        @Test
        void disabledUserCannotRefresh() throws Exception {
            String token = refreshCookie(login(mvc, user.getEmail(), PASSWORD).andReturn().getResponse());
            testUsers.disable(user.getId());

            expectProblem(refresh(mvc, token), 401, "INVALID_REFRESH_TOKEN");
        }
    }

    @Nested
    class RefreshTokenReuse {

        @Test
        void reusingAReplacedTokenEndsTheWholeSession() throws Exception {
            String stolen = refreshCookie(login(mvc, user.getEmail(), PASSWORD).andReturn().getResponse());
            String current = refreshCookie(refresh(mvc, stolen).andReturn().getResponse());
            clock.advance(Duration.ofMinutes(1));

            MockHttpServletResponse reuse = expectProblem(refresh(mvc, stolen), 401, "REFRESH_TOKEN_REUSED")
                    .andReturn().getResponse();
            assertThat(setCookieHeader(reuse)).contains("Max-Age=0");

            // The legitimate holder's newer token was revoked too, so both parties must log in again.
            expectProblem(refresh(mvc, current), 401, "INVALID_REFRESH_TOKEN");
        }

        @Test
        void reuseWithinTheGracePeriodDoesNotEndTheSession() throws Exception {
            String old = refreshCookie(login(mvc, user.getEmail(), PASSWORD).andReturn().getResponse());
            String current = refreshCookie(refresh(mvc, old).andReturn().getResponse());
            clock.advance(Duration.ofSeconds(5));

            MockHttpServletResponse rotated = expectProblem(refresh(mvc, old), 401, "REFRESH_TOKEN_ROTATED")
                    .andReturn().getResponse();
            assertThat(setCookieHeader(rotated)).as("browser keeps its newer cookie").isNull();

            refresh(mvc, current).andExpect(status().isOk());
        }

        @Test
        void reuseDoesNotAffectOtherSessionsOfTheSameUser() throws Exception {
            String laptop = refreshCookie(login(mvc, user.getEmail(), PASSWORD).andReturn().getResponse());
            String phone = refreshCookie(login(mvc, user.getEmail(), PASSWORD).andReturn().getResponse());
            refresh(mvc, laptop);
            clock.advance(Duration.ofMinutes(1));

            expectProblem(refresh(mvc, laptop), 401, "REFRESH_TOKEN_REUSED");

            refresh(mvc, phone).andExpect(status().isOk());
        }
    }

    @Nested
    class Logout {

        @Test
        void logoutEndsTheSessionAndClearsTheCookie() throws Exception {
            String token = refreshCookie(login(mvc, user.getEmail(), PASSWORD).andReturn().getResponse());

            MockHttpServletResponse response = mvc.perform(post("/api/v1/auth/logout")
                            .cookie(new jakarta.servlet.http.Cookie(IdentityTestSupport.COOKIE, token)))
                    .andExpect(status().isNoContent())
                    .andReturn().getResponse();

            assertThat(setCookieHeader(response)).contains("Max-Age=0");
            expectProblem(refresh(mvc, token), 401, "INVALID_REFRESH_TOKEN");
        }

        @Test
        void logoutWithoutCookieSucceeds() throws Exception {
            mvc.perform(post("/api/v1/auth/logout")).andExpect(status().isNoContent());
        }
    }

    /** The numbers of the security dashboard (US-15.2). */
    @Nested
    class SecurityCounters {

        @Test
        void loginsAndRefusedLoginsAreCountedWithTheirReason() throws Exception {
            Map<String, Double> before = counts();

            login(mvc, user.getEmail(), PASSWORD);
            login(mvc, "nobody@example.com", PASSWORD);
            for (int i = 1; i <= 6; i++) {
                login(mvc, user.getEmail(), "wrong-" + i);
            }

            assertThat(increaseSince(before)).containsExactlyInAnyOrderEntriesOf(Map.of(
                    "login_succeeded/none", 1.0,
                    "login_failed/unknown_email", 1.0,
                    "login_failed/wrong_password", 4.0,
                    "login_failed/locked_out", 1.0,
                    "login_failed/account_locked", 1.0));
        }

        @Test
        void deniedPermissionsAndReusedTokensAreCounted() throws Exception {
            ResultActions session = login(mvc, user.getEmail(), PASSWORD);
            String replaced = refreshCookie(session.andReturn().getResponse());
            refresh(mvc, replaced);
            clock.advance(Duration.ofMinutes(1));
            Map<String, Double> before = counts();

            refresh(mvc, replaced);
            mvc.perform(get("/api/v1/users").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken(session)))
                    .andExpect(status().isForbidden());

            assertThat(increaseSince(before)).containsExactlyInAnyOrderEntriesOf(Map.of(
                    "refresh_token_reused/none", 1.0,
                    "permission_denied/none", 1.0));
        }

        private Map<String, Double> counts() {
            return metrics.find("workix.security.events").counters().stream().collect(Collectors.toMap(
                    counter -> counter.getId().getTag("type") + "/" + counter.getId().getTag("reason"),
                    Counter::count));
        }

        private Map<String, Double> increaseSince(Map<String, Double> before) {
            Map<String, Double> increase = counts();
            increase.replaceAll((name, count) -> count - before.get(name));
            increase.values().removeIf(count -> count == 0);
            return increase;
        }
    }

    private static String accessToken(ResultActions loginResult) throws Exception {
        return JsonPath.read(loginResult.andReturn().getResponse().getContentAsString(), "$.accessToken");
    }

    private static ResultActions expectProblem(ResultActions result, int status, String code) throws Exception {
        return result
                .andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value(code));
    }
}
