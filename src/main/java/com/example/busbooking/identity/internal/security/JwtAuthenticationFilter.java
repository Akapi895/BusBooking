package com.example.busbooking.identity.internal.security;

import com.example.busbooking.platform.api.RequestTiming;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.regex.Pattern;

// Built by SecurityConfig inside the security filter chain; not a bean, so the servlet container does not run it twice.
public final class JwtAuthenticationFilter extends OncePerRequestFilter {
    private static final Pattern BEARER_SCHEME = Pattern.compile("(?is)Bearer(?:\\s.*)?");
    private static final Pattern BEARER = Pattern.compile("Bearer ([^\\s]+)", Pattern.CASE_INSENSITIVE);
    private final JwtService jwt;
    private final CurrentUserLoader users;
    private final AuthenticationEntryPoint entryPoint;

    public JwtAuthenticationFilter(JwtService jwt, CurrentUserLoader users, AuthenticationEntryPoint entryPoint) {
        this.jwt = jwt;
        this.users = users;
        this.entryPoint = entryPoint;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        boolean ownsContext = false;
        try {
            var headers = Collections.list(request.getHeaders("Authorization"));
            if (headers.size() > 1) { throw new JwtAuthenticationException(); }
            if (!headers.isEmpty()) {
                String header = headers.getFirst();
                String candidate = header.stripLeading();
                if (BEARER_SCHEME.matcher(candidate).matches()) {
                    var bearer = BEARER.matcher(header);
                    if (!bearer.matches()) { throw new JwtAuthenticationException(); }
                    RequestTiming.phase("jwt");
                    var token = jwt.verify(bearer.group(1));
                    RequestTiming.phase("principal");
                    var principal = users.loadById(token.userId(), token.tokenVersion());
                    RequestTiming.phase("mvc");
                    if (SecurityContextHolder.getContext().getAuthentication() == null) {
                        var authorities = new ArrayList<SimpleGrantedAuthority>();
                        authorities.add(new SimpleGrantedAuthority("ROLE_" + principal.role().name()));
                        if (principal.isAdmin()) {
                            authorities.add(new SimpleGrantedAuthority(AuthenticatedPrincipal.ADMIN_WITH_2FA));
                        }
                        var authentication = UsernamePasswordAuthenticationToken.authenticated(principal, null, authorities);
                        authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                        var context = SecurityContextHolder.createEmptyContext();
                        context.setAuthentication(authentication);
                        SecurityContextHolder.setContext(context);
                        ownsContext = true;
                    }
                }
            }
        } catch (AuthenticationException invalid) {
            SecurityContextHolder.clearContext();
            entryPoint.commence(request, response, new JwtAuthenticationException());
            return;
        }
        // Downstream exceptions must not be mistaken for invalid tokens.
        try { chain.doFilter(request, response); }
        finally {
            if (ownsContext) { SecurityContextHolder.clearContext(); }
        }
    }
}
