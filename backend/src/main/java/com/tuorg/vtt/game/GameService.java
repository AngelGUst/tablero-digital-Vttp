package com.tuorg.vtt.game;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.tuorg.vtt.auth.ApiException;
import com.tuorg.vtt.game.GameDtos.GameDto;
import com.tuorg.vtt.game.GameDtos.GameSummary;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Service
public class GameService {

    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // sin 0/O/1/I
    private static final int CODE_LENGTH = 10;
    private static final int MAX_SETTINGS_BYTES = 4096;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcClient jdbc;
    private final JsonMapper json;

    private final com.tuorg.vtt.scene.SceneService scenes;

    public GameService(JdbcClient jdbc, JsonMapper json, com.tuorg.vtt.scene.SceneService scenes) {
        this.jdbc = jdbc;
        this.json = json;
        this.scenes = scenes;
    }

    @Transactional
    public GameDto create(UUID userId, String name) {
        UUID id = null;
        for (int attempt = 0; attempt < 5 && id == null; attempt++) {
            try {
                id = jdbc.sql("""
                        INSERT INTO vtt.games (name, master_id, invite_code)
                        VALUES (:n, :m, :c) RETURNING id
                        """).param("n", name.trim()).param("m", userId).param("c", newCode())
                        .query(UUID.class).single();
            } catch (DuplicateKeyException collision) {
                // código repetido (muy improbable): se reintenta con otro
            }
        }
        if (id == null) throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "No se pudo crear la partida.");
        jdbc.sql("INSERT INTO vtt.members (game_id, user_id, role) VALUES (:g, :u, 'master')")
                .param("g", id).param("u", userId).update();
        scenes.ensureActiveScene(id, userId);
        return get(id, userId);
    }

    public List<GameSummary> list(UUID userId) {
        return jdbc.sql("""
                SELECT g.id, g.name, m.role, g.created_at
                FROM vtt.members m JOIN vtt.games g ON g.id = m.game_id
                WHERE m.user_id = :u ORDER BY g.created_at DESC
                """).param("u", userId)
                .query((rs, n) -> new GameSummary(rs.getObject("id", UUID.class), rs.getString("name"),
                        rs.getString("role"), rs.getTimestamp("created_at").toInstant()))
                .list();
    }

    /** Devuelve la partida si el usuario es miembro; para cualquier otro caso, 404 (no se revela su existencia). */
    public GameDto get(UUID gameId, UUID userId) {
        return jdbc.sql("""
                SELECT g.id, g.name, g.system, g.settings::text AS settings, g.invite_code, g.invite_expires_at,
                       g.created_at, m.role
                FROM vtt.games g JOIN vtt.members m ON m.game_id = g.id AND m.user_id = :u
                WHERE g.id = :g
                """).param("g", gameId).param("u", userId)
                .query((rs, n) -> new GameDto(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("role"),
                        rs.getString("system"), parseSettings(rs.getString("settings")), rs.getString("invite_code"),
                        instant(rs.getTimestamp("invite_expires_at")), rs.getTimestamp("created_at").toInstant()))
                .optional().orElseThrow(GameService::notFound);
    }

    @Transactional
    public GameDto update(UUID gameId, UUID userId, String name, Map<String, Object> settings) {
        requireMaster(gameId, userId);
        if (name != null) {
            jdbc.sql("UPDATE vtt.games SET name = :n WHERE id = :g").param("n", name.trim()).param("g", gameId).update();
        }
        if (settings != null) {
            String text = json.writeValueAsString(settings);
            if (text.getBytes().length > MAX_SETTINGS_BYTES) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Los ajustes son demasiado grandes.");
            }
            jdbc.sql("UPDATE vtt.games SET settings = CAST(:s AS jsonb) WHERE id = :g").param("s", text).param("g", gameId).update();
        }
        return get(gameId, userId);
    }

    @Transactional
    public void delete(UUID gameId, UUID userId) {
        requireMaster(gameId, userId);
        jdbc.sql("DELETE FROM vtt.games WHERE id = :g").param("g", gameId).update();
    }

    @Transactional
    public GameDto join(UUID userId, String inviteCode, String role) {
        record Row(UUID id, boolean expired) {}
        Row g = jdbc.sql("SELECT id, (invite_expires_at IS NOT NULL AND invite_expires_at < now()) AS expired "
                        + "FROM vtt.games WHERE invite_code = :c")
                .param("c", inviteCode.trim().toUpperCase())
                .query((rs, n) -> new Row(rs.getObject("id", UUID.class), rs.getBoolean("expired")))
                .optional()
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "INVITE_INVALID", "El código de invitación no es válido."));
        if (g.expired()) throw new ApiException(HttpStatus.CONFLICT, "INVITE_EXPIRED", "El código de invitación ha caducado.");
        // Idempotente: si ya es miembro conserva su rol y no se duplica.
        jdbc.sql("INSERT INTO vtt.members (game_id, user_id, role) VALUES (:g, :u, :r) ON CONFLICT (game_id, user_id) DO NOTHING")
                .param("g", g.id()).param("u", userId).param("r", role == null ? "player" : role).update();
        return get(g.id(), userId);
    }

    @Transactional
    public GameDto rotateInvite(UUID gameId, UUID userId) {
        requireMaster(gameId, userId);
        jdbc.sql("UPDATE vtt.games SET invite_code = :c, invite_expires_at = NULL WHERE id = :g")
                .param("c", newCode()).param("g", gameId).update();
        return get(gameId, userId);
    }

    @Transactional
    public void leave(UUID gameId, UUID userId) {
        String role = roleOf(gameId, userId);
        if ("master".equals(role)) {
            throw new ApiException(HttpStatus.CONFLICT, "MASTER_CANNOT_LEAVE", "El máster no puede abandonar la partida; bórrala o transfiérela.");
        }
        jdbc.sql("DELETE FROM vtt.members WHERE game_id = :g AND user_id = :u").param("g", gameId).param("u", userId).update();
    }

    /** Rol del usuario en la partida, o 404 si no es miembro. */
    public String roleOf(UUID gameId, UUID userId) {
        return jdbc.sql("SELECT role FROM vtt.members WHERE game_id = :g AND user_id = :u")
                .param("g", gameId).param("u", userId).query(String.class).optional().orElseThrow(GameService::notFound);
    }

    private void requireMaster(UUID gameId, UUID userId) {
        if (!"master".equals(roleOf(gameId, userId))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Solo el máster puede hacer esto.");
        }
    }

    private Map<String, Object> parseSettings(String text) {
        return json.readValue(text, new TypeReference<Map<String, Object>>() {});
    }

    private static java.time.Instant instant(Timestamp t) { return t == null ? null : t.toInstant(); }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No encontrado.");
    }

    private static String newCode() {
        StringBuilder sb = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) sb.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        return sb.toString();
    }
}
