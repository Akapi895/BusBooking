package com.example.busbooking.identity.internal.security;

import com.example.busbooking.platform.api.ApiErrorWriter;
import com.example.busbooking.platform.api.ApiExceptionBoundaryFilter;
import com.example.busbooking.identity.internal.security.ratelimit.AuthRateLimitFilter;
import com.example.busbooking.identity.internal.security.ratelimit.AuthRateLimitProperties;
import com.example.busbooking.identity.internal.security.ratelimit.AuthRateLimiter;
import com.example.busbooking.identity.internal.security.ratelimit.AuthRequestRateLimiter;
import com.example.busbooking.identity.internal.security.ratelimit.RedisAuthRateLimiter;
import com.example.busbooking.platform.api.RequestCorrelationFilter;
import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpHeaders;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.context.NullSecurityContextRepository;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.cors.*;
import org.springframework.web.filter.CorsFilter;
import java.time.Clock;
import java.util.*;

@Configuration
@EnableConfigurationProperties(AuthRateLimitProperties.class)
public class SecurityConfig {
    @Bean
    public AuthRateLimiter authRequestRateLimiter(AuthRateLimitProperties properties, Clock clock,
                                                  StringRedisTemplate redis) {
        return switch (properties.getBackend()) {
            case LOCAL -> new AuthRequestRateLimiter(properties, clock);
            case REDIS -> new RedisAuthRateLimiter(redis, properties);
        };
    }

    // Not created by the non-web migrate job (app.migrate-only), which has no HttpSecurity and serves no request.
    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    public SecurityFilterChain apiSecurity(HttpSecurity http, JwtService jwt, CurrentUserLoader users,
            ApiErrorWriter errors, AuthRateLimiter limiter, AuthSessionCookies sessionCookies,
            @Value("${springdoc.api-docs.enabled:false}") boolean docsEnabled,
            @Value("${auth.cors.allowed-origins:}") List<String> allowedOrigins) throws Exception {
        var entryPoint = new JsonAuthenticationEntryPoint(errors);
        var deniedHandler = new JsonAccessDeniedHandler(errors);
        var jwtFilter = new JwtAuthenticationFilter(jwt, users, entryPoint);
        var rateFilter = new AuthRateLimitFilter(limiter, errors);
        var boundary = new ApiExceptionBoundaryFilter(errors);
        var correlation = new RequestCorrelationFilter();
        var corsSource = new UrlBasedCorsConfigurationSource();
        var cors = new CorsConfiguration();
        var origins = allowedOrigins.stream().map(String::strip).filter(origin -> !origin.isEmpty()).toList();
        if (origins.stream().anyMatch(origin -> origin.contains("*"))) {
            throw new IllegalStateException("CORS origins must use explicit origins without wildcards");
        }
        cors.setAllowedOrigins(origins);
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key", RequestCorrelationFilter.HEADER));
        cors.setExposedHeaders(List.of("Retry-After", "Date", "X-Page", "X-Page-Size", "X-Total-Count",
                "X-Total-Pages", RequestCorrelationFilter.HEADER));
        cors.setAllowCredentials(false);
        // Browsers cache each preflight this long (Chromium caps it at 2 h); fewer OPTIONS round trips.
        cors.setMaxAge(7200L);
        corsSource.registerCorsConfiguration("/api/**", cors);
        var corsFilter = new CorsFilter(corsSource);
        corsFilter.setCorsProcessor(new JsonCorsProcessor(errors));

        var paths = PathPatternRequestMatcher.withDefaults();
        var refresh = paths.matcher(HttpMethod.POST, "/api/auth/refresh");
        var logoutRequest = paths.matcher(HttpMethod.POST, "/api/auth/logout");
        // A standalone Authorization header is explicit. Browsers must prove cookie requests with CSRF.
        http.csrf(csrf -> csrf.csrfTokenRepository(sessionCookies.csrfRepository())
                        .requireCsrfProtectionMatcher(request -> refresh.matches(request) || (logoutRequest.matches(request)
                                && (sessionCookies.refreshToken(request) != null
                                || request.getHeader(HttpHeaders.AUTHORIZATION) == null))))
                .cors(corsConfig -> corsConfig.disable())
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .logout(logout -> logout.disable())
                .requestCache(cache -> cache.disable())
                .headers(headers -> headers
                        .contentTypeOptions(c -> {})
                        .frameOptions(frame -> frame.deny())
                        .referrerPolicy(referrer -> referrer.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                        .permissionsPolicyHeader(policy -> policy.policy("geolocation=(), microphone=(), camera=(), payment=()")))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .securityContext(context -> context.requireExplicitSave(true)
                        .securityContextRepository(new NullSecurityContextRepository()))
                .exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(entryPoint).accessDeniedHandler(deniedHandler))
                .authorizeHttpRequests(access -> {
                    access.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll();
                    // Only the status-only readiness group is mirrored on the API port.
                    access.requestMatchers(EndpointRequest.toAnyEndpoint()).permitAll();
                    access.requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login",
                            "/api/auth/refresh", "/api/auth/logout", "/api/auth/verify-email", "/api/auth/resend-verification",
                            "/api/auth/forgot-password", "/api/auth/reset-password").permitAll();
                    access.requestMatchers(HttpMethod.GET, "/api/auth/csrf").permitAll();
                    access.requestMatchers(HttpMethod.GET, "/api/auth/me").hasAnyRole("USER", "ADMIN");
                    access.requestMatchers(HttpMethod.POST, "/api/auth/2fa/setup", "/api/auth/2fa/enable").hasRole("ADMIN");
                    access.requestMatchers(HttpMethod.GET, "/api/auth/2fa").hasRole("ADMIN");
                    access.requestMatchers(HttpMethod.GET, "/api/trips", "/api/trips/{id}").permitAll();
                    access.requestMatchers(HttpMethod.GET, "/readyz", "/api/locations").permitAll();
                    access.requestMatchers(HttpMethod.GET, "/api/users/me").hasAnyRole("USER", "ADMIN");
                    access.requestMatchers(HttpMethod.PUT, "/api/users/me").hasAnyRole("USER", "ADMIN");
                    access.requestMatchers(HttpMethod.PUT, "/api/users/me/password").hasAnyRole("USER", "ADMIN");
                    access.requestMatchers(HttpMethod.GET, "/api/users/me/bookings").hasRole("USER");
                    access.requestMatchers(HttpMethod.POST, "/api/bookings").hasRole("USER");
                    access.requestMatchers(HttpMethod.POST, "/api/bookings/{id}/confirm")
                            .hasAnyAuthority("ROLE_USER", AuthenticatedPrincipal.ADMIN_WITH_2FA);
                    access.requestMatchers(HttpMethod.GET, "/api/bookings/{id}")
                            .hasAnyAuthority("ROLE_USER", AuthenticatedPrincipal.ADMIN_WITH_2FA);
                    access.requestMatchers(HttpMethod.DELETE, "/api/bookings/{id}")
                            .hasAnyAuthority("ROLE_USER", AuthenticatedPrincipal.ADMIN_WITH_2FA);
                    access.requestMatchers("/api/admin/**").hasAuthority(AuthenticatedPrincipal.ADMIN_WITH_2FA);
                    if (docsEnabled) {
                        access.requestMatchers(HttpMethod.GET, "/swagger-ui/**", "/swagger-ui.html", "/v3/api-docs", "/v3/api-docs/**").permitAll();
                    }
                    access.anyRequest().denyAll();
                })
                .addFilterAt(corsFilter, CorsFilter.class)
                .addFilterBefore(correlation, CorsFilter.class)
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(rateFilter, JwtAuthenticationFilter.class)
                .addFilterBefore(boundary, AuthRateLimitFilter.class);
        return http.build();
    }
}
