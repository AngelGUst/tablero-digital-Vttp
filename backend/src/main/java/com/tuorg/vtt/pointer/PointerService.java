package com.tuorg.vtt.pointer;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import com.tuorg.vtt.auth.ApiException;
import com.tuorg.vtt.auth.RateLimiter;
import com.tuorg.vtt.game.GameService;
import com.tuorg.vtt.ws.GameEvents;
import com.tuorg.vtt.ws.WsException;

/**
 * Señales efímeras sobre el mapa (contracts.md §6.5): ping y regla compartida.
 * No se guardan ni llevan {@code seq}: quien no esté conectado en ese momento no las ve.
 */
@Service
public class PointerService {

    public record PingRequest(Integer protocolVersion, String requestId, String type, UUID gameId, UUID sceneId,
                              Double x, Double y) {}

    /** Sin {@code toX}/{@code toY} (o con {@code clear}) borra la regla del usuario. */
    public record RulerRequest(Integer protocolVersion, String requestId, String type, UUID gameId, UUID sceneId,
                               Double fromX, Double fromY, Double toX, Double toY, Boolean clear) {}

    private final JdbcClient jdbc;
    private final GameService games;
    private final GameEvents events;
    private final RateLimiter limiter;

    public PointerService(JdbcClient jdbc, GameService games, GameEvents events, RateLimiter limiter) {
        this.jdbc = jdbc;
        this.games = games;
        this.events = events;
        this.limiter = limiter;
    }

    public void ping(UUID gameId, UUID userId, PingRequest req) {
        common(gameId, req.protocolVersion(), req.type(), "PING_REQUEST", req.gameId(), req.sceneId());
        coords(req.x(), req.y());
        limit("ping:" + userId, 5, Duration.ofSeconds(5), 5000L);
        checkSender(gameId, userId, req.sceneId());
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("x", req.x());
        p.put("y", req.y());
        events.broadcast(gameId, "pointers", "POINTER_PING", req.sceneId(), userId.toString(), p);
    }

    public void ruler(UUID gameId, UUID userId, RulerRequest req) {
        common(gameId, req.protocolVersion(), req.type(), "RULER_REQUEST", req.gameId(), req.sceneId());
        boolean clear = Boolean.TRUE.equals(req.clear());
        if (!clear) {
            coords(req.fromX(), req.fromY());
            coords(req.toX(), req.toY());
        }
        // El cliente envía como mucho 20/s mientras arrastra; el margen cubre el borrado final.
        limit("ruler:" + userId, 30, Duration.ofSeconds(1), 1000L);
        checkSender(gameId, userId, req.sceneId());
        Map<String, Object> p = new LinkedHashMap<>();
        if (clear) {
            p.put("cleared", true);
        } else {
            p.put("fromX", req.fromX());
            p.put("fromY", req.fromY());
            p.put("toX", req.toX());
            p.put("toY", req.toY());
        }
        events.broadcast(gameId, "pointers", "POINTER_RULER", req.sceneId(), userId.toString(), p);
    }

    private static void common(UUID gameId, Integer version, String type, String expected, UUID bodyGame, UUID sceneId) {
        if (!expected.equals(type)) throw new WsException("UNKNOWN_REQUEST_TYPE", "Tipo de petición no permitido.");
        if (!Integer.valueOf(1).equals(version) || sceneId == null) {
            throw new WsException("INVALID_PAYLOAD", "Petición incompleta o con versión de protocolo distinta.");
        }
        if (bodyGame != null && !bodyGame.equals(gameId)) throw new WsException("INVALID_PAYLOAD", "gameId no coincide con el destino.");
    }

    private static void coords(Double x, Double y) {
        if (x == null || y == null || !Double.isFinite(x) || !Double.isFinite(y)
                || Math.abs(x) > 1_000_000 || Math.abs(y) > 1_000_000) {
            throw new WsException("INVALID_COORDINATES", "Coordenadas no válidas.");
        }
    }

    private void limit(String key, int max, Duration window, long retryMs) {
        try {
            limiter.check(key, max, window);
        } catch (ApiException ex) {
            throw new WsException("RATE_LIMITED", "Demasiadas señales seguidas.", true, retryMs);
        }
    }

    /** Miembro que no sea espectador, y sobre la escena activa (la única que ven los jugadores). */
    private void checkSender(UUID gameId, UUID userId, UUID sceneId) {
        String role;
        try { role = games.roleOf(gameId, userId); }
        catch (ApiException ex) { throw new WsException("NOT_MEMBER", "No perteneces a esta partida."); }
        if ("spectator".equals(role)) throw new WsException("FORBIDDEN", "Un espectador no puede señalar en el mapa.");
        UUID active = jdbc.sql("SELECT active_scene_id FROM vtt.games WHERE id = :g").param("g", gameId)
                .query((rs, n) -> rs.getObject("active_scene_id", UUID.class)).list().stream().findFirst().orElse(null);
        if (active == null || !active.equals(sceneId)) throw new WsException("SCENE_NOT_ACTIVE", "La escena no está activa.");
    }
}
