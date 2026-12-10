package com.tuorg.vtt.scene;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.tuorg.vtt.auth.ApiException;
import com.tuorg.vtt.game.GameService;
import com.tuorg.vtt.scene.SceneDtos.CreateSceneRequest;
import com.tuorg.vtt.scene.SceneDtos.SceneDto;
import com.tuorg.vtt.scene.SceneDtos.UpdateSceneRequest;
import com.tuorg.vtt.token.TokenService;
import com.tuorg.vtt.ws.GameEvents;

/** Escenas de una partida: CRUD, orden y activación (contracts.md §7.7, §7.8). */
@Service
public class SceneCrudService {

    private static final String COLS = "id, name, map_key, width, height, grid_size, grid_type, sort_order";

    private final JdbcClient jdbc;
    private final GameService games;
    private final TokenService tokens;
    private final GameEvents events;
    private final com.tuorg.vtt.initiative.InitiativeService initiative;
    private final FogService fog;

    public SceneCrudService(JdbcClient jdbc, GameService games, TokenService tokens, GameEvents events,
                             com.tuorg.vtt.initiative.InitiativeService initiative, FogService fog) {
        this.initiative = initiative;
        this.fog = fog;
        this.jdbc = jdbc;
        this.games = games;
        this.tokens = tokens;
        this.events = events;
    }

    public List<SceneDto> list(UUID gameId, UUID userId) {
        games.roleOf(gameId, userId); // 404 si no es miembro
        return scenesOf(gameId);
    }

    @Transactional
    public SceneDto create(UUID gameId, UUID userId, CreateSceneRequest req) {
        requireMaster(gameId, userId);
        int[] size = mapSize(gameId, req.mapKey());
        UUID id = jdbc.sql("""
                INSERT INTO vtt.scenes (game_id, name, map_key, width, height, grid_size, grid_type, sort_order, created_by)
                VALUES (:g, :n, :m, :w, :h, :gs, :gt,
                        (SELECT COALESCE(MAX(sort_order) + 1, 0) FROM vtt.scenes WHERE game_id = :g), :u)
                RETURNING id
                """).param("g", gameId).param("n", req.name().trim()).param("m", blankToNull(req.mapKey()))
                .param("w", size[0]).param("h", size[1])
                .param("gs", req.gridSize() == null ? 70 : req.gridSize())
                .param("gt", req.gridType() == null ? "square" : req.gridType()).param("u", userId)
                .query(UUID.class).single();
        scenesChanged(gameId, userId);
        return scene(id);
    }

    @Transactional
    public SceneDto update(UUID sceneId, UUID userId, UpdateSceneRequest req) {
        UUID gameId = gameOf(sceneId, userId);
        requireMaster(gameId, userId);
        if (req.name() != null) set(sceneId, "name", req.name().trim());
        boolean gridChanged = req.gridSize() != null && req.gridSize() != scene(sceneId).gridSize();
        if (req.gridSize() != null) set(sceneId, "grid_size", req.gridSize());
        if (req.gridType() != null) set(sceneId, "grid_type", req.gridType());
        if (req.mapKey() != null) {
            int[] size = mapSize(gameId, req.mapKey());
            jdbc.sql("UPDATE vtt.scenes SET map_key = :m, width = :w, height = :h WHERE id = :s")
                    .param("m", blankToNull(req.mapKey())).param("w", size[0]).param("h", size[1]).param("s", sceneId).update();
        }
        scenesChanged(gameId, userId);
        // Las casillas reveladas dependen del tamaño de la cuadrícula: con otro tamaño se vuelve a cubrir todo.
        if (gridChanged) fog.update(sceneId, userId, new FogService.FogRequest(null, null, null, true));
        return scene(sceneId);
    }

    @Transactional
    public void delete(UUID sceneId, UUID userId) {
        UUID gameId = gameOf(sceneId, userId);
        requireMaster(gameId, userId);
        initiative.removeForScene(gameId, sceneId, userId);
        UUID active = activeOf(gameId);
        UUID next = sceneId.equals(active)
                ? jdbc.sql("SELECT id FROM vtt.scenes WHERE game_id = :g AND id <> :s ORDER BY sort_order, created_at LIMIT 1")
                        .param("g", gameId).param("s", sceneId).query(UUID.class).optional().orElse(null)
                : active;
        if (sceneId.equals(active)) {
            jdbc.sql("UPDATE vtt.games SET active_scene_id = :n WHERE id = :g").param("n", next).param("g", gameId).update();
        }
        jdbc.sql("DELETE FROM vtt.scenes WHERE id = :s").param("s", sceneId).update(); // los tokens caen en cascada
        tokens.evictScene(sceneId);
        scenesChanged(gameId, userId);
        if (sceneId.equals(active)) publishActivation(gameId, next, userId);
    }

    @Transactional
    public void activate(UUID sceneId, UUID userId) {
        UUID gameId = gameOf(sceneId, userId);
        requireMaster(gameId, userId);
        tokens.flush(gameId); // que las posiciones enviadas en el evento sean las últimas
        jdbc.sql("UPDATE vtt.games SET active_scene_id = :s WHERE id = :g").param("s", sceneId).param("g", gameId).update();
        scenesChanged(gameId, userId);
        publishActivation(gameId, sceneId, userId);
    }

    @Transactional
    public List<SceneDto> reorder(UUID gameId, UUID userId, List<UUID> ids) {
        requireMaster(gameId, userId);
        List<UUID> current = scenesOf(gameId).stream().map(SceneDto::id).toList();
        if (ids.size() != current.size() || !current.containsAll(ids) || ids.stream().distinct().count() != ids.size()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "La lista debe contener exactamente las escenas de la partida.");
        }
        for (int i = 0; i < ids.size(); i++) {
            jdbc.sql("UPDATE vtt.scenes SET sort_order = :o WHERE id = :s").param("o", i).param("s", ids.get(i)).update();
        }
        scenesChanged(gameId, userId);
        return scenesOf(gameId);
    }

    // ---------- eventos ----------

    private void scenesChanged(UUID gameId, UUID userId) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("scenes", scenesOf(gameId));
        p.put("activeSceneId", activeOf(gameId));
        events.publishAfterCommit(gameId, "scene", "SCENES_CHANGED", null, userId.toString(), null, p);
    }

    /** SCENE_ACTIVATED con dos variantes: pública (solo tokens visibles) y dm (todos) — §5.1.2. */
    private void publishActivation(UUID gameId, UUID sceneId, UUID userId) {
        SceneDto scene = sceneId == null ? null : scene(sceneId);
        for (boolean dm : new boolean[] {false, true}) {
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("audience", dm ? "dm" : "public");
            p.put("scene", scene);
            p.put("tokens", sceneId == null ? List.of() : tokens.listForScene(sceneId, dm));
            p.put("initiative", null);
            p.put("fog", sceneId == null ? null : fog.view(sceneId));
            events.publishAfterCommit(gameId, dm ? "dm" : "scene", "SCENE_ACTIVATED", sceneId, userId.toString(), null, p);
        }
    }

    // ---------- utilidades ----------

    private UUID gameOf(UUID sceneId, UUID userId) {
        UUID gameId = jdbc.sql("SELECT game_id FROM vtt.scenes WHERE id = :s").param("s", sceneId)
                .query(UUID.class).optional().orElseThrow(SceneCrudService::notFound);
        games.roleOf(gameId, userId); // un no miembro recibe el mismo 404 que una escena inexistente
        return gameId;
    }

    private void requireMaster(UUID gameId, UUID userId) {
        if (!"master".equals(games.roleOf(gameId, userId))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Solo el máster puede gestionar escenas.");
        }
    }

    /** Valida que el mapa sea una imagen 'map' subida a esta partida y devuelve [ancho, alto]. */
    private int[] mapSize(UUID gameId, String mapKey) {
        if (mapKey == null || mapKey.isBlank()) return new int[] {2000, 2000};
        return jdbc.sql("SELECT width, height FROM vtt.assets WHERE object_key = :k AND game_id = :g AND kind = 'map'")
                .param("k", mapKey).param("g", gameId)
                .query((rs, n) -> new int[] {rs.getInt("width"), rs.getInt("height")})
                .optional().orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                        "El mapa no existe en esta partida."));
    }

    private UUID activeOf(UUID gameId) {
        return jdbc.sql("SELECT active_scene_id FROM vtt.games WHERE id = :g").param("g", gameId)
                .query((rs, n) -> rs.getObject("active_scene_id", UUID.class)).list().getFirst();
    }

    private List<SceneDto> scenesOf(UUID gameId) {
        return jdbc.sql("SELECT " + COLS + " FROM vtt.scenes WHERE game_id = :g ORDER BY sort_order, created_at")
                .param("g", gameId).query((rs, n) -> map(rs)).list();
    }

    private SceneDto scene(UUID id) {
        return jdbc.sql("SELECT " + COLS + " FROM vtt.scenes WHERE id = :s").param("s", id)
                .query((rs, n) -> map(rs)).single();
    }

    private void set(UUID sceneId, String column, Object value) {
        jdbc.sql("UPDATE vtt.scenes SET " + column + " = :v WHERE id = :s").param("v", value).param("s", sceneId).update();
    }

    private static SceneDto map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new SceneDto(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("map_key"),
                rs.getInt("width"), rs.getInt("height"), rs.getInt("grid_size"), rs.getString("grid_type"), rs.getInt("sort_order"));
    }

    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s; }

    private static ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No encontrado."); }
}
