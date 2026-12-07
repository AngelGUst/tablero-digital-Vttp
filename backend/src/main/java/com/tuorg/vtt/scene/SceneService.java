package com.tuorg.vtt.scene;

import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SceneService {

    private final JdbcClient jdbc;

    public SceneService(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** Devuelve la escena activa; si la partida no tiene ninguna, crea "Escena 1" y la activa. */
    @Transactional
    public UUID ensureActiveScene(UUID gameId, UUID userId) {
        UUID active = jdbc.sql("SELECT active_scene_id FROM vtt.games WHERE id = :g FOR UPDATE")
                .param("g", gameId).query((rs, n) -> rs.getObject("active_scene_id", UUID.class)).list().getFirst(); // list: admite NULL
        if (active != null) return active;
        UUID id = jdbc.sql("INSERT INTO vtt.scenes (game_id, name, created_by) VALUES (:g, 'Escena 1', :u) RETURNING id")
                .param("g", gameId).param("u", userId).query(UUID.class).single();
        jdbc.sql("UPDATE vtt.games SET active_scene_id = :s WHERE id = :g").param("s", id).param("g", gameId).update();
        return id;
    }
}
