package com.tuorg.vtt.dice;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import com.tuorg.vtt.auth.ApiException;
import com.tuorg.vtt.auth.RateLimiter;
import com.tuorg.vtt.dice.DiceDtos.RollDto;
import com.tuorg.vtt.dice.DiceDtos.RollRequest;
import com.tuorg.vtt.game.GameService;
import com.tuorg.vtt.ws.GameEvents;
import com.tuorg.vtt.ws.WsException;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Tiradas hechas SIEMPRE en el servidor (el cliente no puede falsearlas). contracts.md §6.3, §10. */
@Service
public class DiceService {

    private static final Set<String> VISIBILITIES = Set.of("public", "private", "gm");
    private static final Set<String> MODES = Set.of("advantage", "disadvantage");

    private final JdbcClient jdbc;
    private final GameService games;
    private final GameEvents events;
    private final RateLimiter limiter;
    private final JsonMapper json;

    public DiceService(JdbcClient jdbc, GameService games, GameEvents events, RateLimiter limiter, JsonMapper json) {
        this.jdbc = jdbc;
        this.games = games;
        this.events = events;
        this.limiter = limiter;
        this.json = json;
    }

    public void roll(UUID gameId, UUID userId, RollRequest req) {
        if (!"DICE_ROLL_REQUEST".equals(req.type())) throw new WsException("UNKNOWN_REQUEST_TYPE", "Tipo de petición no permitido.");
        if (!Integer.valueOf(1).equals(req.protocolVersion())) throw new WsException("INVALID_PAYLOAD", "Versión de protocolo no soportada.");
        if (req.gameId() != null && !req.gameId().equals(gameId)) throw new WsException("INVALID_PAYLOAD", "gameId no coincide con el destino.");
        String role;
        try { role = games.roleOf(gameId, userId); }
        catch (ApiException ex) { throw new WsException("NOT_MEMBER", "No perteneces a esta partida."); }

        try {
            limiter.check("dice:" + userId, 10, Duration.ofSeconds(10));
        } catch (ApiException ex) {
            throw new WsException("RATE_LIMITED", "Demasiadas tiradas.", true, 10_000L);
        }
        DiceExpression expr = DiceExpression.parse(req.expression());
        if (expr == null) throw new WsException("INVALID_EXPRESSION", "Expresión no válida. Ejemplos: d20, 2d6+3, 1d8-1.");
        String visibility = req.visibility() == null ? "public" : req.visibility();
        if (!VISIBILITIES.contains(visibility)) throw new WsException("INVALID_VISIBILITY", "Visibilidad no válida.");
        if (!"public".equals(visibility) && "spectator".equals(role)) {
            throw new WsException("FORBIDDEN", "Un espectador solo puede tirar dados públicos.");
        }
        if (req.actorId() != null && jdbc.sql("SELECT count(*) FROM vtt.actors WHERE id = :a AND game_id = :g")
                .param("a", req.actorId()).param("g", gameId).query(Long.class).single() == 0) {
            throw new WsException("ACTOR_NOT_FOUND", "Ficha no encontrada.");
        }

        String mode = req.mode() == null || "normal".equals(req.mode()) ? null : req.mode();
        if (mode != null && !MODES.contains(mode)) throw new WsException("INVALID_PAYLOAD", "Modo de tirada no válido.");
        if (mode != null && !expr.singleD20()) {
            throw new WsException("INVALID_EXPRESSION", "La ventaja y la desventaja solo se aplican a una tirada de 1d20.");
        }
        Map<String, Object> result = mode == null ? expr.roll() : expr.rollWith(mode);
        String normalized = req.expression().trim();
        RollDto roll;
        try {
            // Se persiste ANTES de difundir: si falla, no se emite nada.
            roll = jdbc.sql("""
                    INSERT INTO vtt.dice_rolls (game_id, user_id, actor_id, expression, result, visibility)
                    VALUES (:g, :u, :a, :e, CAST(:r AS jsonb), :v)
                    RETURNING id, created_at
                    """).param("g", gameId).param("u", userId).param("a", req.actorId()).param("e", normalized)
                    .param("r", json.writeValueAsString(result)).param("v", visibility)
                    .query((rs, n) -> new RollDto(rs.getObject("id", UUID.class), userId, userName(userId), req.actorId(),
                            normalized, result, visibility, req.requestId(), rs.getTimestamp("created_at").toInstant()))
                    .single();
        } catch (RuntimeException ex) {
            throw new WsException("INTERNAL", "No se pudo registrar la tirada.", true, null);
        }
        broadcast(gameId, userId, roll);
    }

    /**
     * Tirada pública ya resuelta por otro servicio (la iniciativa de un jugador): se guarda y se difunde tras el commit,
     * para que todos la vean en el registro de dados.
     */
    public void logPublic(UUID gameId, UUID userId, UUID actorId, String expression, Map<String, Object> result) {
        RollDto roll = jdbc.sql("""
                INSERT INTO vtt.dice_rolls (game_id, user_id, actor_id, expression, result, visibility)
                VALUES (:g, :u, :a, :e, CAST(:r AS jsonb), 'public')
                RETURNING id, created_at
                """).param("g", gameId).param("u", userId).param("a", actorId).param("e", expression)
                .param("r", json.writeValueAsString(result))
                .query((rs, n) -> new RollDto(rs.getObject("id", UUID.class), userId, userName(userId), actorId,
                        expression, result, "public", null, rs.getTimestamp("created_at").toInstant()))
                .single();
        events.publishAfterCommit(gameId, "dice", "DICE_ROLLED", null, userId.toString(), null, Map.of("roll", roll));
    }

    private void broadcast(UUID gameId, UUID userId, RollDto roll) {
        Map<String, Object> payload = Map.of("roll", roll);
        switch (roll.visibility()) {
            case "public" -> events.publish(gameId, "dice", "DICE_ROLLED", null, userId.toString(), null, payload);
            case "private" -> events.sendToUser(userId.toString(), "/queue/games/" + gameId + "/dice", "DICE_ROLLED", gameId, userId, payload);
            default -> { // gm: el emisor y el máster
                events.sendToUser(userId.toString(), "/queue/games/" + gameId + "/dice", "DICE_ROLLED", gameId, userId, payload);
                UUID master = masterOf(gameId);
                if (!master.equals(userId)) {
                    events.sendToUser(master.toString(), "/queue/games/" + gameId + "/dice", "DICE_ROLLED", gameId, userId, payload);
                }
            }
        }
    }

    /** Historial visible para el usuario (permissions.md §5.5): públicas, sus privadas y las gm si es máster o emisor. */
    public List<RollDto> history(UUID gameId, UUID userId, int limit) {
        boolean master = "master".equals(games.roleOf(gameId, userId)); // 404 si no es miembro
        int n = Math.max(1, Math.min(limit, 200));
        return jdbc.sql("""
                SELECT r.id, r.user_id, COALESCE(u.display_name, u.username) AS name, r.actor_id, r.expression,
                       r.result::text AS result, r.visibility, r.created_at
                FROM vtt.dice_rolls r JOIN vtt.users u ON u.id = r.user_id
                WHERE r.game_id = :g
                  AND (r.visibility = 'public'
                       OR (r.visibility = 'private' AND r.user_id = :u)
                       OR (r.visibility = 'gm' AND (:m OR r.user_id = :u)))
                ORDER BY r.created_at DESC, r.id LIMIT :n
                """).param("g", gameId).param("u", userId).param("m", master).param("n", n)
                .query((rs, i) -> new RollDto(rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class),
                        rs.getString("name"), rs.getObject("actor_id", UUID.class), rs.getString("expression"),
                        parse(rs.getString("result")), rs.getString("visibility"), null,
                        rs.getTimestamp("created_at").toInstant()))
                .list();
    }

    private Map<String, Object> parse(String text) {
        return json.readValue(text, new TypeReference<LinkedHashMap<String, Object>>() {});
    }

    private String userName(UUID userId) {
        return jdbc.sql("SELECT COALESCE(display_name, username) FROM vtt.users WHERE id = :u").param("u", userId)
                .query(String.class).single();
    }

    private UUID masterOf(UUID gameId) {
        return jdbc.sql("SELECT master_id FROM vtt.games WHERE id = :g").param("g", gameId).query(UUID.class).single();
    }
}
