package com.tuorg.vtt.bestiary;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.tuorg.vtt.actor.ActorDataValidator;
import com.tuorg.vtt.actor.ActorService;
import com.tuorg.vtt.auth.ApiException;
import com.tuorg.vtt.dice.DiceExpression;
import com.tuorg.vtt.game.GameService;
import com.tuorg.vtt.scene.SceneService;
import com.tuorg.vtt.token.TokenDtos.TokenDto;
import com.tuorg.vtt.token.TokenService;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Bestiario de cada usuario (PLAN-V2 §7, docs/plan-mejoras.md): plantillas de criaturas que el máster reutiliza en
 * todas sus partidas. Es privado: nadie más lo ve. Sacar una criatura al mapa crea, por cada ejemplar, una ficha de
 * monstruo propia (copia, con sus PG) y un token vinculado; la plantilla no cambia.
 */
@Service
public class BestiaryService {

    public static final int MAX_ENTRIES = 1000;
    public static final int MAX_SPAWN = 20;
    private static final Pattern NUMBERED = Pattern.compile("^(.*?) (\\d+)$");
    private static final String COLS = "id, name, size, data, version, created_at, updated_at";

    public record Entry(UUID id, String name, int size, JsonNode data, long version, Instant createdAt, Instant updatedAt) {}
    public record SaveRequest(String name, Integer size, JsonNode data, Long version) {}
    public record SpawnRequest(Integer count, Double x, Double y, String hp, Boolean hidden) {}

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final GameService games;
    private final SceneService scenes;
    private final ActorService actors;
    private final TokenService tokens;
    private final com.tuorg.vtt.initiative.InitiativeService initiative;

    public BestiaryService(JdbcClient jdbc, JsonMapper json, GameService games, SceneService scenes, ActorService actors,
                           TokenService tokens, com.tuorg.vtt.initiative.InitiativeService initiative) {
        this.initiative = initiative;
        this.jdbc = jdbc;
        this.json = json;
        this.games = games;
        this.scenes = scenes;
        this.actors = actors;
        this.tokens = tokens;
    }

    public List<Entry> list(UUID userId) {
        return jdbc.sql("SELECT " + COLS + " FROM vtt.bestiary WHERE owner_id = :u ORDER BY lower(name), created_at")
                .param("u", userId).query((rs, n) -> map(rs)).list();
    }

    public Entry get(UUID id, UUID userId) {
        // Una entrada ajena responde igual que una inexistente: no se revela que existe.
        return jdbc.sql("SELECT " + COLS + " FROM vtt.bestiary WHERE id = :i AND owner_id = :u").param("i", id).param("u", userId)
                .query((rs, n) -> map(rs)).optional().orElseThrow(BestiaryService::notFound);
    }

    @Transactional
    public Entry create(UUID userId, SaveRequest req) {
        String name = name(req.name(), true);
        int size = size(req.size(), 1);
        JsonNode data = data(req.data());
        Integer count = jdbc.sql("SELECT count(*) FROM vtt.bestiary WHERE owner_id = :u").param("u", userId).query(Integer.class).single();
        if (count >= MAX_ENTRIES) throw bad("El bestiario admite como mucho " + MAX_ENTRIES + " criaturas.");
        UUID id = jdbc.sql("""
                INSERT INTO vtt.bestiary (owner_id, name, size, data) VALUES (:u, :n, :s, CAST(:d AS jsonb)) RETURNING id
                """).param("u", userId).param("n", name).param("s", size).param("d", data.toString()).query(UUID.class).single();
        return get(id, userId);
    }

    /** Reemplaza nombre, tamaño y ficha. Con {@code version} distinta a la guardada, 409 (otra pestaña la cambió). */
    @Transactional
    public Entry update(UUID id, UUID userId, SaveRequest req) {
        Entry cur = get(id, userId);
        if (req.version() == null) throw bad("Falta la versión.");
        if (req.version() != cur.version()) {
            throw new ApiException(HttpStatus.CONFLICT, "STALE_VERSION", "La criatura cambió mientras la editabas. Vuelve a abrirla.");
        }
        String name = req.name() == null ? cur.name() : name(req.name(), true);
        int size = size(req.size(), cur.size());
        JsonNode data = req.data() == null ? cur.data() : data(req.data());
        jdbc.sql("""
                UPDATE vtt.bestiary SET name = :n, size = :s, data = CAST(:d AS jsonb), version = version + 1, updated_at = now()
                WHERE id = :i
                """).param("n", name).param("s", size).param("d", data.toString()).param("i", id).update();
        return get(id, userId);
    }

    @Transactional
    public void delete(UUID id, UUID userId) {
        get(id, userId);
        jdbc.sql("DELETE FROM vtt.bestiary WHERE id = :i").param("i", id).update();
    }

    /**
     * Saca {@code count} ejemplares a la escena activa de una partida donde el usuario es máster: cada uno con su ficha
     * (PG medios o tirados con {@code hpFormula}) y su token, numerados ("Goblin 1", "Goblin 2"…) y en fila desde (x, y).
     */
    @Transactional
    public List<TokenDto> spawn(UUID gameId, UUID entryId, UUID userId, SpawnRequest req) {
        if (!"master".equals(games.roleOf(gameId, userId))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Solo el máster puede añadir criaturas.");
        }
        Entry e = get(entryId, userId);
        int count = req.count() == null ? 1 : req.count();
        if (count < 1 || count > MAX_SPAWN) throw bad("Cantidad entre 1 y " + MAX_SPAWN + ".");
        String hpMode = req.hp() == null ? "average" : req.hp();
        if (!hpMode.equals("average") && !hpMode.equals("roll")) throw bad("hp debe ser average o roll.");
        double x = coord(req.x()), y = coord(req.y());

        UUID sceneId = scenes.ensureActiveScene(gameId, userId);
        int grid = jdbc.sql("SELECT grid_size FROM vtt.scenes WHERE id = :s").param("s", sceneId).query(Integer.class).single();
        double side = (double) e.size() * grid;
        double left = Math.floor(x / grid) * grid, top = Math.floor(y / grid) * grid;
        List<String> names = numbered(e.name(), tokens.namesInScene(sceneId), count);
        DiceExpression formula = DiceExpression.parse(e.data().path("monster").path("hpFormula").asString(""));
        boolean hidden = Boolean.TRUE.equals(req.hidden());

        List<TokenDto> out = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            ObjectNode data = (ObjectNode) e.data().deepCopy();
            int max = "roll".equals(hpMode) && formula != null
                    ? Math.max(1, ((Number) formula.roll().get("total")).intValue())
                    : e.data().path("hp").path("max").asInt(1);
            ObjectNode hp = data.putObject("hp");
            hp.put("current", max);
            hp.put("max", max);
            hp.put("temp", 0);
            UUID actorId = actors.createCopy(gameId, names.get(i), data, userId);
            // Hasta 5 por fila; las siguientes, debajo.
            double tx = left + (i % 5) * side, ty = top + (i / 5) * side;
            out.add(tokens.createLinked(gameId, userId, names.get(i), tx, ty, side, actorId, !hidden));
        }
        // Refuerzos en pleno combate: tiran iniciativa y entran en su sitio.
        if (initiative.inCombat(gameId)) {
            for (TokenDto t : out) {
                initiative.add(gameId, userId, new com.tuorg.vtt.initiative.InitiativeDtos.AddEntryRequest(null, null, t.id(), null));
            }
        }
        return out;
    }

    /** "Goblin" con "Goblin" y "Goblin 2" ya en la escena → "Goblin 3", "Goblin 4"… El nombre sin número cuenta como 1. */
    static List<String> numbered(String base, List<String> taken, int count) {
        int max = 0;
        for (String t : taken) {
            if (t.equals(base)) max = Math.max(max, 1);
            Matcher m = NUMBERED.matcher(t);
            if (m.matches() && m.group(1).equals(base) && m.group(2).length() < 9) max = Math.max(max, Integer.parseInt(m.group(2)));
        }
        List<String> out = new ArrayList<>(count);
        for (int i = 1; i <= count; i++) {
            String suffix = " " + (max + i);
            out.add((base.length() + suffix.length() > 200 ? base.substring(0, 200 - suffix.length()) : base) + suffix);
        }
        return out;
    }

    // ---------- validación ----------

    private static String name(String raw, boolean required) {
        if (raw == null || raw.isBlank()) {
            if (required) throw bad("El nombre es obligatorio.");
            return null;
        }
        if (raw.trim().length() > 200) throw bad("El nombre admite hasta 200 caracteres.");
        return raw.trim();
    }

    private static int size(Integer raw, int fallback) {
        if (raw == null) return fallback;
        if (raw < 1 || raw > 4) throw bad("El tamaño va de 1 a 4 casillas.");
        return raw;
    }

    private JsonNode data(JsonNode raw) {
        ObjectNode d = raw == null || !raw.isObject() ? json.createObjectNode() : (ObjectNode) raw.deepCopy();
        if (!d.has("schemaVersion")) d.put("schemaVersion", ActorDataValidator.SCHEMA_VERSION);
        ActorDataValidator.validate(d);
        return d;
    }

    private static double coord(Double v) {
        if (v == null) return 0;
        if (!Double.isFinite(v) || Math.abs(v) > 1_000_000) throw bad("Coordenadas no válidas.");
        return v;
    }

    private Entry map(ResultSet rs) throws SQLException {
        return new Entry(rs.getObject("id", UUID.class), rs.getString("name"), rs.getInt("size"),
                json.readTree(rs.getString("data")), rs.getLong("version"),
                rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant());
    }

    private static ApiException bad(String msg) { return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", msg); }

    private static ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No encontrado."); }
}
