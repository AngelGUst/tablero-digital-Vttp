package com.tuorg.vtt.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.tuorg.vtt.auth.AuthDtos.RegisterRequest;
import com.tuorg.vtt.auth.AuthDtos.UserDto;

@Service
public class AuthService {

    static final int REFRESH_DAYS = 7;
    private static final SecureRandom RANDOM = new SecureRandom();

    /** Resultado de iniciar o rotar una sesión. {@code refreshToken} y {@code csrfToken} van en cookies. */
    public record Session(String accessToken, String refreshToken, String csrfToken, UserDto user) {}

    private final JdbcClient jdbc;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final AuthProperties props;
    private final String dummyHash;

    public AuthService(JdbcClient jdbc, PasswordEncoder encoder, JwtService jwt, AuthProperties props) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.jwt = jwt;
        this.props = props;
        this.dummyHash = encoder.encode("dummy-password-for-timing");
    }

    @Transactional
    public UserDto register(RegisterRequest req) {
        if (props.inviteOnly()) {
            String expected = props.registrationInviteCode();
            if (expected == null || expected.isBlank() || req.inviteCode() == null
                    || !constantTimeEquals(expected, req.inviteCode())) {
                throw new ApiException(HttpStatus.FORBIDDEN, "INVITE_REQUIRED", "El registro requiere un código de invitación válido.");
            }
        }
        try {
            UUID id = jdbc.sql("""
                    INSERT INTO vtt.users (username, email, password_hash, display_name)
                    VALUES (:u, :e, :p, :d) RETURNING id
                    """)
                    .param("u", req.username())
                    .param("e", req.email())
                    .param("p", encoder.encode(req.password()))
                    .param("d", req.displayName() == null || req.displayName().isBlank() ? req.username() : req.displayName())
                    .query(UUID.class).single();
            return findUser(id).orElseThrow();
        } catch (DuplicateKeyException ex) {
            throw new ApiException(HttpStatus.CONFLICT, "ACCOUNT_EXISTS", "El usuario o el correo ya están registrados.");
        }
    }

    @Transactional
    public Session login(String identifier, String password, String userAgent, String ip) {
        record Row(UUID id, String hash) {}
        Optional<Row> row = jdbc.sql("SELECT id, password_hash FROM vtt.users WHERE username = :i OR email = :i")
                .param("i", identifier)
                .query((rs, n) -> new Row(rs.getObject("id", UUID.class), rs.getString("password_hash")))
                .optional();
        // Se verifica siempre un hash para que el tiempo no delate si el usuario existe.
        boolean ok = encoder.matches(password, row.map(Row::hash).orElse(dummyHash)) && row.isPresent();
        if (!ok) throw invalidCredentials();
        UserDto user = findUser(row.get().id()).orElseThrow();
        jdbc.sql("UPDATE vtt.users SET last_seen_at = now() WHERE id = :id").param("id", user.id()).update();
        return newSession(user, UUID.randomUUID(), userAgent, ip);
    }

    @Transactional(noRollbackFor = ApiException.class)
    public Session refresh(String rawToken, String userAgent, String ip) {
        record Row(UUID id, UUID userId, UUID familyId, boolean revoked, boolean expired) {}
        Row row = jdbc.sql("""
                SELECT id, user_id, family_id, revoked_at IS NOT NULL AS revoked, expires_at < now() AS expired
                FROM vtt.refresh_tokens WHERE token_hash = :h
                """)
                .param("h", hash(rawToken))
                .query((rs, n) -> new Row(rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class),
                        rs.getObject("family_id", UUID.class), rs.getBoolean("revoked"), rs.getBoolean("expired")))
                .optional()
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH", "Sesión no válida."));
        if (row.revoked()) {
            // Reutilización de un token ya rotado: posible robo, se invalida toda la familia.
            revokeFamily(row.familyId());
            throw new ApiException(HttpStatus.UNAUTHORIZED, "REFRESH_REUSED", "Sesión no válida.");
        }
        if (row.expired()) throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH", "Sesión caducada.");
        int rotated = jdbc.sql("UPDATE vtt.refresh_tokens SET revoked_at = now() WHERE id = :id AND revoked_at IS NULL")
                .param("id", row.id()).update();
        if (rotated != 1) {
            revokeFamily(row.familyId());
            throw new ApiException(HttpStatus.UNAUTHORIZED, "REFRESH_REUSED", "Sesión no válida.");
        }
        UserDto user = findUser(row.userId())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH", "Sesión no válida."));
        return newSession(user, row.familyId(), userAgent, ip);
    }

    @Transactional
    public void logout(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) return;
        jdbc.sql("SELECT family_id FROM vtt.refresh_tokens WHERE token_hash = :h")
                .param("h", hash(rawToken)).query(UUID.class).optional()
                .ifPresent(this::revokeFamily);
    }

    public Optional<UserDto> findUser(UUID id) {
        return jdbc.sql("SELECT id, username, email, display_name FROM vtt.users WHERE id = :id")
                .param("id", id)
                .query((rs, n) -> new UserDto(rs.getObject("id", UUID.class), rs.getString("username"),
                        rs.getString("email"), rs.getString("display_name")))
                .optional();
    }

    public static String refreshKey(String rawToken) {
        return Base64.getEncoder().encodeToString(hash(rawToken));
    }

    private Session newSession(UserDto user, UUID familyId, String userAgent, String ip) {
        String raw = randomToken();
        jdbc.sql("""
                INSERT INTO vtt.refresh_tokens (user_id, family_id, token_hash, expires_at, user_agent, ip)
                VALUES (:u, :f, :h, now() + make_interval(days => :d), :ua, CAST(:ip AS inet))
                """)
                .param("u", user.id()).param("f", familyId).param("h", hash(raw))
                .param("d", REFRESH_DAYS)
                .param("ua", userAgent == null ? null : userAgent.substring(0, Math.min(userAgent.length(), 500)))
                .param("ip", ip)
                .update();
        return new Session(jwt.issue(user.id(), user.username()), raw, randomToken(), user);
    }

    private void revokeFamily(UUID familyId) {
        jdbc.sql("UPDATE vtt.refresh_tokens SET revoked_at = now() WHERE family_id = :f AND revoked_at IS NULL")
                .param("f", familyId).update();
    }

    private static ApiException invalidCredentials() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Usuario o contraseña incorrectos.");
    }

    private static String randomToken() {
        byte[] b = new byte[32];
        RANDOM.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    static byte[] hash(String raw) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}
