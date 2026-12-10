package com.tuorg.vtt.token;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.tuorg.vtt.auth.ApiException;
import com.tuorg.vtt.auth.RateLimiter;
import com.tuorg.vtt.game.GameService;
import com.tuorg.vtt.scene.SceneService;
import com.tuorg.vtt.token.TokenDtos.CreateTokenRequest;
import com.tuorg.vtt.token.TokenDtos.MoveRequest;
import com.tuorg.vtt.token.TokenDtos.TokenDto;
import com.tuorg.vtt.ws.GameEvents;
import com.tuorg.vtt.ws.WsException;

/**
 * Tokens. Los movimientos intermedios viven en memoria (versión incrementada, difundidos de inmediato) y se
 * persisten al soltar ({@code moveEnd}), cada 2 s en bloque y antes de cada snapshot. La condición
 * {@code WHERE version < :v} evita que una escritura vieja pise una más nueva.
 */
@Service
public class TokenService {

    private static final class State {
        UUID id, gameId, sceneId, ownerId, actorId, actorOwnerId;
        boolean locked, visible;
        double x, y, rotation;
        long version;
        boolean dirty;
    }

    private final JdbcClient jdbc;
    private final GameService games;
    private final SceneService scenes;
    private final GameEvents events;
    private final RateLimiter limiter;
    private final com.tuorg.vtt.initiative.InitiativeService initiative;
    private final ConcurrentHashMap<UUID, State> cache = new ConcurrentHashMap<>();

    public TokenService(JdbcClient jdbc, GameService games, SceneService scenes, GameEvents events, RateLimiter limiter,
                        com.tuorg.vtt.initiative.InitiativeService initiative) {
        this.initiative = initiative;
        this.jdbc = jdbc;
        this.games = games;
        this.scenes = scenes;
        this.events = events;
        this.limiter = limiter;
    }

    // ---------- REST: crear ----------

    @Transactional
    public TokenDto create(UUID gameId, UUID userId, CreateTokenRequest req) {
        if (!"master".equals(games.roleOf(gameId, userId))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Solo el máster puede crear tokens.");
        }
        if (req.ownerId() != null) {
            try { games.roleOf(gameId, req.ownerId()); }
            catch (ApiException ex) { throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "El dueño no es miembro de la partida."); }
        }
        UUID sceneId = scenes.ensureActiveScene(gameId, userId);
        boolean visible = req.visible() == null || req.visible();
        TokenDto t = jdbc.sql("""
                INSERT INTO vtt.tokens (scene_id, name, x, y, color, visible, owner_id)
                VALUES (:s, :n, :x, :y, :c, :v, :o)
                RETURNING id, scene_id, actor_id, name, image_key, x, y, width, height, rotation, color, visible, locked,
                          z_index, version, layer, owner_id, updated_at, conditions
                """).param("s", sceneId).param("n", req.name().trim())
                .param("x", req.x() == null ? 0 : req.x()).param("y", req.y() == null ? 0 : req.y())
                .param("c", req.color()).param("v", visible).param("o", req.ownerId())
                .query((rs, n) -> map(rs)).single();
        events.publishAfterCommit(gameId, visible ? "tokens" : "dm", "TOKEN_CREATED", sceneId, userId.toString(),
                t.version(), Map.of("token", t));
        return t;
    }

    /** Token de la escena activa ya vinculado a una ficha y con tamaño (criaturas del bestiario). Solo máster. */
    @Transactional
    public TokenDto createLinked(UUID gameId, UUID userId, String name, double x, double y, double size, UUID actorId, boolean visible) {
        if (!"master".equals(games.roleOf(gameId, userId))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Solo el máster puede crear tokens.");
        }
        UUID sceneId = scenes.ensureActiveScene(gameId, userId);
        TokenDto t = jdbc.sql("""
                INSERT INTO vtt.tokens (scene_id, actor_id, name, x, y, width, height, visible)
                VALUES (:s, :a, :n, :x, :y, :w, :w, :v)
                RETURNING id, scene_id, actor_id, name, image_key, x, y, width, height, rotation, color, visible, locked,
                          z_index, version, layer, owner_id, updated_at, conditions
                """).param("s", sceneId).param("a", actorId).param("n", name).param("x", x).param("y", y)
                .param("w", size).param("v", visible)
                .query((rs, n) -> map(rs)).single();
        events.publishAfterCommit(gameId, visible ? "tokens" : "dm", "TOKEN_CREATED", sceneId, userId.toString(),
                t.version(), Map.of("token", t));
        return t;
    }

    // ---------- REST: editar y borrar ----------

    @Transactional
    public TokenDto update(UUID tokenId, UUID userId, TokenDtos.UpdateTokenRequest req) {
        UUID gameId = gameOfToken(tokenId, userId);
        return events.withLock(gameId, () -> {
            flush(gameId); // la posición del evento debe ser la última
            TokenDto before = read(tokenId);
            if (req.ownerId() != null) {
                String r;
                try { r = games.roleOf(gameId, req.ownerId()); }
                catch (ApiException ex) { throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "El dueño no es miembro de la partida."); }
                if ("spectator".equals(r)) throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Un espectador no puede ser dueño de un token.");
            }
            if (req.name() != null) col(tokenId, "name", req.name().trim());
            if (req.color() != null) col(tokenId, "color", req.color());
            if (req.visible() != null) col(tokenId, "visible", req.visible());
            if (req.locked() != null) col(tokenId, "locked", req.locked());
            if (req.actorId() != null) {
                if (jdbc.sql("SELECT count(*) FROM vtt.actors WHERE id = :a AND game_id = :g").param("a", req.actorId())
                        .param("g", gameId).query(Long.class).single() == 0) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "La ficha no existe en esta partida.");
                }
                col(tokenId, "actor_id", req.actorId());
            } else if (Boolean.TRUE.equals(req.clearActor())) col(tokenId, "actor_id", null);
            if (req.width() != null) col(tokenId, "width", req.width());
            if (req.height() != null) col(tokenId, "height", req.height());
            if (req.imageKey() != null) {
                // Solo imágenes subidas a esta partida (permissions.md §8: nada de assets de otra partida).
                if (jdbc.sql("SELECT count(*) FROM vtt.assets WHERE object_key = :k AND game_id = :g AND kind IN ('token', 'map')")
                        .param("k", req.imageKey()).param("g", gameId).query(Long.class).single() == 0) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "La imagen no pertenece a esta partida.");
                }
                col(tokenId, "image_key", req.imageKey());
            } else if (Boolean.TRUE.equals(req.clearImage())) col(tokenId, "image_key", null);
            if (req.conditions() != null) {
                List<String> conds = req.conditions().stream().distinct().sorted().toList();
                if (!TokenDtos.CONDITIONS.containsAll(conds)) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Condición desconocida.");
                }
                jdbc.sql("UPDATE vtt.tokens SET conditions = :c WHERE id = :t")
                        .param("c", conds.toArray(String[]::new)).param("t", tokenId).update();
            }
            if (req.ownerId() != null) col(tokenId, "owner_id", req.ownerId());
            else if (Boolean.TRUE.equals(req.clearOwner())) col(tokenId, "owner_id", null);
            jdbc.sql("UPDATE vtt.tokens SET version = version + 1 WHERE id = :t").param("t", tokenId).update();
            TokenDto after = read(tokenId);
            State s = cache.get(tokenId);
            if (s != null) {
                s.ownerId = after.ownerId(); s.locked = after.locked(); s.visible = after.visible();
                s.actorId = after.actorId();
                s.version = after.version();
                s.actorOwnerId = after.actorId() == null ? null : jdbc.sql("SELECT owner_id FROM vtt.actors WHERE id = :a")
                        .param("a", after.actorId()).query((rs, n) -> rs.getObject("owner_id", UUID.class)).list().getFirst();
            }

            if (before.visible() != after.visible()) initiative.republishIfTokenListed(gameId, tokenId, userId);
            String by = userId.toString();
            UUID scene = after.sceneId();
            if (before.visible() && !after.visible()) { // visible -> oculto (§7.6)
                events.publishAfterCommit(gameId, "tokens", "TOKEN_DELETED", scene, by, null, Map.of("tokenId", tokenId));
                events.publishAfterCommit(gameId, "dm", "TOKEN_CREATED", scene, by, after.version(), Map.of("token", after));
            } else if (!before.visible() && after.visible()) { // oculto -> visible
                events.publishAfterCommit(gameId, "tokens", "TOKEN_CREATED", scene, by, after.version(), Map.of("token", after));
                events.publishAfterCommit(gameId, "dm", "TOKEN_DELETED", scene, by, null, Map.of("tokenId", tokenId));
            } else {
                events.publishAfterCommit(gameId, after.visible() ? "tokens" : "dm", "TOKEN_UPDATED", scene, by,
                        after.version(), Map.of("token", after));
            }
            return after;
        });
    }

    @Transactional
    public void delete(UUID tokenId, UUID userId) {
        UUID gameId = gameOfToken(tokenId, userId);
        events.withLock(gameId, () -> {
            TokenDto t = read(tokenId);
            initiative.removeForToken(gameId, tokenId, userId); // antes del DELETE: la FK pondría token_id a NULL
            jdbc.sql("DELETE FROM vtt.tokens WHERE id = :t").param("t", tokenId).update();
            cache.remove(tokenId);
            events.publishAfterCommit(gameId, t.visible() ? "tokens" : "dm", "TOKEN_DELETED", t.sceneId(), userId.toString(),
                    null, Map.of("tokenId", tokenId));
            return null;
        });
    }

    /** El token tal y como está ahora (con los movimientos pendientes ya guardados). Solo máster. */
    public TokenDto currentForMaster(UUID tokenId, UUID userId) {
        UUID gameId = gameOfToken(tokenId, userId);
        flush(gameId);
        return read(tokenId);
    }

    /** Nombres de los tokens de una escena (para numerar duplicados). */
    public List<String> namesInScene(UUID sceneId) {
        return jdbc.sql("SELECT name FROM vtt.tokens WHERE scene_id = :s").param("s", sceneId).query(String.class).list();
    }

    /** Inserta una copia del token a su derecha, con otro nombre y ficha, y la difunde. Solo máster. */
    @Transactional
    public TokenDto insertCopy(UUID tokenId, String name, UUID actorId, UUID userId) {
        UUID gameId = gameOfToken(tokenId, userId);
        TokenDto t = jdbc.sql("""
                INSERT INTO vtt.tokens (scene_id, actor_id, name, image_key, x, y, width, height, rotation, color, visible,
                                        locked, z_index, layer, owner_id, conditions)
                SELECT scene_id, :a, :n, image_key, x + width, y, width, height, rotation, color, visible,
                       locked, z_index, layer, owner_id, conditions
                FROM vtt.tokens WHERE id = :t
                RETURNING id, scene_id, actor_id, name, image_key, x, y, width, height, rotation, color, visible, locked,
                          z_index, version, layer, owner_id, updated_at, conditions
                """).param("a", actorId).param("n", name).param("t", tokenId).query((rs, n) -> map(rs)).single();
        events.publishAfterCommit(gameId, t.visible() ? "tokens" : "dm", "TOKEN_CREATED", t.sceneId(), userId.toString(),
                t.version(), Map.of("token", t));
        return t;
    }

    /** Una ficha cambió de dueño o se borró: se actualiza el permiso de movimiento de sus tokens en caché. */
    public void actorChanged(UUID actorId, UUID newOwnerId, boolean deleted) {
        cache.values().stream().filter(s -> actorId.equals(s.actorId)).forEach(s -> {
            s.actorOwnerId = deleted ? null : newOwnerId;
            if (deleted) s.actorId = null;
        });
    }

    /** Emite TOKEN_UPDATED con el estado actual (por el canal que corresponde a su visibilidad). */
    public void republishUpdated(UUID gameId, UUID tokenId, UUID userId) {
        TokenDto t = read(tokenId);
        events.publishAfterCommit(gameId, t.visible() ? "tokens" : "dm", "TOKEN_UPDATED", t.sceneId(), userId.toString(),
                t.version(), Map.of("token", t));
    }

    /** Partida del token, exigiendo ser su máster (un no miembro recibe 404). */
    private UUID gameOfToken(UUID tokenId, UUID userId) {
        UUID gameId = jdbc.sql("SELECT s.game_id FROM vtt.tokens t JOIN vtt.scenes s ON s.id = t.scene_id WHERE t.id = :t")
                .param("t", tokenId).query(UUID.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No encontrado."));
        String role = games.roleOf(gameId, userId);
        if (!"master".equals(role)) throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Solo el máster puede editar tokens.");
        return gameId;
    }

    private TokenDto read(UUID tokenId) {
        return jdbc.sql("""
                SELECT id, scene_id, actor_id, name, image_key, x, y, width, height, rotation, color, visible, locked,
                       z_index, version, layer, owner_id, updated_at, conditions
                FROM vtt.tokens WHERE id = :t
                """).param("t", tokenId).query((rs, n) -> map(rs)).single();
    }

    private void col(UUID tokenId, String column, Object value) {
        jdbc.sql("UPDATE vtt.tokens SET " + column + " = :v WHERE id = :t").param("v", value).param("t", tokenId).update();
    }

    // ---------- WebSocket: mover ----------

    public void move(UUID gameId, UUID userId, MoveRequest req, boolean end) {
        String expectedType = end ? "TOKEN_MOVE_END_REQUEST" : "TOKEN_MOVE_REQUEST";
        if (!expectedType.equals(req.type())) throw new WsException("UNKNOWN_REQUEST_TYPE", "Tipo de petición no permitido.");
        if (!Integer.valueOf(1).equals(req.protocolVersion()) || req.tokenId() == null || req.sceneId() == null
                || req.x() == null || req.y() == null) {
            throw new WsException("INVALID_PAYLOAD", "Petición incompleta o con versión de protocolo distinta.");
        }
        if (req.gameId() != null && !req.gameId().equals(gameId)) throw new WsException("INVALID_PAYLOAD", "gameId no coincide con el destino.");
        double rot = req.rotation() == null ? 0 : req.rotation();
        if (!finite(req.x()) || !finite(req.y()) || !Double.isFinite(rot)
                || Math.abs(req.x()) > 1_000_000 || Math.abs(req.y()) > 1_000_000) {
            throw new WsException("INVALID_COORDINATES", "Coordenadas no válidas.");
        }
        try {
            limiter.check((end ? "moveEnd:" : "move:") + userId, end ? 10 : 30, Duration.ofSeconds(1));
        } catch (ApiException ex) {
            throw new WsException("RATE_LIMITED", "Demasiados movimientos.", true, 1000L);
        }
        String role;
        try { role = games.roleOf(gameId, userId); }
        catch (ApiException ex) { throw new WsException("NOT_MEMBER", "No perteneces a esta partida."); }
        boolean master = "master".equals(role);

        UUID active = jdbc.sql("SELECT active_scene_id FROM vtt.games WHERE id = :g").param("g", gameId)
                .query((rs, n) -> rs.getObject("active_scene_id", UUID.class)).list().stream().findFirst().orElse(null);
        if (active == null || !active.equals(req.sceneId())) throw new WsException("SCENE_NOT_ACTIVE", "La escena no está activa.");

        events.withLock(gameId, () -> {
            State s = load(gameId, req.tokenId());
            if (s == null || !s.sceneId.equals(req.sceneId()) || (!s.visible && !master)) {
                throw new WsException("TOKEN_NOT_FOUND", "Token no encontrado.");
            }
            if (!master) {
                // Propio = dueño del token o dueño de la ficha vinculada (plan §7).
                if (!userId.equals(s.ownerId) && !userId.equals(s.actorOwnerId)) throw new WsException("NOT_OWNER", "El token no es tuyo.");
                if (s.locked) throw new WsException("TOKEN_LOCKED", "El token está bloqueado por el máster.");
            }
            s.x = req.x();
            s.y = req.y();
            s.rotation = ((rot % 360) + 360) % 360;
            s.version++;
            s.dirty = true;
            if (end) persist(s);
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("tokenId", s.id.toString());
            payload.put("x", s.x);
            payload.put("y", s.y);
            payload.put("rotation", s.rotation);
            events.publish(gameId, s.visible ? "tokens" : "dm", end ? "TOKEN_MOVE_END" : "TOKEN_MOVED",
                    s.sceneId, userId.toString(), s.version, payload);
            return null;
        });
    }

    // ---------- Persistencia ----------

    /** Vacía los movimientos pendientes de una partida (hay que llamarlo con el lock de la partida tomado). */
    public void flush(UUID gameId) {
        events.withLock(gameId, () -> {
            cache.values().stream().filter(s -> s.dirty && s.gameId.equals(gameId)).forEach(this::persist);
            return null;
        });
    }

    @Scheduled(fixedDelay = 2000)
    void flushAll() {
        cache.values().stream().filter(s -> s.dirty).map(s -> s.gameId).distinct().forEach(this::flush);
    }

    private void persist(State s) {
        jdbc.sql("UPDATE vtt.tokens SET x = :x, y = :y, rotation = :r, version = :v, updated_at = now() "
                        + "WHERE id = :id AND version < :v")
                .param("x", s.x).param("y", s.y).param("r", s.rotation).param("v", s.version).param("id", s.id).update();
        s.dirty = false;
    }

    private State load(UUID gameId, UUID tokenId) {
        State cached = cache.get(tokenId);
        if (cached != null) return cached.gameId.equals(gameId) ? cached : null;
        State s = jdbc.sql("""
                SELECT t.id, s.game_id, t.scene_id, t.owner_id, t.actor_id, a.owner_id AS actor_owner,
                       t.locked, t.visible, t.x, t.y, t.rotation, t.version
                FROM vtt.tokens t JOIN vtt.scenes s ON s.id = t.scene_id
                LEFT JOIN vtt.actors a ON a.id = t.actor_id
                WHERE t.id = :t AND s.game_id = :g
                """).param("t", tokenId).param("g", gameId)
                .query((rs, n) -> {
                    State st = new State();
                    st.id = rs.getObject("id", UUID.class);
                    st.gameId = rs.getObject("game_id", UUID.class);
                    st.sceneId = rs.getObject("scene_id", UUID.class);
                    st.ownerId = rs.getObject("owner_id", UUID.class);
                    st.actorId = rs.getObject("actor_id", UUID.class);
                    st.actorOwnerId = rs.getObject("actor_owner", UUID.class);
                    st.locked = rs.getBoolean("locked");
                    st.visible = rs.getBoolean("visible");
                    st.x = rs.getDouble("x");
                    st.y = rs.getDouble("y");
                    st.rotation = rs.getDouble("rotation");
                    st.version = rs.getLong("version");
                    return st;
                }).optional().orElse(null);
        if (s != null) cache.put(tokenId, s);
        return s;
    }

    /** Tokens de una escena tal y como están en BD (el llamador debe haber hecho flush antes). */
    public List<TokenDto> listForScene(UUID sceneId, boolean includeHidden) {
        return new ArrayList<>(jdbc.sql("""
                SELECT id, scene_id, actor_id, name, image_key, x, y, width, height, rotation, color, visible, locked,
                       z_index, version, layer, owner_id, updated_at, conditions
                FROM vtt.tokens WHERE scene_id = :s AND (visible OR :all) ORDER BY z_index, created_at
                """).param("s", sceneId).param("all", includeHidden).query((rs, n) -> map(rs)).list());
    }

    /** Olvida los tokens de una escena borrada (la BD los eliminó en cascada). */
    public void evictScene(UUID sceneId) {
        cache.values().removeIf(s -> s.sceneId.equals(sceneId));
    }

    private static boolean finite(Double d) { return d != null && Double.isFinite(d); }

    private static TokenDto map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new TokenDto(rs.getObject("id", UUID.class), rs.getObject("scene_id", UUID.class),
                rs.getObject("actor_id", UUID.class), rs.getString("name"), rs.getString("image_key"),
                rs.getDouble("x"), rs.getDouble("y"), rs.getDouble("width"), rs.getDouble("height"),
                rs.getDouble("rotation"), rs.getString("color"), rs.getBoolean("visible"), rs.getBoolean("locked"),
                rs.getInt("z_index"), rs.getLong("version"), rs.getString("layer"), rs.getObject("owner_id", UUID.class),
                rs.getTimestamp("updated_at").toInstant(), List.of((String[]) rs.getArray("conditions").getArray()));
    }
}
