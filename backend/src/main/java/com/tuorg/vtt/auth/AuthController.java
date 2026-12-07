package com.tuorg.vtt.auth;

import java.time.Duration;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.tuorg.vtt.auth.AuthDtos.LoginRequest;
import com.tuorg.vtt.auth.AuthDtos.RegisterRequest;
import com.tuorg.vtt.auth.AuthDtos.TokenResponse;
import com.tuorg.vtt.auth.AuthDtos.UserDto;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    static final String REFRESH_COOKIE = "refresh_token";
    static final String CSRF_COOKIE = "XSRF-TOKEN";
    static final String CSRF_HEADER = "X-XSRF-TOKEN";
    private static final String AUTH_PATH = "/api/v1/auth";

    private final AuthService auth;
    private final AuthProperties props;
    private final RateLimiter limiter;

    public AuthController(AuthService auth, AuthProperties props, RateLimiter limiter) {
        this.auth = auth;
        this.props = props;
        this.limiter = limiter;
    }

    @PostMapping("/register")
    public ResponseEntity<UserDto> register(@Valid @RequestBody RegisterRequest req, HttpServletRequest http) {
        limiter.check("register:" + http.getRemoteAddr(), 30, Duration.ofHours(1));
        return ResponseEntity.status(HttpStatus.CREATED).body(auth.register(req));
    }

    @PostMapping("/login")
    public ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest req, HttpServletRequest http) {
        limiter.check("login:" + http.getRemoteAddr(), 10, Duration.ofMinutes(5));
        var s = auth.login(req.identifier(), req.password(), http.getHeader(HttpHeaders.USER_AGENT), http.getRemoteAddr());
        return withCookies(s);
    }

    @PostMapping("/refresh")
    public ResponseEntity<TokenResponse> refresh(
            @CookieValue(name = REFRESH_COOKIE, required = false) String refresh,
            @CookieValue(name = CSRF_COOKIE, required = false) String csrfCookie,
            @RequestHeader(name = CSRF_HEADER, required = false) String csrfHeader,
            HttpServletRequest http) {
        requireCsrf(csrfCookie, csrfHeader);
        if (refresh == null || refresh.isBlank()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH", "Sesión no válida.");
        }
        limiter.check("refresh:" + AuthService.refreshKey(refresh), 60, Duration.ofHours(1));
        var s = auth.refresh(refresh, http.getHeader(HttpHeaders.USER_AGENT), http.getRemoteAddr());
        return withCookies(s);
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @CookieValue(name = REFRESH_COOKIE, required = false) String refresh,
            @CookieValue(name = CSRF_COOKIE, required = false) String csrfCookie,
            @RequestHeader(name = CSRF_HEADER, required = false) String csrfHeader) {
        requireCsrf(csrfCookie, csrfHeader);
        auth.logout(refresh);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookie(REFRESH_COOKIE, "", AUTH_PATH, true, Duration.ZERO).toString())
                .header(HttpHeaders.SET_COOKIE, cookie(CSRF_COOKIE, "", "/", false, Duration.ZERO).toString())
                .build();
    }

    /** Doble envío de cookie: el header debe coincidir con la cookie XSRF-TOKEN. */
    private static void requireCsrf(String cookie, String header) {
        if (cookie == null || header == null || cookie.isEmpty() || !AuthService.constantTimeEquals(cookie, header)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "CSRF_INVALID", "Token CSRF ausente o inválido.");
        }
    }

    private ResponseEntity<TokenResponse> withCookies(AuthService.Session s) {
        Duration ttl = Duration.ofDays(AuthService.REFRESH_DAYS);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie(REFRESH_COOKIE, s.refreshToken(), AUTH_PATH, true, ttl).toString())
                .header(HttpHeaders.SET_COOKIE, cookie(CSRF_COOKIE, s.csrfToken(), "/", false, ttl).toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(new TokenResponse(s.accessToken(), JwtService.ACCESS_TTL.toSeconds(), s.user()));
    }

    private ResponseCookie cookie(String name, String value, String path, boolean httpOnly, Duration maxAge) {
        return ResponseCookie.from(name, value)
                .httpOnly(httpOnly).secure(props.cookieSecure()).sameSite("Lax")
                .path(path).maxAge(maxAge).build();
    }
}
