package com.example.busbooking.identity.internal.security;

import com.example.busbooking.identity.internal.application.IssuedToken;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.stereotype.Component;
import org.springframework.web.util.WebUtils;

@Component
public class AuthSessionCookies {
    private final boolean secure;
    private final String path;
    private final String refreshName;
    private final String csrfName;

    public AuthSessionCookies(@Value("${auth.session-cookie.secure:true}") boolean secure) {
        this.secure = secure;
        this.path = secure ? "/" : "/api/auth";
        String prefix = secure ? "__Host-" : "";
        this.refreshName = prefix + "busbooking-refresh";
        this.csrfName = prefix + "busbooking-csrf";
    }

    public String refreshName() { return refreshName; }
    public String csrfName() { return csrfName; }

    public CookieCsrfTokenRepository csrfRepository() {
        var repository = new CookieCsrfTokenRepository();
        repository.setCookieName(csrfName);
        repository.setCookieCustomizer(cookie -> cookie.path(path).secure(secure).sameSite("Strict"));
        return repository;
    }

    public String refreshToken(HttpServletRequest request) {
        Cookie cookie = WebUtils.getCookie(request, refreshName);
        return cookie == null ? null : cookie.getValue();
    }

    public ResponseCookie issueRefresh(IssuedToken token) {
        return refreshCookie(token.value(), token.expiresInSeconds());
    }

    public ResponseCookie clearRefresh() {
        return refreshCookie("", 0);
    }

    private ResponseCookie refreshCookie(String value, long maxAge) {
        return ResponseCookie.from(refreshName, value).httpOnly(true).secure(secure)
                .sameSite("Strict").path(path).maxAge(maxAge).build();
    }
}
