package com.workix.identity;

import com.workix.TestcontainersConfiguration;
import com.workix.testsupport.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import static com.workix.identity.IdentityTestSupport.T0;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The organization of a request comes only from a valid access token (US-02.3): correctly signed tokens whose user
 * id or organization claim is missing or invalid are rejected with 401, never answered with a 500 or run without
 * an organization.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class AccessTokenClaimsIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JwtEncoder encoder;

    @Autowired
    MutableClock clock;

    @BeforeEach
    void resetClock() {
        clock.set(T0);
    }

    @Test
    void validClaimsAreAccepted() throws Exception {
        call(token(claims -> {
        })).andExpect(status().isOk());
    }

    @Test
    void missingOrganizationIsRejected() throws Exception {
        expectRejected(call(token(claims -> claims.claims(map -> map.remove("org")))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "not-a-uuid", "1-1-1-1-1", "00000000-0000-0000-0000-000000000000",
            "ffffffff-ffff-ffff-ffff-ffffffffffff"})
    void invalidOrganizationIsRejected(String organization) throws Exception {
        expectRejected(call(token(claims -> claims.claim("org", organization))));
    }

    @Test
    void organizationOfTheWrongTypeIsRejected() throws Exception {
        expectRejected(call(token(claims -> claims.claim("org", List.of(UUID.randomUUID().toString())))));
    }

    @Test
    void missingUserIdIsRejected() throws Exception {
        expectRejected(call(token(claims -> claims.claims(map -> map.remove("sub")))));
    }

    @Test
    void invalidUserIdIsRejected() throws Exception {
        expectRejected(call(token(claims -> claims.subject("admin"))));
    }

    @Test
    void expiredTokenIsRejected() throws Exception {
        String token = token(claims -> {
        });
        clock.advance(Duration.ofMinutes(16));

        expectRejected(call(token));
    }

    private ResultActions call(String token) throws Exception {
        return mvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private static void expectRejected(ResultActions result) throws Exception {
        result.andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
    }

    /** A correctly signed token with valid claims, changed by {@code customizer}. */
    private String token(Consumer<JwtClaimsSet.Builder> customizer) {
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer("workix")
                .subject(UUID.randomUUID().toString())
                .issuedAt(clock.instant())
                .expiresAt(clock.instant().plus(Duration.ofMinutes(15)))
                .claim("org", UUID.randomUUID().toString())
                .claim("email", "someone@example.com")
                .claim("perms", List.of());
        customizer.accept(claims);
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims.build()))
                .getTokenValue();
    }
}
