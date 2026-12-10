package com.tuorg.vtt.game;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.tuorg.vtt.game.GameDtos.GameDto;
import com.tuorg.vtt.token.TokenService;
import com.tuorg.vtt.ws.GameEvents;

/** Snapshot de sincronización (contracts.md §8.2).  */
@Service
public class StateService {

    private final JdbcClient jdbc;
    private final GameService games;
    private final TokenService tokens;
    private final GameEvents events;
    private final com.tuorg.vtt.initiative.InitiativeService initiative;
    private final com.tuorg.vtt.actor.ActorService actorService;
    private final TransactionTemplate tx;
    private final com.tuorg.vtt.ws.PresenceService presence;
    private final com.tuorg.vtt.scene.FogService fog;

    public StateService(JdbcClient jdbc, GameService games, TokenService tokens, GameEvents events,
                        PlatformTransactionManager txm, com.tuorg.vtt.initiative.InitiativeService initiative,
                        com.tuorg.vtt.actor.ActorService actorService, com.tuorg.vtt.ws.PresenceService presence,
                        com.tuorg.vtt.scene.FogService fog) {
        this.presence = presence;
        this.fog = fog;
        this.actorService = actorService;
        this.initiative = initiative;
        this.jdbc = jdbc;
        this.games = games;
        this.tokens = tokens;
        this.events = events;
        this.tx = new TransactionTemplate(txm);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        this.tx.setReadOnly(true);
    }

    public Map<String, Object> snapshot(UUID gameId, UUID userId) {
        GameDto game = games.get(gameId, userId); // 404 si no es miembro
        boolean master = "master".equals(game.role());

        // Con el lock tomado: se vacían los movimientos pendientes y se lee lastSeq. Todo evento con
        // seq <= lastSeq queda reflejado en la lectura posterior; los posteriores son idempotentes.
        long lastSeq = events.withLock(gameId, () -> {
            tokens.flush(gameId);
            return events.lastSeq(gameId);
        });

        return tx.execute(status -> {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("serverBootId", GameEvents.BOOT_ID.toString());
            out.put("snapshotAt", Instant.now().toString());
            out.put("lastSeq", lastSeq);
            Map<String, Object> g = new LinkedHashMap<>();
            g.put("id", game.id());
            g.put("name", game.name());
            g.put("role", game.role());
            g.put("settings", game.settings());
            out.put("game", g);
            out.put("members", jdbc.sql("""
                    SELECT m.user_id, COALESCE(u.display_name, u.username) AS display_name, m.role, m.joined_at
                    FROM vtt.members m JOIN vtt.users u ON u.id = m.user_id WHERE m.game_id = :g ORDER BY m.joined_at
                    """).param("g", gameId)
                    .query((rs, n) -> Map.<String, Object>of("userId", rs.getObject("user_id", UUID.class),
                            "displayName", rs.getString("display_name"), "role", rs.getString("role"),
                            "since", rs.getTimestamp("joined_at").toInstant()))
                    .list());
            List<Map<String, Object>> scenes = jdbc.sql("""
                    SELECT id, name, map_key, width, height, grid_size, grid_type, sort_order
                    FROM vtt.scenes WHERE game_id = :g ORDER BY sort_order, created_at
                    """).param("g", gameId)
                    .query((rs, n) -> {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("id", rs.getObject("id", UUID.class));
                        m.put("name", rs.getString("name"));
                        m.put("mapKey", rs.getString("map_key"));
                        m.put("width", rs.getInt("width"));
                        m.put("height", rs.getInt("height"));
                        m.put("gridSize", rs.getInt("grid_size"));
                        m.put("gridType", rs.getString("grid_type"));
                        m.put("sortOrder", rs.getInt("sort_order"));
                        return m;
                    }).list();
            UUID active = jdbc.sql("SELECT active_scene_id FROM vtt.games WHERE id = :g").param("g", gameId)
                    .query((rs, n) -> rs.getObject("active_scene_id", UUID.class)).list().getFirst(); // list: admite NULL
            out.put("scenes", scenes);
            out.put("activeSceneId", active);
            out.put("scene", scenes.stream().filter(s -> s.get("id").equals(active)).findFirst().orElse(null));
            out.put("tokens", active == null ? List.of() : tokens.listForScene(active, master));
            out.put("fog", active == null ? null : fog.view(active));
            var actors = actorService.list(gameId, userId, game.role());
            out.put("actors", actors.actors());
            out.put("actorsFull", actors.actorsFull());
            out.put("initiative", initiative.view(gameId, master));
            out.put("presence", presence.list(gameId));
            return out;
        });
    }
}
