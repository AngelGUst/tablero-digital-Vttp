package com.tuorg.vtt.actor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.tuorg.vtt.TestcontainersConfigurationHolder;
import com.tuorg.vtt.auth.RateLimiter;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Import(TestcontainersConfigurationHolder.class)
@SpringBootTest
@AutoConfigureMockMvc
class ActorTests {

    @Autowired MockMvc mvc;
    @Autowired RateLimiter limiter;
    final JsonMapper json = JsonMapper.builder().build();

    record U(String id, String token) {}
    record F(U master, U alice, U bob, U spec, String gid) {}

    @BeforeEach
    void clean() { limiter.reset(); }

    private U user() throws Exception {
        String u = "a" + UUID.randomUUID().toString().substring(0, 8);
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"%s\",\"email\":\"%s@x.com\",\"password\":\"correct-horse-1\"}".formatted(u, u)));
        MvcResult r = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"identifier\":\"%s\",\"password\":\"correct-horse-1\"}".formatted(u))).andReturn();
        JsonNode n = json.readTree(r.getResponse().getContentAsString());
        return new U(n.get("user").get("id").asString(), n.get("accessToken").asString());
    }

    private MvcResult call(MockHttpServletRequestBuilder req, U u, String body) throws Exception {
        req.header("Authorization", "Bearer " + u.token());
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(req).andReturn();
    }

    private JsonNode ok(MvcResult r) throws Exception {
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isLessThan(300);
        String c = r.getResponse().getContentAsString();
        return c.isEmpty() ? null : json.readTree(c);
    }

    private int st(MvcResult r) { return r.getResponse().getStatus(); }
    private JsonNode body(MvcResult r) throws Exception { return json.readTree(r.getResponse().getContentAsString()); }

    private F fixture() throws Exception {
        U m = user(), a = user(), b = user(), s = user();
        JsonNode g = ok(call(post("/api/v1/games"), m, "{\"name\":\"G\"}"));
        String code = g.get("inviteCode").asString();
        ok(call(post("/api/v1/games/join"), a, "{\"inviteCode\":\"%s\"}".formatted(code)));
        ok(call(post("/api/v1/games/join"), b, "{\"inviteCode\":\"%s\"}".formatted(code)));
        ok(call(post("/api/v1/games/join"), s, "{\"inviteCode\":\"%s\",\"role\":\"spectator\"}".formatted(code)));
        return new F(m, a, b, s, g.get("id").asString());
    }

    private static final String ARIA = """
            {"type":"pc","name":"Aria","data":{"level":3,"class":"Wizard","abilities":{"str":8,"dex":14,"con":12,"int":16,"wis":11,"cha":10},
             "hp":{"current":20,"max":20,"temp":0},"ac":13,"saves":{"int":true},"skills":{"arcana":"proficient"},
             "spells":[{"name":"Magic Missile","level":1,"prepared":true}],"inventory":[{"name":"Dagger","qty":2}],"notes":"secreto de Aria"}}""";
    private static final String GOBLIN = """
            {"type":"monster","name":"Goblin","data":{"hp":{"current":7,"max":7,"temp":0},"ac":15,"notes":"stat block secreto"}}""";

    @Test
    void creationRulesByRole() throws Exception {
        F f = fixture();
        JsonNode aria = ok(call(post("/api/v1/games/" + f.gid() + "/actors"), f.alice(), ARIA));
        assertThat(aria.get("ownerId").asString()).isEqualTo(f.alice().id()); // el dueño lo fija el servidor
        assertThat(aria.get("data").get("schemaVersion").asInt()).isEqualTo(1);
        // Un jugador no puede asignar la ficha a otro: sigue siendo suya.
        JsonNode other = ok(call(post("/api/v1/games/" + f.gid() + "/actors"), f.alice(),
                "{\"type\":\"pc\",\"name\":\"X\",\"ownerId\":\"%s\"}".formatted(f.bob().id())));
        assertThat(other.get("ownerId").asString()).isEqualTo(f.alice().id());

        assertThat(st(call(post("/api/v1/games/" + f.gid() + "/actors"), f.alice(), GOBLIN))).isEqualTo(403);
        assertThat(st(call(post("/api/v1/games/" + f.gid() + "/actors"), f.spec(), ARIA))).isEqualTo(403);
        assertThat(st(call(post("/api/v1/games/" + f.gid() + "/actors"), user(), ARIA))).isEqualTo(404);
        // El máster crea cualquier tipo y puede asignarla.
        JsonNode pc = ok(call(post("/api/v1/games/" + f.gid() + "/actors"), f.master(),
                "{\"type\":\"pc\",\"name\":\"Borin\",\"ownerId\":\"%s\"}".formatted(f.bob().id())));
        assertThat(pc.get("ownerId").asString()).isEqualTo(f.bob().id());
    }

    @Test
    void fieldVisibilityPerRole() throws Exception {
        F f = fixture();
        ok(call(post("/api/v1/games/" + f.gid() + "/actors"), f.alice(), ARIA));
        ok(call(post("/api/v1/games/" + f.gid() + "/actors"), f.master(), GOBLIN));
        String url = "/api/v1/games/" + f.gid() + "/actors";

        JsonNode mine = ok(call(get(url), f.alice(), null));        // dueña
        assertThat(mine.get("actors")).hasSize(2);
        assertThat(mine.get("actorsFull")).hasSize(1);               // solo su PJ
        assertThat(mine.get("actorsFull").get(0).get("data").get("notes").asString()).isEqualTo("secreto de Aria");

        JsonNode theirs = ok(call(get(url), f.bob(), null));        // otro jugador
        assertThat(theirs.get("actorsFull")).isEmpty();
        JsonNode ariaSummary = find(theirs.get("actors"), "Aria");
        assertThat(ariaSummary.get("hp").get("max").asInt()).isEqualTo(20); // HP y CA de los PJ del grupo son públicos
        assertThat(ariaSummary.get("ac").asInt()).isEqualTo(13);
        assertThat(ariaSummary.has("data")).isFalse();                      // ni notas ni conjuros ni inventario
        assertThat(theirs.toString()).doesNotContain("secreto de Aria").doesNotContain("stat block secreto");
        JsonNode goblin = find(theirs.get("actors"), "Goblin");
        assertThat(goblin.get("hp").get("current").asInt()).isEqualTo(7);   // por defecto showMonsterHp = true
        assertThat(goblin.get("ac").isNull()).isTrue();                     // la CA de un monstruo, nunca

        assertThat(ok(call(get(url), f.spec(), null)).get("actorsFull")).isEmpty();
        assertThat(ok(call(get(url), f.master(), null)).get("actorsFull")).hasSize(2);

        // Con showMonsterHp = false el HP del monstruo desaparece del resumen.
        ok(call(patch("/api/v1/games/" + f.gid()), f.master(), "{\"settings\":{\"showMonsterHp\":false}}"));
        assertThat(find(ok(call(get(url), f.bob(), null)).get("actors"), "Goblin").get("hp").isNull()).isTrue();

        // GET individual: un ajeno ve el resumen; el dueño la ficha; nadie de fuera, nada.
        String ariaId = find(theirs.get("actors"), "Aria").get("id").asString();
        assertThat(ok(call(get("/api/v1/actors/" + ariaId), f.bob(), null)).has("data")).isFalse();
        assertThat(ok(call(get("/api/v1/actors/" + ariaId), f.alice(), null)).has("data")).isTrue();
        assertThat(st(call(get("/api/v1/actors/" + ariaId), user(), null))).isEqualTo(404);
        String goblinId = find(theirs.get("actors"), "Goblin").get("id").asString();
        assertThat(ok(call(get("/api/v1/actors/" + goblinId), f.alice(), null)).has("data")).isFalse();
    }

    @Test
    void mergePatchVersionAndValidation() throws Exception {
        F f = fixture();
        JsonNode aria = ok(call(post("/api/v1/games/" + f.gid() + "/actors"), f.alice(), ARIA));
        String id = aria.get("id").asString();
        long v = aria.get("version").asLong();

        JsonNode u = ok(call(patch("/api/v1/actors/" + id), f.alice(),
                "{\"version\":%d,\"data\":{\"hp\":{\"current\":11},\"notes\":null,\"inventory\":[{\"name\":\"Staff\",\"qty\":1}]}}".formatted(v)));
        assertThat(u.get("version").asLong()).isEqualTo(v + 1);
        assertThat(u.get("data").get("hp").get("current").asInt()).isEqualTo(11);
        assertThat(u.get("data").get("hp").get("max").asInt()).isEqualTo(20);        // fusionado, no reemplazado
        assertThat(u.get("data").has("notes")).isFalse();                            // null borra la clave
        assertThat(u.get("data").get("inventory")).hasSize(1);                       // las listas se reemplazan
        assertThat(u.get("data").get("class").asString()).isEqualTo("Wizard");        // lo no tocado se conserva

        // Versión vieja -> 409 con la ficha actual.
        MvcResult stale = call(patch("/api/v1/actors/" + id), f.alice(), "{\"version\":%d,\"name\":\"Otra\"}".formatted(v));
        assertThat(st(stale)).isEqualTo(409);
        assertThat(body(stale).get("current").get("version").asLong()).isEqualTo(v + 1);

        // Validación del núcleo, con la lista de campos.
        MvcResult bad = call(patch("/api/v1/actors/" + id), f.alice(),
                "{\"version\":%d,\"data\":{\"abilities\":{\"str\":31},\"skills\":{\"volar\":\"proficient\"},\"hp\":{\"current\":50}}}".formatted(v + 1));
        assertThat(st(bad)).isEqualTo(400);
        assertThat(body(bad).get("fields").toString()).contains("abilities.str").contains("volar").contains("current");
        assertThat(st(call(patch("/api/v1/actors/" + id), f.alice(), "{\"version\":%d,\"data\":{\"level\":99}}".formatted(v + 1)))).isEqualTo(400);

        // Permisos de edición.
        assertThat(st(call(patch("/api/v1/actors/" + id), f.bob(), "{\"version\":%d,\"name\":\"Hack\"}".formatted(v + 1)))).isEqualTo(403);
        assertThat(st(call(patch("/api/v1/actors/" + id), f.alice(), "{\"version\":%d,\"ownerId\":\"%s\"}".formatted(v + 1, f.bob().id())))).isEqualTo(403);
        JsonNode moved = ok(call(patch("/api/v1/actors/" + id), f.master(), "{\"version\":%d,\"ownerId\":\"%s\"}".formatted(v + 1, f.bob().id())));
        assertThat(moved.get("ownerId").asString()).isEqualTo(f.bob().id());
        assertThat(st(call(patch("/api/v1/actors/" + id), f.master(), "{\"version\":%d,\"ownerId\":\"%s\"}".formatted(v + 2, f.spec().id())))).isEqualTo(400);
    }

    @Test
    void deleteRulesAndTokenLinkIsCleared() throws Exception {
        F f = fixture();
        String aria = ok(call(post("/api/v1/games/" + f.gid() + "/actors"), f.alice(), ARIA)).get("id").asString();
        String goblin = ok(call(post("/api/v1/games/" + f.gid() + "/actors"), f.master(), GOBLIN)).get("id").asString();
        String token = ok(call(post("/api/v1/games/" + f.gid() + "/tokens"), f.master(), "{\"name\":\"Aria\"}")).get("id").asString();
        assertThat(ok(call(patch("/api/v1/tokens/" + token), f.master(), "{\"actorId\":\"%s\"}".formatted(aria))).get("actorId").asString()).isEqualTo(aria);
        assertThat(st(call(patch("/api/v1/tokens/" + token), f.master(), "{\"actorId\":\"%s\"}".formatted(UUID.randomUUID())))).isEqualTo(400);

        assertThat(st(call(delete("/api/v1/actors/" + goblin), f.alice(), null))).isEqualTo(403);
        assertThat(st(call(delete("/api/v1/actors/" + aria), f.bob(), null))).isEqualTo(403);
        assertThat(st(call(delete("/api/v1/actors/" + aria), f.alice(), null))).isEqualTo(204);
        JsonNode state = ok(call(get("/api/v1/games/" + f.gid() + "/state"), f.master(), null));
        assertThat(state.get("tokens").get(0).get("actorId").isNull()).isTrue();
        assertThat(state.get("actors")).hasSize(1);
        assertThat(st(call(get("/api/v1/actors/" + aria), f.master(), null))).isEqualTo(404);
    }

    @Test
    void duplicateTokenCopiesMonsterSheetButNotPc() throws Exception {
        F f = fixture();
        String gob = ok(call(post("/api/v1/games/" + f.gid() + "/actors"), f.master(), GOBLIN)).get("id").asString();
        ok(call(patch("/api/v1/actors/" + gob), f.master(), "{\"version\":0,\"data\":{\"hp\":{\"current\":2}}}"));
        JsonNode tok = ok(call(post("/api/v1/games/" + f.gid() + "/tokens"), f.master(), "{\"name\":\"Goblin\",\"x\":70,\"y\":140}"));
        String tid = tok.get("id").asString();
        ok(call(patch("/api/v1/tokens/" + tid), f.master(), "{\"actorId\":\"%s\"}".formatted(gob)));

        JsonNode d1 = ok(call(post("/api/v1/tokens/" + tid + "/duplicate"), f.master(), null));
        assertThat(d1.get("name").asString()).isEqualTo("Goblin 2");
        assertThat(d1.get("x").asDouble()).isEqualTo(140); // a la derecha del original
        String copy = d1.get("actorId").asString();
        assertThat(copy).isNotEqualTo(gob);
        JsonNode copied = ok(call(get("/api/v1/actors/" + copy), f.master(), null));
        assertThat(copied.get("type").asString()).isEqualTo("monster");
        assertThat(copied.get("hp").get("current").asInt()).isEqualTo(7); // PG al máximo, independiente del original
        assertThat(copied.get("data").get("notes").asString()).isEqualTo("stat block secreto");
        // Duplicar el duplicado sigue la numeración.
        assertThat(ok(call(post("/api/v1/tokens/" + d1.get("id").asString() + "/duplicate"), f.master(), null))
                .get("name").asString()).isEqualTo("Goblin 3");

        // Un PJ no se copia: el duplicado sigue vinculado a la misma ficha.
        String aria = ok(call(post("/api/v1/games/" + f.gid() + "/actors"), f.alice(), ARIA)).get("id").asString();
        ok(call(patch("/api/v1/tokens/" + tid), f.master(), "{\"actorId\":\"%s\"}".formatted(aria)));
        assertThat(ok(call(post("/api/v1/tokens/" + tid + "/duplicate"), f.master(), null)).get("actorId").asString()).isEqualTo(aria);

        assertThat(st(call(post("/api/v1/tokens/" + tid + "/duplicate"), f.alice(), null))).isEqualTo(403);
        assertThat(st(call(post("/api/v1/tokens/" + tid + "/duplicate"), user(), null))).isEqualTo(404);
    }

    @Test
    void deletingADuplicatedTokenDeletesItsCopiedSheetButNotHandMadeOnes() throws Exception {
        F f = fixture();
        String gob = ok(call(post("/api/v1/games/" + f.gid() + "/actors"), f.master(), GOBLIN)).get("id").asString();
        String tid = ok(call(post("/api/v1/games/" + f.gid() + "/tokens"), f.master(), "{\"name\":\"Goblin\"}")).get("id").asString();
        ok(call(patch("/api/v1/tokens/" + tid), f.master(), "{\"actorId\":\"%s\"}".formatted(gob)));
        JsonNode d1 = ok(call(post("/api/v1/tokens/" + tid + "/duplicate"), f.master(), null));
        String copy = d1.get("actorId").asString();

        // Mientras otro token use la copia, la ficha se queda.
        String other = ok(call(post("/api/v1/games/" + f.gid() + "/tokens"), f.master(), "{\"name\":\"Otro\"}")).get("id").asString();
        ok(call(patch("/api/v1/tokens/" + other), f.master(), "{\"actorId\":\"%s\"}".formatted(copy)));
        assertThat(st(call(delete("/api/v1/tokens/" + d1.get("id").asString()), f.master(), null))).isEqualTo(204);
        assertThat(st(call(get("/api/v1/actors/" + copy), f.master(), null))).isEqualTo(200);

        // Al borrar el último token que la usa, la copia se borra.
        assertThat(st(call(delete("/api/v1/tokens/" + other), f.master(), null))).isEqualTo(204);
        assertThat(st(call(get("/api/v1/actors/" + copy), f.master(), null))).isEqualTo(404);

        // La ficha hecha a mano sobrevive a su último token.
        assertThat(st(call(delete("/api/v1/tokens/" + tid), f.master(), null))).isEqualTo(204);
        assertThat(st(call(get("/api/v1/actors/" + gob), f.master(), null))).isEqualTo(200);
    }

    @Test
    void tokenSizeAndConditions() throws Exception {
        F f = fixture();
        JsonNode tok = ok(call(post("/api/v1/games/" + f.gid() + "/tokens"), f.master(), "{\"name\":\"Ogro\"}"));
        String tid = tok.get("id").asString();
        JsonNode big = ok(call(patch("/api/v1/tokens/" + tid), f.master(),
                "{\"width\":140,\"height\":140,\"conditions\":[\"prone\",\"poisoned\",\"prone\"]}"));
        assertThat(big.get("width").asDouble()).isEqualTo(140);
        assertThat(big.get("conditions").toString()).isEqualTo("[\"poisoned\",\"prone\"]"); // sin duplicados y ordenadas
        assertThat(big.get("version").asLong()).isGreaterThan(tok.get("version").asLong());
        assertThat(st(call(patch("/api/v1/tokens/" + tid), f.master(), "{\"conditions\":[\"borracho\"]}"))).isEqualTo(400);
        assertThat(st(call(patch("/api/v1/tokens/" + tid), f.master(), "{\"width\":5}"))).isEqualTo(400);
        assertThat(st(call(patch("/api/v1/tokens/" + tid), f.alice(), "{\"conditions\":[\"prone\"]}"))).isEqualTo(403);
        // El duplicado conserva tamaño y condiciones.
        JsonNode copy = ok(call(post("/api/v1/tokens/" + tid + "/duplicate"), f.master(), null));
        assertThat(copy.get("width").asDouble()).isEqualTo(140);
        assertThat(copy.get("conditions").size()).isEqualTo(2);
    }

    @Test
    void initiativeIsRolledWhenNoValueIsGiven() throws Exception {
        F f = fixture();
        // DES 18 (+4) y bono +2: el resultado está entre 7 y 26.
        String quick = ok(call(post("/api/v1/games/" + f.gid() + "/actors"), f.master(),
                "{\"type\":\"npc\",\"name\":\"Rápida\",\"data\":{\"abilities\":{\"dex\":18},\"initiativeBonus\":2}}")).get("id").asString();
        String tid = ok(call(post("/api/v1/games/" + f.gid() + "/tokens"), f.master(), "{\"name\":\"Rápida\"}")).get("id").asString();
        ok(call(patch("/api/v1/tokens/" + tid), f.master(), "{\"actorId\":\"%s\"}".formatted(quick)));
        for (int i = 0; i < 20; i++) {
            JsonNode byToken = ok(call(post("/api/v1/games/" + f.gid() + "/initiative"), f.master(), "{\"tokenId\":\"%s\"}".formatted(tid)));
            assertThat(byToken.get("value").asInt()).isBetween(7, 26);
            ok(call(delete("/api/v1/initiative/" + byToken.get("id").asString()), f.master(), null));
        }
        JsonNode byActor = ok(call(post("/api/v1/games/" + f.gid() + "/initiative"), f.master(), "{\"actorId\":\"%s\",\"name\":\"R\"}".formatted(quick)));
        assertThat(byActor.get("value").asInt()).isBetween(7, 26);
        JsonNode plain = ok(call(post("/api/v1/games/" + f.gid() + "/initiative"), f.master(), "{\"name\":\"Sin ficha\"}"));
        assertThat(plain.get("value").asInt()).isBetween(1, 20);
        // Con valor explícito se respeta.
        assertThat(ok(call(post("/api/v1/games/" + f.gid() + "/initiative"), f.master(), "{\"name\":\"Fijo\",\"value\":12}"))
                .get("value").asInt()).isEqualTo(12);
    }

    private JsonNode find(JsonNode arr, String name) {
        for (JsonNode n : arr) if (name.equals(n.get("name").asString())) return n;
        throw new AssertionError("no está " + name);
    }
}
