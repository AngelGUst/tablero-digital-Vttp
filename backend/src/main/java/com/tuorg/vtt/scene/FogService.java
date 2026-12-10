package com.tuorg.vtt.scene;

import java.util.ArrayList;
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
import com.tuorg.vtt.ws.GameEvents;

/**
 * Niebla de guerra manual (contracts.md §7.18). Es una máscara visual: todos los miembros reciben las casillas
 * reveladas, y lo que no deben saber los jugadores se oculta con la visibilidad de los tokens (permissions.md §4.5).
 * Las casillas son cuadradas, del tamaño de la cuadrícula de la escena; viajan como pares [columna, fila].
 */
@Service
public class FogService {

    /** Máximo de casillas por petición: unos 40 KB de JSON, bajo el límite de 64 KB por mensaje. */
    public static final int MAX_CELLS = 4000;
    private static final int STRIDE = 65536;

    public record FogRequest(Boolean enabled, List<List<Integer>> reveal, List<List<Integer>> hide, Boolean hideAll) {}

    public record FogDto(UUID sceneId, boolean enabled, List<int[]> cells) {}

    private final JdbcClient jdbc;
    private final GameService games;
    private final GameEvents events;

    public FogService(JdbcClient jdbc, GameService games, GameEvents events) {
        this.jdbc = jdbc;
        this.games = games;
        this.events = events;
    }

    /** Estado completo de la niebla de una escena (snapshot y SCENE_ACTIVATED). */
    public FogDto view(UUID sceneId) {
        return jdbc.sql("SELECT fog_enabled, fog_revealed FROM vtt.scenes WHERE id = :s").param("s", sceneId)
                .query((rs, n) -> {
                    Integer[] raw = (Integer[]) rs.getArray("fog_revealed").getArray();
                    List<int[]> cells = new ArrayList<>(raw.length);
                    for (Integer v : raw) cells.add(new int[] {v % STRIDE, v / STRIDE});
                    return new FogDto(sceneId, rs.getBoolean("fog_enabled"), cells);
                }).optional().orElse(null);
    }

    @Transactional
    public FogDto update(UUID sceneId, UUID userId, FogRequest req) {
        record Scene(UUID gameId, int width, int height, int grid) {}
        Scene s = jdbc.sql("SELECT game_id, width, height, grid_size FROM vtt.scenes WHERE id = :s FOR UPDATE").param("s", sceneId)
                .query((rs, n) -> new Scene(rs.getObject("game_id", UUID.class), rs.getInt("width"), rs.getInt("height"), rs.getInt("grid_size")))
                .optional().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No encontrado."));
        if (!"master".equals(games.roleOf(s.gameId(), userId))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Solo el máster puede cambiar la niebla.");
        }
        int cols = (s.width() + s.grid() - 1) / s.grid(), rows = (s.height() + s.grid() - 1) / s.grid();
        Integer[] reveal = cells(req.reveal(), cols, rows);
        Integer[] hide = cells(req.hide(), cols, rows);
        if (reveal.length + hide.length > MAX_CELLS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Demasiadas casillas en una sola petición (máximo " + MAX_CELLS + ").");
        }
        boolean hideAll = Boolean.TRUE.equals(req.hideAll());

        if (req.enabled() != null) {
            jdbc.sql("UPDATE vtt.scenes SET fog_enabled = :e WHERE id = :s").param("e", req.enabled()).param("s", sceneId).update();
        }
        if (hideAll) {
            jdbc.sql("UPDATE vtt.scenes SET fog_revealed = '{}' WHERE id = :s").param("s", sceneId).update();
        }
        if (reveal.length > 0 || hide.length > 0) {
            // Primero se ocultan y luego se revelan: si una casilla viene en las dos listas, queda revelada.
            jdbc.sql("""
                    UPDATE vtt.scenes SET fog_revealed = ARRAY(
                        SELECT DISTINCT c FROM unnest(fog_revealed || CAST(:add AS INTEGER[])) AS c
                        WHERE c <> ALL(CAST(:del AS INTEGER[])) OR c = ANY(CAST(:add AS INTEGER[]))
                        ORDER BY c)
                    WHERE id = :s
                    """).param("add", reveal).param("del", hide).param("s", sceneId).update();
        }

        FogDto now = view(sceneId);
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("sceneId", sceneId);
        p.put("enabled", now.enabled());
        if (hideAll) {
            p.put("reset", true); // el cliente vacía sus casillas antes de aplicar las listas
        }
        p.put("reveal", pairs(reveal));
        p.put("hide", pairs(hide));
        events.publishAfterCommit(s.gameId(), "scene", "FOG_UPDATED", sceneId, userId.toString(), null, p);
        return now;
    }

    /** Al cambiar el tamaño de la cuadrícula las casillas guardadas dejan de corresponder: se cubre todo. */
    public void resetForGrid(UUID sceneId) {
        jdbc.sql("UPDATE vtt.scenes SET fog_revealed = '{}' WHERE id = :s").param("s", sceneId).update();
    }

    private static Integer[] cells(List<List<Integer>> in, int cols, int rows) {
        if (in == null) return new Integer[0];
        if (in.size() > MAX_CELLS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Demasiadas casillas en una sola petición (máximo " + MAX_CELLS + ").");
        }
        Integer[] out = new Integer[in.size()];
        for (int i = 0; i < in.size(); i++) {
            List<Integer> c = in.get(i);
            if (c == null || c.size() != 2 || c.get(0) == null || c.get(1) == null
                    || c.get(0) < 0 || c.get(1) < 0 || c.get(0) >= cols || c.get(1) >= rows) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Casilla fuera del mapa.");
            }
            out[i] = c.get(1) * STRIDE + c.get(0);
        }
        return out;
    }

    private static List<int[]> pairs(Integer[] cells) {
        List<int[]> out = new ArrayList<>(cells.length);
        for (Integer v : cells) out.add(new int[] {v % STRIDE, v / STRIDE});
        return out;
    }
}
