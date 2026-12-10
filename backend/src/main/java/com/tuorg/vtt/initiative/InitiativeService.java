package com.tuorg.vtt.initiative;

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
import com.tuorg.vtt.initiative.InitiativeDtos.AddEntryRequest;
import com.tuorg.vtt.initiative.InitiativeDtos.EntryDto;
import com.tuorg.vtt.initiative.InitiativeDtos.InitiativeView;
import com.tuorg.vtt.initiative.InitiativeDtos.UpdateEntryRequest;
import com.tuorg.vtt.ws.GameEvents;

/**
 * Iniciativa de la partida: entradas ordenadas, ronda y turno actual (estos dos viven en {@code games}).
 * Cada cambio emite dos variantes (pública y dm); la pública oculta las entradas de tokens ocultos (§5.1.2, §7.9).
 */
@Service
public class InitiativeService {

    private record Row(EntryDto dto, boolean hidden) {}
    private record State(Integer round, UUID turnId, List<Row> rows) {}

    private final JdbcClient jdbc;
    private final GameService games;
    private final GameEvents events;

    public InitiativeService(JdbcClient jdbc, GameService games, GameEvents events) {
        this.jdbc = jdbc;
        this.games = games;
        this.events = events;
    }

    // ---------- lectura ----------

    public InitiativeView view(UUID gameId, UUID userId) {
        boolean master = "master".equals(games.roleOf(gameId, userId)); // 404 si no es miembro
        return view(gameId, master);
    }

    /** Vista filtrada por rol; también la usa el snapshot. */
    public InitiativeView view(UUID gameId, boolean dm) {
        return toView(load(gameId), dm);
    }

    // ---------- mutaciones (solo máster) ----------

    @Transactional
    public EntryDto add(UUID gameId, UUID userId, AddEntryRequest req) {
        lockMaster(gameId, userId);
        String name = req.name() == null ? null : req.name().trim();
        if (req.tokenId() != null) {
            String tokenName = jdbc.sql("""
                    SELECT t.name FROM vtt.tokens t JOIN vtt.scenes s ON s.id = t.scene_id
                    WHERE t.id = :t AND s.game_id = :g
                    """).param("t", req.tokenId()).param("g", gameId).query(String.class).optional()
                    .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "El token no existe en esta partida."));
            if (name == null || name.isEmpty()) name = tokenName;
            if (jdbc.sql("SELECT count(*) FROM vtt.initiative WHERE game_id = :g AND token_id = :t")
                    .param("g", gameId).param("t", req.tokenId()).query(Long.class).single() > 0) {
                throw new ApiException(HttpStatus.CONFLICT, "ALREADY_IN_INITIATIVE", "Ese token ya está en la iniciativa.");
            }
        }
        if (req.actorId() != null && jdbc.sql("SELECT count(*) FROM vtt.actors WHERE id = :a AND game_id = :g")
                .param("a", req.actorId()).param("g", gameId).query(Long.class).single() == 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "La ficha no existe en esta partida.");
        }
        if (name == null || name.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Falta el nombre.");
        int value = req.value() != null ? req.value() : rollInitiative(req.actorId(), req.tokenId());

        // Se coloca por valor descendente: delante de la primera entrada con valor menor.
        List<Row> rows = load(gameId).rows();
        int at = rows.size();
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).dto().value() < value) { at = i; break; }
        }
        UUID id = jdbc.sql("""
                INSERT INTO vtt.initiative (game_id, actor_id, token_id, name, value, order_index)
                VALUES (:g, :a, :t, :n, :v, -1) RETURNING id
                """).param("g", gameId).param("a", req.actorId()).param("t", req.tokenId()).param("n", name)
                .param("v", value).query(UUID.class).single();
        List<UUID> order = new ArrayList<>(rows.stream().map(r -> r.dto().id()).toList());
        order.add(at, id);
        renumber(order);
        republish(gameId, userId);
        return load(gameId).rows().stream().map(Row::dto).filter(e -> e.id().equals(id)).findFirst().orElseThrow();
    }

    /** 1d20 + mod. de Destreza + bono de iniciativa de la ficha indicada o de la del token; sin ficha, 1d20. */
    private int rollInitiative(UUID actorId, UUID tokenId) {
        UUID actor = actorId != null ? actorId : tokenId == null ? null
                : jdbc.sql("SELECT actor_id FROM vtt.tokens WHERE id = :t").param("t", tokenId)
                        .query((rs, n) -> rs.getObject("actor_id", UUID.class)).list().stream().findFirst().orElse(null);
        int bonus = actor == null ? 0 : jdbc.sql("""
                SELECT floor((COALESCE((data #>> '{abilities,dex}')::int, 10) - 10) / 2.0)::int
                       + COALESCE((data ->> 'initiativeBonus')::int, 0)
                FROM vtt.actors WHERE id = :a
                """).param("a", actor).query(Integer.class).optional().orElse(0);
        return Math.max(-100, Math.min(1000, java.util.concurrent.ThreadLocalRandom.current().nextInt(1, 21) + bonus));
    }

    @Transactional
    public EntryDto update(UUID entryId, UUID userId, UpdateEntryRequest req) {
        UUID gameId = gameOf(entryId);
        lockMaster(gameId, userId);
        if (req.name() != null) {
            jdbc.sql("UPDATE vtt.initiative SET name = :n WHERE id = :i").param("n", req.name().trim()).param("i", entryId).update();
        }
        if (req.value() != null) {
            jdbc.sql("UPDATE vtt.initiative SET value = :v WHERE id = :i").param("v", req.value()).param("i", entryId).update();
        }
        republish(gameId, userId);
        return load(gameId).rows().stream().map(Row::dto).filter(e -> e.id().equals(entryId)).findFirst().orElseThrow();
    }

    @Transactional
    public void delete(UUID entryId, UUID userId) {
        UUID gameId = gameOf(entryId);
        lockMaster(gameId, userId);
        removeEntries(gameId, List.of(entryId));
        republish(gameId, userId);
    }

    @Transactional
    public InitiativeView reorder(UUID gameId, UUID userId, List<UUID> ids) {
        lockMaster(gameId, userId);
        List<UUID> current = load(gameId).rows().stream().map(r -> r.dto().id()).toList();
        if (ids.size() != current.size() || !current.containsAll(ids) || ids.stream().distinct().count() != ids.size()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "La lista debe contener exactamente las entradas de la iniciativa.");
        }
        renumber(ids);
        republish(gameId, userId);
        return view(gameId, true);
    }

    /** Avanza el turno; al pasar de la última entrada a la primera sube la ronda (§7.10). */
    @Transactional
    public InitiativeView next(UUID gameId, UUID userId) {
        lockMaster(gameId, userId);
        State s = load(gameId);
        if (s.rows().isEmpty()) throw new ApiException(HttpStatus.CONFLICT, "NO_ENTRIES", "No hay nadie en la iniciativa.");
        int idx = indexOf(s.rows(), s.turnId());
        int round = s.round() == null || s.round() < 1 ? 1 : s.round();
        int nextIdx;
        if (idx < 0) {
            nextIdx = 0;
        } else {
            nextIdx = idx + 1;
            if (nextIdx >= s.rows().size()) { nextIdx = 0; round++; }
        }
        setTurn(gameId, s.rows().get(nextIdx).dto().id(), round);
        publishTurn(gameId, userId);
        return view(gameId, true);
    }

    /** Termina el combate: vacía la iniciativa y reinicia ronda y turno. */
    @Transactional
    public void end(UUID gameId, UUID userId) {
        lockMaster(gameId, userId);
        jdbc.sql("UPDATE vtt.games SET initiative_turn_id = NULL, initiative_round = NULL WHERE id = :g").param("g", gameId).update();
        jdbc.sql("DELETE FROM vtt.initiative WHERE game_id = :g").param("g", gameId).update();
        republish(gameId, userId);
    }

    // ---------- llamadas desde tokens ----------

    /** Un token cambió de visibilidad: la variante pública de la iniciativa puede haber cambiado. */
    public void republish(UUID gameId, UUID userId) {
        for (boolean dm : new boolean[] {false, true}) {
            InitiativeView v = view(gameId, dm);
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("audience", dm ? "dm" : "public");
            p.put("round", v.round());
            p.put("turnId", v.turnId());
            p.put("turnHidden", v.turnHidden());
            p.put("entries", v.entries());
            events.publishAfterCommit(gameId, dm ? "dm" : "initiative", "INITIATIVE_UPDATED", null, userId.toString(), null, p);
        }
    }

    /** Solo si el token está en la iniciativa cambia la vista pública; si no, no se emite nada. */
    public void republishIfTokenListed(UUID gameId, UUID tokenId, UUID userId) {
        if (jdbc.sql("SELECT count(*) FROM vtt.initiative WHERE game_id = :g AND token_id = :t")
                .param("g", gameId).param("t", tokenId).query(Long.class).single() > 0) {
            republish(gameId, userId);
        }
    }

    /** Se borró un token: sus entradas de iniciativa se van con él (si no, quedarían visibles sin token). */
    public void removeForToken(UUID gameId, UUID tokenId, UUID userId) {
        List<UUID> ids = jdbc.sql("SELECT id FROM vtt.initiative WHERE game_id = :g AND token_id = :t")
                .param("g", gameId).param("t", tokenId).query(UUID.class).list();
        if (ids.isEmpty()) return;
        removeEntries(gameId, ids);
        republish(gameId, userId);
    }

    /** Se va a borrar una escena: las entradas de iniciativa de sus tokens se eliminan antes (la FK las dejaría huérfanas). */
    public void removeForScene(UUID gameId, UUID sceneId, UUID userId) {
        List<UUID> ids = jdbc.sql("""
                SELECT i.id FROM vtt.initiative i JOIN vtt.tokens t ON t.id = i.token_id
                WHERE i.game_id = :g AND t.scene_id = :s
                """).param("g", gameId).param("s", sceneId).query(UUID.class).list();
        if (ids.isEmpty()) return;
        removeEntries(gameId, ids);
        republish(gameId, userId);
    }

    // ---------- internos ----------

    private void publishTurn(UUID gameId, UUID userId) {
        State s = load(gameId);
        for (boolean dm : new boolean[] {false, true}) {
            InitiativeView v = toView(s, dm);
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("audience", dm ? "dm" : "public");
            p.put("round", v.round());
            p.put("turnId", v.turnId());
            p.put("turnHidden", v.turnHidden());
            p.put("orderIndex", indexOf(s.rows(), s.turnId()));
            events.publishAfterCommit(gameId, dm ? "dm" : "initiative", "INITIATIVE_TURN_CHANGED", null, userId.toString(), null, p);
        }
    }

    /** Quita entradas; si una era el turno actual, el turno pasa a la siguiente (o se cierra el combate si no queda nadie). */
    private void removeEntries(UUID gameId, List<UUID> ids) {
        State before = load(gameId);
        int turnIdx = indexOf(before.rows(), before.turnId());
        boolean turnRemoved = before.turnId() != null && ids.contains(before.turnId());
        List<UUID> remaining = before.rows().stream().map(r -> r.dto().id()).filter(i -> !ids.contains(i)).toList();
        if (turnRemoved) {
            jdbc.sql("UPDATE vtt.games SET initiative_turn_id = NULL WHERE id = :g").param("g", gameId).update(); // evita la FK
        }
        for (UUID id : ids) jdbc.sql("DELETE FROM vtt.initiative WHERE id = :i").param("i", id).update();
        renumber(remaining);
        if (remaining.isEmpty()) {
            jdbc.sql("UPDATE vtt.games SET initiative_turn_id = NULL, initiative_round = NULL WHERE id = :g").param("g", gameId).update();
        } else if (turnRemoved) {
            // La entrada que ocupa ahora el hueco del turno; si era la última, se vuelve a la primera y sube la ronda.
            int round = before.round() == null ? 1 : before.round();
            int at = turnIdx - (int) before.rows().subList(0, turnIdx).stream().filter(r -> ids.contains(r.dto().id())).count();
            if (at >= remaining.size()) { at = 0; round++; }
            setTurn(gameId, remaining.get(at), round);
        }
    }

    private void setTurn(UUID gameId, UUID entryId, int round) {
        jdbc.sql("UPDATE vtt.games SET initiative_turn_id = :t, initiative_round = :r WHERE id = :g")
                .param("t", entryId).param("r", round).param("g", gameId).update();
    }

    private void renumber(List<UUID> order) {
        for (int i = 0; i < order.size(); i++) {
            jdbc.sql("UPDATE vtt.initiative SET order_index = :o WHERE id = :i").param("o", i).param("i", order.get(i)).update();
        }
    }

    private State load(UUID gameId) {
        record G(Integer round, UUID turn) {}
        G g = jdbc.sql("SELECT initiative_round, initiative_turn_id FROM vtt.games WHERE id = :g").param("g", gameId)
                .query((rs, n) -> new G((Integer) rs.getObject("initiative_round"), rs.getObject("initiative_turn_id", UUID.class)))
                .list().getFirst();
        List<Row> rows = jdbc.sql("""
                SELECT i.id, i.actor_id, i.token_id, i.name, i.value, i.order_index, COALESCE(NOT t.visible, false) AS hidden
                FROM vtt.initiative i LEFT JOIN vtt.tokens t ON t.id = i.token_id
                WHERE i.game_id = :g ORDER BY i.order_index
                """).param("g", gameId)
                .query((rs, n) -> new Row(new EntryDto(rs.getObject("id", UUID.class), rs.getObject("actor_id", UUID.class),
                        rs.getObject("token_id", UUID.class), rs.getString("name"), rs.getInt("value"), rs.getInt("order_index")),
                        rs.getBoolean("hidden"))).list();
        return new State(g.round(), g.turn(), rows);
    }

    private InitiativeView toView(State s, boolean dm) {
        List<EntryDto> entries = s.rows().stream().filter(r -> dm || !r.hidden()).map(Row::dto).toList();
        boolean turnHidden = !dm && s.turnId() != null && s.rows().stream().anyMatch(r -> r.dto().id().equals(s.turnId()) && r.hidden());
        return new InitiativeView(s.round(), turnHidden ? null : s.turnId(), turnHidden, entries);
    }

    private static int indexOf(List<Row> rows, UUID entryId) {
        if (entryId == null) return -1;
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).dto().id().equals(entryId)) return i;
        return -1;
    }

    private UUID gameOf(UUID entryId) {
        return jdbc.sql("SELECT game_id FROM vtt.initiative WHERE id = :i").param("i", entryId).query(UUID.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No encontrado."));
    }

    /** Exige ser máster (404 a un no miembro) y serializa las mutaciones de la partida con un lock de fila. */
    private void lockMaster(UUID gameId, UUID userId) {
        String role = games.roleOf(gameId, userId);
        if (!"master".equals(role)) throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Solo el máster puede gestionar la iniciativa.");
        jdbc.sql("SELECT id FROM vtt.games WHERE id = :g FOR UPDATE").param("g", gameId).query(UUID.class).single();
    }
}
