package com.tuorg.vtt.actor;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.springframework.http.HttpStatus;

import com.tuorg.vtt.auth.ApiException;

import tools.jackson.databind.JsonNode;

/**
 * Valida el núcleo de {@code actors.data} v1 (PLAN-V2 §5.3). Los campos desconocidos se conservan; los conocidos
 * deben ser válidos. Límite de tamaño: 64 KB.
 */
public final class ActorDataValidator {

    public static final int SCHEMA_VERSION = 1;
    private static final int MAX_BYTES = 64 * 1024;
    private static final Set<String> ABILITIES = Set.of("str", "dex", "con", "int", "wis", "cha");
    private static final Set<String> SKILLS = Set.of("acrobatics", "animal_handling", "arcana", "athletics", "deception",
            "history", "insight", "intimidation", "investigation", "medicine", "nature", "perception", "performance",
            "persuasion", "religion", "sleight_of_hand", "stealth", "survival");
    private static final Set<String> PROFICIENCY = Set.of("none", "proficient", "expertise");

    private ActorDataValidator() {}

    public static void validate(JsonNode d) {
        List<String> errors = new ArrayList<>();
        if (d == null || !d.isObject()) throw fail(List.of("data: debe ser un objeto"));
        if (d.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw fail(List.of("data: supera 64 KB"));
        }
        if (d.path("schemaVersion").asInt(-1) != SCHEMA_VERSION) errors.add("data.schemaVersion: debe ser " + SCHEMA_VERSION);

        intIn(d, "level", 1, 20, errors);
        for (String f : List.of("class", "race", "background", "alignment")) text(d, f, 100, errors);
        intIn(d, "ac", 0, 40, errors);
        intIn(d, "speed", 0, 500, errors);
        intIn(d, "initiativeBonus", -20, 20, errors);
        intIn(d, "proficiencyBonus", 0, 10, errors);
        text(d, "notes", 10_000, errors);

        JsonNode abilities = d.path("abilities");
        if (!abilities.isMissingNode()) {
            if (!abilities.isObject()) errors.add("data.abilities: debe ser un objeto");
            else abilities.propertyNames().forEach(k -> {
                if (!ABILITIES.contains(k)) errors.add("data.abilities." + k + ": atributo desconocido");
                else intIn(abilities, k, 1, 30, errors, "data.abilities.");
            });
        }
        JsonNode saves = d.path("saves");
        if (!saves.isMissingNode()) {
            if (!saves.isObject()) errors.add("data.saves: debe ser un objeto");
            else saves.propertyNames().forEach(k -> {
                if (!ABILITIES.contains(k)) errors.add("data.saves." + k + ": atributo desconocido");
                else if (!saves.get(k).isBoolean()) errors.add("data.saves." + k + ": debe ser verdadero o falso");
            });
        }
        JsonNode skills = d.path("skills");
        if (!skills.isMissingNode()) {
            if (!skills.isObject()) errors.add("data.skills: debe ser un objeto");
            else skills.propertyNames().forEach(k -> {
                if (!SKILLS.contains(k)) errors.add("data.skills." + k + ": habilidad desconocida");
                else if (!skills.get(k).isString() || !PROFICIENCY.contains(skills.get(k).asString())) {
                    errors.add("data.skills." + k + ": debe ser none, proficient o expertise");
                }
            });
        }
        JsonNode hp = d.path("hp");
        if (!hp.isMissingNode()) {
            if (!hp.isObject()) errors.add("data.hp: debe ser un objeto");
            else {
                intIn(hp, "current", 0, 9999, errors, "data.hp.");
                intIn(hp, "max", 0, 9999, errors, "data.hp.");
                intIn(hp, "temp", 0, 9999, errors, "data.hp.");
                if (hp.path("current").isInt() && hp.path("max").isInt() && hp.path("current").asInt() > hp.path("max").asInt()) {
                    errors.add("data.hp.current: no puede superar el máximo");
                }
            }
        }
        JsonNode ds = d.path("deathSaves");
        if (!ds.isMissingNode()) {
            if (!ds.isObject()) errors.add("data.deathSaves: debe ser un objeto");
            else {
                intIn(ds, "successes", 0, 3, errors, "data.deathSaves.");
                intIn(ds, "failures", 0, 3, errors, "data.deathSaves.");
            }
        }
        list(d, "spells", errors, (item, path) -> {
            text(item, "name", 100, errors, path + ".", true);
            intIn(item, "level", 0, 9, errors, path + ".");
            if (item.has("prepared") && !item.get("prepared").isBoolean()) errors.add(path + ".prepared: debe ser verdadero o falso");
        });
        list(d, "inventory", errors, (item, path) -> {
            text(item, "name", 100, errors, path + ".", true);
            intIn(item, "qty", 0, 99_999, errors, path + ".");
        });
        monster(d.path("monster"), errors);
        if (!errors.isEmpty()) throw fail(errors);
    }

    /**
     * Bloque de estadísticas de criatura (bestiario y monstruos): textos del manual y acciones con tirada.
     * {@code hpFormula} y {@code damage} deben ser expresiones de dados válidas (p. ej. 2d6, 1d6+2).
     */
    private static void monster(JsonNode m, List<String> errors) {
        if (m.isMissingNode()) return;
        if (!m.isObject()) { errors.add("data.monster: debe ser un objeto"); return; }
        String p = "data.monster.";
        text(m, "meta", 200, errors, p, false);
        text(m, "description", 4000, errors, p, false);
        text(m, "cr", 10, errors, p, false);
        intIn(m, "xp", 0, 1_000_000, errors, p);
        text(m, "armorNote", 200, errors, p, false);
        text(m, "skillsText", 500, errors, p, false);
        text(m, "senses", 500, errors, p, false);
        text(m, "languages", 500, errors, p, false);
        text(m, "hpFormula", 30, errors, p, false);
        if (m.path("hpFormula").isString() && !m.get("hpFormula").asString().isBlank()
                && com.tuorg.vtt.dice.DiceExpression.parse(m.get("hpFormula").asString()) == null) {
            errors.add(p + "hpFormula: no es una expresión de dados válida (p. ej. 2d6+2)");
        }
        for (String field : List.of("traits", "actions")) {
            JsonNode arr = m.path(field);
            if (arr.isMissingNode()) continue;
            if (!arr.isArray() || arr.size() > 50) { errors.add(p + field + ": lista de hasta 50 elementos"); continue; }
            for (int i = 0; i < arr.size(); i++) {
                JsonNode it = arr.get(i);
                String ip = p + field + "[" + i + "].";
                if (!it.isObject()) { errors.add(ip.substring(0, ip.length() - 1) + ": debe ser un objeto"); continue; }
                text(it, "name", 100, errors, ip, true);
                text(it, "text", 2000, errors, ip, false);
                if ("actions".equals(field)) {
                    intIn(it, "attack", -20, 30, errors, ip);
                    text(it, "damage", 30, errors, ip, false);
                    if (it.path("damage").isString() && !it.get("damage").asString().isBlank()
                            && com.tuorg.vtt.dice.DiceExpression.parse(it.get("damage").asString()) == null) {
                        errors.add(ip + "damage: no es una expresión de dados válida (p. ej. 1d6+2)");
                    }
                }
            }
        }
    }

    /** JSON Merge Patch (RFC 7386): los objetos se fusionan, null borra la clave, lo demás reemplaza. */
    static JsonNode merge(JsonNode target, JsonNode patch, tools.jackson.databind.json.JsonMapper mapper) {
        if (!patch.isObject()) return patch;
        tools.jackson.databind.node.ObjectNode out = target != null && target.isObject()
                ? ((tools.jackson.databind.node.ObjectNode) target).deepCopy() : mapper.createObjectNode();
        patch.propertyNames().forEach(k -> {
            JsonNode v = patch.get(k);
            if (v.isNull()) out.remove(k);
            else out.set(k, merge(out.get(k), v, mapper));
        });
        return out;
    }

    private interface ItemCheck { void check(JsonNode item, String path); }

    private static void list(JsonNode d, String field, List<String> errors, ItemCheck each) {
        JsonNode arr = d.path(field);
        if (arr.isMissingNode()) return;
        if (!arr.isArray()) { errors.add("data." + field + ": debe ser una lista"); return; }
        if (arr.size() > 300) { errors.add("data." + field + ": máximo 300 elementos"); return; }
        for (int i = 0; i < arr.size(); i++) {
            if (!arr.get(i).isObject()) errors.add("data." + field + "[" + i + "]: debe ser un objeto");
            else each.check(arr.get(i), "data." + field + "[" + i + "]");
        }
    }

    private static void intIn(JsonNode o, String f, int min, int max, List<String> errors) { intIn(o, f, min, max, errors, "data."); }

    private static void intIn(JsonNode o, String f, int min, int max, List<String> errors, String prefix) {
        JsonNode v = o.path(f);
        if (v.isMissingNode()) return;
        if (!v.isInt() || v.asInt() < min || v.asInt() > max) errors.add(prefix + f + ": entero entre " + min + " y " + max);
    }

    private static void text(JsonNode o, String f, int max, List<String> errors) { text(o, f, max, errors, "data.", false); }

    private static void text(JsonNode o, String f, int max, List<String> errors, String prefix, boolean required) {
        JsonNode v = o.path(f);
        if (v.isMissingNode()) { if (required) errors.add(prefix + f + ": obligatorio"); return; }
        if (!v.isString() || v.asString().length() > max || (required && v.asString().isBlank())) {
            errors.add(prefix + f + ": texto de hasta " + max + " caracteres");
        }
    }

    private static ApiException fail(List<String> errors) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "La ficha no es válida.", java.util.Map.of("fields", errors));
    }
}
