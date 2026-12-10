package com.tuorg.vtt.actor;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.tuorg.vtt.actor.ActorDtos.*;
import com.tuorg.vtt.auth.ApiException;
import com.tuorg.vtt.game.GameService;
import com.tuorg.vtt.token.TokenService;
import com.tuorg.vtt.ws.GameEvents;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Fichas (actores). Visibilidad por campo según permissions.md §4.2: el resumen público lleva HP/CA de los PJ,
 * y de PNJ/monstruos solo el HP si {@code settings.showMonsterHp} (por defecto sí); la ficha completa solo la ven
 * el máster y el dueño de un PJ. Los datos que un rol no puede ver NO se serializan.
 */
@Service
public class ActorService {

    private record Row(UUID id, UUID gameId, UUID ownerId, String type, String name, String imageKey, JsonNode data,
                       int schemaVersion, long version, Instant createdAt, Instant updatedAt) {}

    private static final String COLS = "id, game_id, owner_id, type, name, image_key, data::text AS data, data_schema_version, version, created_at, updated_at";

    private final JdbcClient jdbc;
    private final GameService games;
    private final GameEvents events;
    private final TokenService tokens;
    private final JsonMapper json;
    private final com.tuorg.vtt.dice.DiceService dice;

    public ActorService(JdbcClient jdbc, GameService games, GameEvents events, TokenService tokens, JsonMapper json,
                        com.tuorg.vtt.dice.DiceService dice) {
        this.dice = dice;
        this.jdbc = jdbc;
        this.games = games;
        this.events = events;
        this.tokens = tokens;
        this.json = json;
    }

    // ---------- lectura ----------

    public ActorList list(UUID gameId, UUID userId) {
        String role = games.roleOf(gameId, userId); // 404 si no es miembro
        return list(gameId, userId, role);
    }

    /** También la usa el snapshot (§8.2): resúmenes de todos y fichas completas visibles para el usuario. */
    public ActorList list(UUID gameId, UUID userId, String role) {
        boolean master = "master".equals(role);
        boolean showHp = showMonsterHp(gameId);
        List<Row> rows = jdbc.sql("SELECT " + COLS + " FROM vtt.actors WHERE game_id = :g ORDER BY name, created_at")
                .param("g", gameId).query((rs, n) -> row(rs)).list();
        List<ActorSummary> summaries = new ArrayList<>();
        List<ActorFull> full = new ArrayList<>();
        for (Row r : rows) {
            summaries.add(summary(r, master, showHp));
            if (canSeeFull(r, userId, master)) full.add(full(r, master, showHp));
        }
        return new ActorList(summaries, full);
    }

    /** Ficha completa si el usuario puede verla; si no, el resumen. 404 si no es miembro o no existe. */
    public Object get(UUID actorId, UUID userId) {
        Row r = find(actorId);
        String role = games.roleOf(r.gameId(), userId);
        boolean master = "master".equals(role);
        boolean showHp = showMonsterHp(r.gameId());
        return canSeeFull(r, userId, master) ? full(r, master, showHp) : summary(r, master, showHp);
    }

    // ---------- escritura ----------

    @Transactional
    public ActorFull create(UUID gameId, UUID userId, CreateActorRequest req) {
        String role = games.roleOf(gameId, userId);
        boolean master = "master".equals(role);
        if ("spectator".equals(role)) throw forbidden("Un espectador no puede crear fichas.");
        if (!master && !"pc".equals(req.type())) throw forbidden("Solo el máster puede crear PNJ y monstruos.");

        UUID owner = userId; // un jugador siempre es dueño de lo que crea
        if (master) {
            owner = req.ownerId();
            if (owner != null) requireOwnerCandidate(gameId, owner);
            else if ("pc".equals(req.type())) owner = null; // PJ sin asignar todavía
        }
        JsonNode data = req.data() == null ? defaultData(req.name()) : withSchemaVersion(req.data());
        ActorDataValidator.validate(data);

        UUID id = jdbc.sql("""
                INSERT INTO vtt.actors (game_id, owner_id, type, name, image_key, data, data_schema_version)
                VALUES (:g, :o, :t, :n, :i, CAST(:d AS jsonb), :sv) RETURNING id
                """).param("g", gameId).param("o", owner).param("t", req.type()).param("n", req.name().trim())
                .param("i", req.imageKey()).param("d", data.toString()).param("sv", ActorDataValidator.SCHEMA_VERSION)
                .query(UUID.class).single();
        publishUpdated(find(id), userId);
        return (ActorFull) get(id, userId);
    }

    @Transactional
    public ActorFull update(UUID actorId, UUID userId, UpdateActorRequest req) {
        Row r = find(actorId);
        String role = games.roleOf(r.gameId(), userId);
        boolean master = "master".equals(role);
        boolean ownsPc = "pc".equals(r.type()) && userId.equals(r.ownerId());
        if (!master && !ownsPc) throw forbidden("No puedes editar esta ficha.");
        if (req.ownerId() != null && !master) throw forbidden("Solo el máster puede cambiar el dueño.");
        if (req.ownerId() != null) requireOwnerCandidate(r.gameId(), req.ownerId());

        JsonNode data = r.data();
        if (req.data() != null) {
            data = ActorDataValidator.merge(r.data(), req.data(), json);
            data = withSchemaVersion(data);
            ActorDataValidator.validate(data);
        }
        int updated = jdbc.sql("""
                UPDATE vtt.actors SET name = COALESCE(:n, name), image_key = COALESCE(:i, image_key),
                       owner_id = COALESCE(:o, owner_id), data = CAST(:d AS jsonb), version = version + 1
                WHERE id = :id AND version = :v
                """).param("n", req.name() == null ? null : req.name().trim()).param("i", req.imageKey())
                .param("o", req.ownerId()).param("d", data.toString()).param("id", actorId).param("v", req.version()).update();
        if (updated == 0) { // alguien editó antes: se devuelve la ficha actual para resolver el conflicto
            throw new ApiException(HttpStatus.CONFLICT, "STALE_VERSION", "La ficha cambió mientras la editabas.",
                    ActorDtos.conflict(get(actorId, userId)));
        }
        Row after = find(actorId);
        if (req.ownerId() != null) tokens.actorChanged(actorId, after.ownerId(), false);
        publishUpdated(after, userId);
        return full(after, master, showMonsterHp(after.gameId()));
    }

    // ---------- combate ágil: PG y salvaciones contra muerte ----------

    /**
     * Daño, curación o PG temporales, aplicados en el servidor sobre el valor actual (sin {@code version}: dos personas
     * pueden dar daño a la vez sin pisarse). El daño gasta primero los temporales. Un PJ que cae a 0 empieza a hacer
     * salvaciones contra muerte; el daño a 0 PG suma fallos (2 si es crítico); si el daño sobrante iguala el máximo,
     * muere en el acto.
     */
    @Transactional
    public ActorFull applyHp(UUID actorId, UUID userId, HpRequest req) {
        Row r = lockForCombat(actorId, userId);
        tools.jackson.databind.node.ObjectNode data = (tools.jackson.databind.node.ObjectNode) r.data().deepCopy();
        if (!(data.get("hp") instanceof tools.jackson.databind.node.ObjectNode hp) || !hp.path("max").isInt()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "NO_HP", "La ficha no tiene puntos de golpe máximos.");
        }
        int max = hp.path("max").asInt(), current = hp.path("current").asInt(max), temp = hp.path("temp").asInt(0);
        int amount = req.amount();
        boolean pc = "pc".equals(r.type());
        switch (req.kind()) {
            case "temp" -> temp = amount; // no se suman: se elige el nuevo valor
            case "heal" -> {
                if (amount > 0) {
                    if (current == 0) data.remove("deathSaves"); // vuelve en sí
                    current = Math.min(max, current + amount);
                }
            }
            default -> { // damage
                int absorbed = Math.min(temp, amount);
                temp -= absorbed;
                int rest = amount - absorbed;
                if (rest > 0 && current > 0) {
                    int overflow = rest - current;
                    current = Math.max(0, current - rest);
                    if (current == 0 && pc) setDeathSaves(data, 0, overflow >= max ? 3 : 0);
                } else if (rest > 0 && pc) { // ya estaba a 0
                    int[] ds = deathSaves(data);
                    if (ds[1] < 3) setDeathSaves(data, ds[0] >= 3 ? 0 : ds[0], rest >= max ? 3 : ds[1] + (Boolean.TRUE.equals(req.critical()) ? 2 : 1));
                }
            }
        }
        hp.put("current", current);
        hp.put("temp", temp);
        return saveCombat(r, data, userId);
    }

    /** Salvación contra muerte: d20 público; 10+ éxito, 1 dos fallos, 20 recupera 1 PG. Tres éxitos: estable. */
    @Transactional
    public ActorFull deathSave(UUID actorId, UUID userId, String mode) {
        Row r = lockForCombat(actorId, userId);
        tools.jackson.databind.node.ObjectNode data = (tools.jackson.databind.node.ObjectNode) r.data().deepCopy();
        int[] ds = deathSaves(data);
        if (!"pc".equals(r.type()) || data.path("hp").path("current").asInt(1) != 0 || ds[0] >= 3 || ds[1] >= 3) {
            throw new ApiException(HttpStatus.CONFLICT, "NOT_DYING", "Solo un personaje a 0 PG, ni estable ni muerto, hace salvaciones contra muerte.");
        }
        String m = mode == null || "normal".equals(mode) ? null : mode;
        if (m != null && !m.equals("advantage") && !m.equals("disadvantage")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Modo de tirada no válido.");
        }
        var expr = com.tuorg.vtt.dice.DiceExpression.parse("d20");
        Map<String, Object> result = m == null ? expr.roll() : expr.rollWith(m);
        int d20 = ((Number) result.get("total")).intValue();
        if (d20 == 20) {
            data.remove("deathSaves");
            ((tools.jackson.databind.node.ObjectNode) data.get("hp")).put("current", 1);
        } else if (d20 == 1) setDeathSaves(data, ds[0], Math.min(3, ds[1] + 2));
        else if (d20 >= 10) setDeathSaves(data, ds[0] + 1, ds[1]);
        else setDeathSaves(data, ds[0], ds[1] + 1);
        dice.logPublic(r.gameId(), userId, actorId, "d20 (salvación contra muerte)", result);
        return saveCombat(r, data, userId);
    }

    /** El máster o el dueño del PJ; bloquea la fila para aplicar cambios sobre el valor actual. */
    private Row lockForCombat(UUID actorId, UUID userId) {
        Row r = find(actorId);
        String role = games.roleOf(r.gameId(), userId);
        if (!"master".equals(role) && !("pc".equals(r.type()) && userId.equals(r.ownerId()))) {
            throw forbidden("No puedes cambiar los PG de esta ficha.");
        }
        jdbc.sql("SELECT id FROM vtt.actors WHERE id = :a FOR UPDATE").param("a", actorId).query(UUID.class).single();
        return find(actorId);
    }

    private ActorFull saveCombat(Row r, JsonNode data, UUID userId) {
        ActorDataValidator.validate(data);
        jdbc.sql("UPDATE vtt.actors SET data = CAST(:d AS jsonb), version = version + 1 WHERE id = :id")
                .param("d", data.toString()).param("id", r.id()).update();
        Row after = find(r.id());
        publishUpdated(after, userId);
        return full(after, "master".equals(games.roleOf(r.gameId(), userId)), showMonsterHp(r.gameId()));
    }

    private static int[] deathSaves(JsonNode data) {
        JsonNode d = data.path("deathSaves");
        return new int[] { d.path("successes").asInt(0), d.path("failures").asInt(0) };
    }

    private static void setDeathSaves(tools.jackson.databind.node.ObjectNode data, int successes, int failures) {
        data.putObject("deathSaves").put("successes", Math.min(3, successes)).put("failures", Math.min(3, failures));
    }

    @Transactional
    public void delete(UUID actorId, UUID userId) {
        Row r = find(actorId);
        String role = games.roleOf(r.gameId(), userId);
        boolean master = "master".equals(role);
        if (!master && !("pc".equals(r.type()) && userId.equals(r.ownerId()))) throw forbidden("No puedes borrar esta ficha.");
        List<UUID> linked = jdbc.sql("SELECT id FROM vtt.tokens WHERE actor_id = :a").param("a", actorId).query(UUID.class).list();
        jdbc.sql("DELETE FROM vtt.actors WHERE id = :a").param("a", actorId).update(); // tokens e iniciativa: actor_id -> NULL
        tokens.actorChanged(actorId, null, true);
        events.publishAfterCommit(r.gameId(), "actors", "ACTOR_DELETED", null, userId.toString(), null, Map.of("actorId", actorId));
        for (UUID t : linked) tokens.republishUpdated(r.gameId(), t, userId); // §7.12: TOKEN_UPDATED de los vinculados
    }

    /**
     * Copia la ficha de PNJ o monstruo de un token que se duplica, con los PG al máximo: cada copia lleva su propia
     * vida. Una ficha de PJ no se copia (el duplicado sigue vinculado a ella). Solo máster.
     */
    @Transactional
    public UUID copyForToken(UUID actorId, String name, UUID userId) {
        Row r = find(actorId);
        if (!"master".equals(games.roleOf(r.gameId(), userId))) throw forbidden("Solo el máster puede duplicar tokens.");
        if ("pc".equals(r.type())) return actorId;
        JsonNode data = r.data().deepCopy();
        if (data.path("hp") instanceof tools.jackson.databind.node.ObjectNode hp && hp.path("max").isInt()) {
            hp.put("current", hp.get("max").asInt());
            hp.put("temp", 0);
        }
        UUID id = jdbc.sql("""
                INSERT INTO vtt.actors (game_id, owner_id, type, name, image_key, data, data_schema_version, token_copy)
                VALUES (:g, :o, :t, :n, :i, CAST(:d AS jsonb), :sv, true) RETURNING id
                """).param("g", r.gameId()).param("o", r.ownerId()).param("t", r.type()).param("n", name)
                .param("i", r.imageKey()).param("d", data.toString()).param("sv", r.schemaVersion())
                .query(UUID.class).single();
        publishUpdated(find(id), userId);
        return id;
    }

    /**
     * Crea la ficha de monstruo de una criatura sacada del bestiario. Es una copia propia (token_copy): se borra con
     * su último token, igual que las de duplicar. Solo máster.
     */
    @Transactional
    public UUID createCopy(UUID gameId, String name, JsonNode data, UUID userId) {
        if (!"master".equals(games.roleOf(gameId, userId))) throw forbidden("Solo el máster puede añadir criaturas.");
        JsonNode d = withSchemaVersion(data.deepCopy());
        ActorDataValidator.validate(d);
        UUID id = jdbc.sql("""
                INSERT INTO vtt.actors (game_id, type, name, data, data_schema_version, token_copy)
                VALUES (:g, 'monster', :n, CAST(:d AS jsonb), :sv, true) RETURNING id
                """).param("g", gameId).param("n", name).param("d", d.toString())
                .param("sv", ActorDataValidator.SCHEMA_VERSION).query(UUID.class).single();
        publishUpdated(find(id), userId);
        return id;
    }

    /**
     * Borra la ficha si se creó al duplicar un token y ya no la usa ningún token. Las fichas hechas a mano
     * se conservan aunque se borre su último token (el máster puede reutilizarlas).
     */
    @Transactional
    public void deleteCopyIfUnused(UUID actorId, UUID userId) {
        Boolean orphanCopy = jdbc.sql("""
                SELECT a.token_copy AND NOT EXISTS (SELECT 1 FROM vtt.tokens t WHERE t.actor_id = a.id)
                FROM vtt.actors a WHERE a.id = :a
                """).param("a", actorId).query(Boolean.class).optional().orElse(false);
        if (Boolean.TRUE.equals(orphanCopy)) delete(actorId, userId);
    }

    // ---------- eventos ----------

    /** ACTOR_UPDATED con variante pública (resumen) y dm (resumen + ficha completa), §5.1.2 y §7.12. */
    private void publishUpdated(Row r, UUID userId) {
        boolean showHp = showMonsterHp(r.gameId());
        Map<String, Object> pub = new LinkedHashMap<>();
        pub.put("audience", "public");
        pub.put("actorId", r.id());
        pub.put("summary", summary(r, false, showHp));
        events.publishAfterCommit(r.gameId(), "actors", "ACTOR_UPDATED", null, userId.toString(), r.version(), pub);

        Map<String, Object> dm = new LinkedHashMap<>();
        dm.put("audience", "dm");
        dm.put("actorId", r.id());
        dm.put("summary", summary(r, true, showHp));
        dm.put("full", full(r, true, showHp));
        events.publishAfterCommit(r.gameId(), "dm", "ACTOR_UPDATED", null, userId.toString(), r.version(), dm);
    }

    // ---------- proyecciones ----------

    private ActorSummary summary(Row r, boolean master, boolean showMonsterHp) {
        boolean pc = "pc".equals(r.type());
        Hp hp = master || pc || showMonsterHp ? hp(r.data()) : null;
        Integer ac = master || pc ? ac(r.data()) : null; // la CA de un monstruo nunca llega a los jugadores
        return new ActorSummary(r.id(), r.type(), r.name(), r.imageKey(), hp, ac, r.version(), r.updatedAt());
    }

    private ActorFull full(Row r, boolean master, boolean showMonsterHp) {
        ActorSummary s = summary(r, master, showMonsterHp);
        return new ActorFull(s.id(), s.type(), s.name(), s.imageKey(), s.hp(), s.ac(), s.version(), s.updatedAt(),
                r.ownerId(), r.schemaVersion(), r.data(), r.createdAt());
    }

    private static boolean canSeeFull(Row r, UUID userId, boolean master) {
        return master || ("pc".equals(r.type()) && userId.equals(r.ownerId()));
    }

    private static Hp hp(JsonNode data) {
        JsonNode h = data.path("hp");
        if (!h.isObject()) return null;
        return new Hp(h.path("current").asInt(0), h.path("max").asInt(0), h.path("temp").asInt(0));
    }

    private static Integer ac(JsonNode data) { return data.path("ac").isInt() ? data.get("ac").asInt() : null; }

    // ---------- utilidades ----------

    private Row find(UUID actorId) {
        return jdbc.sql("SELECT " + COLS + " FROM vtt.actors WHERE id = :a").param("a", actorId)
                .query((rs, n) -> row(rs)).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No encontrado."));
    }

    private Row row(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Row(rs.getObject("id", UUID.class), rs.getObject("game_id", UUID.class), rs.getObject("owner_id", UUID.class),
                rs.getString("type"), rs.getString("name"), rs.getString("image_key"), json.readTree(rs.getString("data")),
                rs.getInt("data_schema_version"), rs.getLong("version"), rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant());
    }

    private boolean showMonsterHp(UUID gameId) {
        return jdbc.sql("SELECT COALESCE((settings->>'showMonsterHp')::boolean, true) FROM vtt.games WHERE id = :g")
                .param("g", gameId).query(Boolean.class).single();
    }

    private void requireOwnerCandidate(UUID gameId, UUID ownerId) {
        String r;
        try { r = games.roleOf(gameId, ownerId); }
        catch (ApiException ex) { throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "El dueño no es miembro de la partida."); }
        if ("spectator".equals(r)) throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Un espectador no puede ser dueño de una ficha.");
    }

    private JsonNode defaultData(String name) {
        var o = json.createObjectNode();
        o.put("schemaVersion", ActorDataValidator.SCHEMA_VERSION);
        o.put("level", 1);
        return o;
    }

    private JsonNode withSchemaVersion(JsonNode data) {
        if (data.isObject() && !data.has("schemaVersion")) ((tools.jackson.databind.node.ObjectNode) data).put("schemaVersion", ActorDataValidator.SCHEMA_VERSION);
        return data;
    }

    private static ApiException forbidden(String msg) { return new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", msg); }
}
