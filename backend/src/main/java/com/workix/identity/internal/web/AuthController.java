package com.workix.identity.internal.web;

import com.workix.identity.internal.auth.AuthenticationService;
import com.workix.identity.internal.auth.AuthenticationService.Session;
import com.workix.identity.internal.web.AuthDtos.LoginRequest;
import com.workix.identity.internal.web.AuthDtos.TokenResponse;
import com.workix.identity.internal.web.AuthDtos.UserResponse;
import com.workix.shared.web.ApiPaths;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;

@RestController
@RequestMapping(ApiPaths.V1 + "/auth")
@Tag(name = "Authentication", description = "Login, token refresh and logout")
class AuthController {

    private final AuthenticationService authentication;
    private final RefreshTokenCookies cookies;
    private final Clock clock;

    AuthController(AuthenticationService authentication, RefreshTokenCookies cookies, Clock clock) {
        this.authentication = authentication;
        this.cookies = cookies;
        this.clock = clock;
    }

    @PostMapping("/login")
    @Operation(summary = "Log in with email and password",
            description = "Returns an access token and sets the refresh token as an HttpOnly cookie. "
                    + "After too many wrong passwords the account is locked for a while (429).")
    ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest request) {
        return tokenResponse(authentication.login(request.email(), request.password()));
    }

    @PostMapping("/refresh")
    @Operation(summary = "Get a new access token",
            description = "Uses the refresh token cookie and replaces it with a new one. Reusing an old refresh "
                    + "token ends the session.")
    ResponseEntity<TokenResponse> refresh(
            @Parameter(hidden = true) @CookieValue(name = "${workix.identity.refresh-token.cookie-name:workix_refresh}",
                    required = false) String refreshToken) {
        return tokenResponse(authentication.refresh(refreshToken));
    }

    @PostMapping("/logout")
    @Operation(summary = "Log out", description = "Ends the session and clears the refresh token cookie.")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    ResponseEntity<Void> logout(
            @Parameter(hidden = true) @CookieValue(name = "${workix.identity.refresh-token.cookie-name:workix_refresh}",
                    required = false) String refreshToken) {
        authentication.logout(refreshToken);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookies.clear().toString())
                .build();
    }

    @GetMapping("/me")
    @Operation(summary = "The logged-in user")
    UserResponse me(@AuthenticationPrincipal Jwt jwt) {
        return UserResponse.of(jwt);
    }

    private ResponseEntity<TokenResponse> tokenResponse(Session session) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE,
                        cookies.create(session.refreshToken(), session.refreshTokenExpiresAt()).toString())
                .body(TokenResponse.of(session, clock));
    }
}
