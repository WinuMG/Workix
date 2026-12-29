package com.workix.identity.internal.security;

import com.workix.identity.internal.auth.AccessTokenService;
import com.workix.identity.internal.auth.IdentityProperties;
import com.workix.shared.web.ApiPaths;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.annotation.AnnotationTemplateExpressionDefaults;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.servlet.HandlerExceptionResolver;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Collection;
import java.util.List;

/**
 * Web security for the API.
 * <ul>
 *   <li>Every {@code /api/**} request needs a valid access token ({@code Authorization: Bearer ...}), except
 *       login, refresh and logout. API documentation is public.</li>
 *   <li>The token's {@code perms} claim becomes the user's authorities, one per {@code Permission}. There are
 *       no role authorities: code checks permissions only ({@code @RequiresPermission}).</li>
 *   <li>The token's {@code org} claim is the request's organization: {@link OrganizationContextFilter} runs the
 *       rest of the request in that organization's scope. A token without a valid {@code org} or {@code sub} is
 *       rejected (401).</li>
 *   <li>No server session and no CSRF token: the access token is sent in a header, which a cross-site page
 *       cannot do. The refresh cookie is {@code SameSite=Strict} and limited to the auth endpoints.</li>
 *   <li>401 and 403 are returned as Problem Details like every other error.</li>
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
@EnableConfigurationProperties(IdentityProperties.class)
class SecurityConfiguration {

    private static final String AUTH = ApiPaths.V1 + "/auth";

    /** Login, refresh and logout: public, and they find the organization from the submitted credentials. */
    private static final RequestMatcher CREDENTIAL_ENDPOINTS = new OrRequestMatcher(
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, AUTH + "/login"),
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, AUTH + "/refresh"),
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, AUTH + "/logout"));

    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http, JwtAuthenticationConverter jwtAuthenticationConverter,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver) throws Exception {
        AuthenticationEntryPoint entryPoint = (request, response, exception) -> {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            exceptionResolver.resolveException(request, response, null, exception);
        };
        AccessDeniedHandler accessDeniedHandler =
                (request, response, exception) -> exceptionResolver.resolveException(request, response, null, exception);

        return http
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(CREDENTIAL_ENDPOINTS).permitAll()
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .requestMatchers("/error").permitAll()
                        // On the management port only, which is not reachable from outside.
                        .requestMatchers(EndpointRequest.to("health", "prometheus")).permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter))
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .addFilterAfter(new OrganizationContextFilter(CREDENTIAL_ENDPOINTS),
                        BearerTokenAuthenticationFilter.class)
                .build();
    }

    /** Lets {@code @RequiresPermission} fill its permission into the {@code @PreAuthorize} expression. */
    @Bean
    static AnnotationTemplateExpressionDefaults annotationTemplateExpressionDefaults() {
        return new AnnotationTemplateExpressionDefaults();
    }

    @Bean
    JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            List<String> permissions = jwt.getClaimAsStringList(AccessTokenService.PERMISSIONS_CLAIM);
            Collection<GrantedAuthority> authorities = permissions == null ? List.of()
                    : permissions.stream().<GrantedAuthority>map(SimpleGrantedAuthority::new).toList();
            return authorities;
        });
        return converter;
    }

    @Bean
    JwtEncoder jwtEncoder(IdentityProperties properties) {
        return NimbusJwtEncoder.withSecretKey(signingKey(properties)).algorithm(MacAlgorithm.HS256).build();
    }

    /**
     * Checks the signature, the issuer, the expiry (against the application clock, no extra leeway) and that the
     * user id and organization claims are valid.
     */
    @Bean
    JwtDecoder jwtDecoder(IdentityProperties properties, Clock clock) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(signingKey(properties))
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        JwtTimestampValidator timestamps = new JwtTimestampValidator(Duration.ZERO);
        timestamps.setClock(clock);
        timestamps.setAllowEmptyExpiryClaim(false);
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                timestamps, new JwtIssuerValidator(properties.jwt().issuer()),
                JwtClaims.subjectIsUserId(), JwtClaims.organizationIsValid()));
        return decoder;
    }

    /** BCrypt today; the {@code {id}} prefix in stored hashes lets us move to a stronger algorithm later. */
    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    private static SecretKey signingKey(IdentityProperties properties) {
        byte[] key;
        try {
            key = Base64.getDecoder().decode(properties.jwt().secret().trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("workix.identity.jwt.secret must be Base64 encoded", e);
        }
        if (key.length < 32) {
            throw new IllegalStateException("workix.identity.jwt.secret must be at least 32 bytes (256 bits)");
        }
        return new SecretKeySpec(key, "HmacSHA256");
    }
}
