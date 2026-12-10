package com.tuorg.vtt.initiative;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.messaging.converter.JacksonJsonMessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import com.tuorg.vtt.TestcontainersConfigurationHolder;
import com.tuorg.vtt.auth.RateLimiter;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Import(TestcontainersConfigurationHolder.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
class InitiativeTests {

    @LocalServerPort int port;
    @Autowired MockMvc mvc;
    @Autowired RateLimiter limiter;
    final JsonMapper json = JsonMapper.builder().build();

    record U(String id, String token) {}
    record F(U master, U player, String gid) {}

    @BeforeEach
    void clean() { limiter.reset(); }

    private U user() throws Exception {
        String u = "i" + UUID.randomUUID().toString().substring(0, 8);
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

    private F fixture() throws Exception {
        U m = user(), p = user();
        JsonNode g = ok(call(post("/api/v1/games"), m, "{\"name\":\"G\"}"));
        ok(call(post("/api/v1/games/join"), p, "{\"inviteCode\":\"%s\"}".formatted(g.get("inviteCode").asString())));
        return new F(m, p, g.get("id").asString());
    }

    private String add(F f, String name, int value) throws Exception {
        return ok(call(post("/api/v1/games/" + f.gid() + "/initiative"), f.master(),
                "{\"name\":\"%s\",\"value\":%d}".formatted(name, value))).get("id").asString();
    }

    private String token(F f, String name, boolean visible) throws Exception {
        return ok(call(post("/api/v1/games/" + f.gid() + "/tokens"), f.master(),
                "{\"name\":\"%s\",\"visible\":%s}".formatted(name, visible))).get("id").asString();
    }

    private JsonNode view(F f, U who) throws Exception { return ok(call(get("/api/v1/games/" + f.gid() + "/initiative"), who, null)); }

    private List<String> names(JsonNode v) {
        List<String> out = new ArrayList<>();
        v.get("entries").forEach(e -> out.add(e.get("name").asString()));
        return out;
    }

    @Test
    void entriesAreInsertedByDescendingValueAndPermissionsHold() throws Exception {
        F f = fixture();
        add(f, "Goblin", 12);
        add(f, "Aria", 18);
        add(f, "Orco", 12);   // empate: va detrás del Goblin
        add(f, "Lento", 3);
        assertThat(names(view(f, f.player()))).containsExactly("Aria", "Goblin", "Orco", "Lento");
        assertThat(view(f, f.player()).get("entries").get(0).get("orderIndex").asInt()).isZero();

        assertThat(st(call(post("/api/v1/games/" + f.gid() + "/initiative"), f.player(), "{\"name\":\"X\",\"value\":1}"))).isEqualTo(403);
        assertThat(st(call(post("/api/v1/games/" + f.gid() + "/initiative/next"), f.player(), null))).isEqualTo(403);
        assertThat(st(call(get("/api/v1/games/" + f.gid() + "/initiative"), user(), null))).isEqualTo(404);
        // Sin valor, el servidor tira 1d20 (sin ficha, sin modificador).
        assertThat(ok(call(post("/api/v1/games/" + f.gid() + "/initiative"), f.master(), "{\"name\":\"X\"}")).get("value").asInt()).isBetween(1, 20);
    }

    @Test
    void guidedCombatWaitsForPlayersThenSortsAndStartsRoundOne() throws Exception {
        F f = fixture();
        String g = "/api/v1/games/" + f.gid();
        String aria = ok(call(post(g + "/actors"), f.player(), """
                {"type":"pc","name":"Aria","data":{"abilities":{"str":8,"dex":14,"con":12,"int":16,"wis":11,"cha":10},
                 "hp":{"current":20,"max":20,"temp":0},"ac":13}}""")).get("id").asString();
        String ariaTok = token(f, "Aria", true);
        ok(call(patch("/api/v1/tokens/" + ariaTok), f.master(), "{\"actorId\":\"%s\"}".formatted(aria)));
        String pip = ok(call(post(g + "/tokens"), f.master(), "{\"name\":\"Pip\",\"ownerId\":\"%s\"}".formatted(f.player().id())))
                .get("id").asString();
        token(f, "Goblin", true);
        token(f, "Emboscado", false);

        assertThat(st(call(post(g + "/combat/start"), f.player(), "{}"))).isEqualTo(403);
        JsonNode v = ok(call(post(g + "/combat/start"), f.master(), "{}"));
        assertThat(v.get("phase").asString()).isEqualTo("rolling");
        assertThat(v.get("entries")).hasSize(4);
        assertThat(v.get("round").isNull()).isTrue();
        String ariaEntry = null, pipEntry = null;
        for (JsonNode e : v.get("entries")) {
            String n = e.get("name").asString();
            if (n.equals("Aria")) ariaEntry = e.get("id").asString();
            if (n.equals("Pip")) pipEntry = e.get("id").asString();
            if (n.equals("Aria") || n.equals("Pip")) {
                assertThat(e.get("value").isNull()).as(n).isTrue();
                assertThat(e.get("rollerId").asString()).isEqualTo(f.player().id());
            } else {
                assertThat(e.get("value").asInt()).as(n).isBetween(1, 20); // las criaturas del máster tiran solas
            }
        }
        assertThat(names(view(f, f.player()))).doesNotContain("Emboscado");
        assertThat(st(call(post(g + "/combat/start"), f.master(), "{}"))).isEqualTo(409);
        assertThat(st(call(post(g + "/initiative/next"), f.master(), null))).isEqualTo(409); // faltan tiradas

        // El jugador tira la de Aria (d20 + 2 de Destreza) con ventaja; solo una vez.
        v = ok(call(post("/api/v1/initiative/" + ariaEntry + "/roll"), f.player(), "{\"mode\":\"advantage\"}"));
        assertThat(v.get("phase").asString()).isEqualTo("rolling");
        assertThat(st(call(post("/api/v1/initiative/" + ariaEntry + "/roll"), f.player(), null))).isEqualTo(409);
        U outsider = user();
        assertThat(st(call(post("/api/v1/initiative/" + pipEntry + "/roll"), outsider, null))).isEqualTo(404);
        assertThat(st(call(post(g + "/combat/roll-pending"), f.player(), null))).isEqualTo(403);

        // El máster tira por Pip: empieza la ronda 1, ordenada de mayor a menor.
        v = ok(call(post(g + "/combat/roll-pending"), f.master(), null));
        assertThat(v.get("phase").asString()).isEqualTo("active");
        assertThat(v.get("round").asInt()).isEqualTo(1);
        assertThat(v.get("turnId").asString()).isEqualTo(v.get("entries").get(0).get("id").asString());
        int prev = Integer.MAX_VALUE;
        for (JsonNode e : v.get("entries")) {
            assertThat(e.get("value").asInt()).isLessThanOrEqualTo(prev);
            prev = e.get("value").asInt();
            if (e.get("name").asString().equals("Aria")) assertThat(prev).isBetween(3, 22);
        }
        assertThat(ok(call(post(g + "/initiative/next"), f.master(), null)).get("round").asInt()).isEqualTo(1);

        ok(call(post(g + "/combat/end"), f.master(), null));
        v = view(f, f.player());
        assertThat(v.get("phase").isNull()).isTrue();
        assertThat(v.get("entries")).isEmpty();
        // Con una lista de tokens: solo esos; uno ajeno a la escena es un error.
        assertThat(ok(call(post(g + "/combat/start"), f.master(), "{\"tokenIds\":[\"%s\"]}".formatted(pip))).get("entries")).hasSize(1);
        ok(call(post(g + "/combat/end"), f.master(), null));
        assertThat(st(call(post(g + "/combat/start"), f.master(), "{\"tokenIds\":[\"%s\"]}".formatted(UUID.randomUUID())))).isEqualTo(400);
    }

    @Test
    void turnAdvancesAndRoundIncrementsWhenWrapping() throws Exception {
        F f = fixture();
        assertThat(st(call(post("/api/v1/games/" + f.gid() + "/initiative/next"), f.master(), null))).isEqualTo(409); // vacía
        String a = add(f, "A", 20), b = add(f, "B", 10);

        JsonNode v = ok(call(post("/api/v1/games/" + f.gid() + "/initiative/next"), f.master(), null));
        assertThat(v.get("round").asInt()).isEqualTo(1);
        assertThat(v.get("turnId").asString()).isEqualTo(a);
        v = ok(call(post("/api/v1/games/" + f.gid() + "/initiative/next"), f.master(), null));
        assertThat(v.get("turnId").asString()).isEqualTo(b);
        assertThat(v.get("round").asInt()).isEqualTo(1);
        v = ok(call(post("/api/v1/games/" + f.gid() + "/initiative/next"), f.master(), null)); // vuelta
        assertThat(v.get("turnId").asString()).isEqualTo(a);
        assertThat(v.get("round").asInt()).isEqualTo(2);

        // El jugador ve el mismo estado, y el snapshot también.
        assertThat(view(f, f.player()).get("turnId").asString()).isEqualTo(a);
        JsonNode snap = ok(call(get("/api/v1/games/" + f.gid() + "/state"), f.player(), null));
        assertThat(snap.get("initiative").get("round").asInt()).isEqualTo(2);
        assertThat(snap.get("initiative").get("entries")).hasSize(2);
    }

    @Test
    void deletingTheCurrentTurnMovesOnAndEndClears() throws Exception {
        F f = fixture();
        String a = add(f, "A", 20), b = add(f, "B", 10), c = add(f, "C", 5);
        ok(call(post("/api/v1/games/" + f.gid() + "/initiative/next"), f.master(), null));            // turno A
        ok(call(post("/api/v1/games/" + f.gid() + "/initiative/next"), f.master(), null));            // turno B
        assertThat(st(call(delete("/api/v1/initiative/" + b), f.master(), null))).isEqualTo(204);      // borra el turno actual
        assertThat(view(f, f.master()).get("turnId").asString()).isEqualTo(c);                          // pasa a C
        assertThat(names(view(f, f.master()))).containsExactly("A", "C");
        assertThat(view(f, f.master()).get("entries").get(1).get("orderIndex").asInt()).isEqualTo(1);   // renumerado

        assertThat(st(call(delete("/api/v1/initiative/" + c), f.master(), null))).isEqualTo(204);      // era la última: vuelve a A, ronda 2
        JsonNode v = view(f, f.master());
        assertThat(v.get("turnId").asString()).isEqualTo(a);
        assertThat(v.get("round").asInt()).isEqualTo(2);

        assertThat(st(call(post("/api/v1/games/" + f.gid() + "/initiative/end"), f.master(), null))).isEqualTo(204);
        v = view(f, f.master());
        assertThat(v.get("entries")).isEmpty();
        assertThat(v.get("turnId").isNull()).isTrue();
        assertThat(v.get("round").isNull()).isTrue();
    }

    @Test
    void reorderRequiresExactlyTheSameEntriesAndUpdateKeepsOrder() throws Exception {
        F f = fixture();
        String a = add(f, "A", 20), b = add(f, "B", 10);
        assertThat(names(ok(call(put("/api/v1/games/" + f.gid() + "/initiative/order"), f.master(),
                "{\"ids\":[\"%s\",\"%s\"]}".formatted(b, a))))).containsExactly("B", "A");
        assertThat(st(call(put("/api/v1/games/" + f.gid() + "/initiative/order"), f.master(), "{\"ids\":[\"%s\"]}".formatted(a)))).isEqualTo(400);
        assertThat(st(call(put("/api/v1/games/" + f.gid() + "/initiative/order"), f.player(), "{\"ids\":[\"%s\",\"%s\"]}".formatted(a, b)))).isEqualTo(403);

        ok(call(patch("/api/v1/initiative/" + a), f.master(), "{\"value\":1,\"name\":\"A2\"}")); // cambiar valor no reordena solo
        assertThat(names(view(f, f.master()))).containsExactly("B", "A2");
    }

    @Test
    void hiddenTokenEntriesAreFilteredForPlayersAndTurnIsHidden() throws Exception {
        F f = fixture();
        String visible = token(f, "Héroe", true), hidden = token(f, "Emboscada", false);
        ok(call(post("/api/v1/games/" + f.gid() + "/initiative"), f.master(), "{\"tokenId\":\"%s\",\"value\":15}".formatted(visible)));
        String hiddenEntry = ok(call(post("/api/v1/games/" + f.gid() + "/initiative"), f.master(),
                "{\"tokenId\":\"%s\",\"value\":20}".formatted(hidden))).get("id").asString(); // el nombre sale del token
        assertThat(st(call(post("/api/v1/games/" + f.gid() + "/initiative"), f.master(), "{\"tokenId\":\"%s\",\"value\":1}".formatted(hidden)))).isEqualTo(409);

        assertThat(names(view(f, f.master()))).containsExactly("Emboscada", "Héroe");
        assertThat(names(view(f, f.player()))).containsExactly("Héroe");          // la emboscada no se filtra al jugador

        ok(call(post("/api/v1/games/" + f.gid() + "/initiative/next"), f.master(), null)); // turno de la emboscada (oculta)
        JsonNode pv = view(f, f.player());
        assertThat(pv.get("turnId").isNull()).isTrue();
        assertThat(pv.get("turnHidden").asBoolean()).isTrue();
        assertThat(view(f, f.master()).get("turnId").asString()).isEqualTo(hiddenEntry);

        // Si el token se hace visible, entra en la vista pública.
        ok(call(patch("/api/v1/tokens/" + hidden), f.master(), "{\"visible\":true}"));
        assertThat(names(view(f, f.player()))).containsExactly("Emboscada", "Héroe");
        assertThat(view(f, f.player()).get("turnHidden").asBoolean()).isFalse();

        // Borrar el token se lleva su entrada.
        assertThat(st(call(delete("/api/v1/tokens/" + hidden), f.master(), null))).isEqualTo(204);
        assertThat(names(view(f, f.master()))).containsExactly("Héroe");
    }

    @Test
    void changesAreBroadcastInPublicAndDmVariants() throws Exception {
        F f = fixture();
        String hidden = token(f, "Oculto", false);
        StompSession master = connect(f.master().token()), player = connect(f.player().token());
        BlockingQueue<Map<String, Object>> pub = subscribe(player, "/topic/games/" + f.gid() + "/initiative");
        BlockingQueue<Map<String, Object>> dm = subscribe(master, "/topic/games/" + f.gid() + "/dm");
        Thread.sleep(400);

        ok(call(post("/api/v1/games/" + f.gid() + "/initiative"), f.master(), "{\"tokenId\":\"%s\",\"value\":9}".formatted(hidden)));
        ok(call(post("/api/v1/games/" + f.gid() + "/initiative"), f.master(), "{\"name\":\"Aria\",\"value\":5}"));

        Map<String, Object> p2 = last(pub, "INITIATIVE_UPDATED", 2), d2 = last(dm, "INITIATIVE_UPDATED", 2);
        assertThat(p2.get("audience")).isEqualTo("public");
        assertThat((List<?>) p2.get("entries")).hasSize(1);   // sin la entrada oculta
        assertThat(d2.get("audience")).isEqualTo("dm");
        assertThat((List<?>) d2.get("entries")).hasSize(2);   // con todo
        assertThat(p2.get("seq")).isNotNull();

        ok(call(post("/api/v1/games/" + f.gid() + "/initiative/next"), f.master(), null)); // turno del oculto
        Map<String, Object> pt = last(pub, "INITIATIVE_TURN_CHANGED", 1), dt = last(dm, "INITIATIVE_TURN_CHANGED", 1);
        assertThat(pt.get("turnHidden")).isEqualTo(true);
        assertThat(pt.get("turnId")).isNull();
        assertThat(dt.get("turnId")).isNotNull();
        master.disconnect();
        player.disconnect();
    }

    // ---------- STOMP ----------

    private StompSession connect(String bearer) throws Exception {
        WebSocketStompClient c = new WebSocketStompClient(new StandardWebSocketClient());
        c.setMessageConverter(new JacksonJsonMessageConverter());
        StompHeaders h = new StompHeaders();
        h.add("Authorization", "Bearer " + bearer);
        h.add("X-VTT-Protocol", "1");
        return c.connectAsync("ws://localhost:" + port + "/ws", new WebSocketHttpHeaders(), h, new StompSessionHandlerAdapter() {})
                .get(5, TimeUnit.SECONDS);
    }

    private BlockingQueue<Map<String, Object>> subscribe(StompSession s, String dest) {
        BlockingQueue<Map<String, Object>> q = new LinkedBlockingQueue<>();
        s.subscribe(dest, new StompFrameHandler() {
            @Override public Type getPayloadType(StompHeaders hd) { return Map.class; }
            @SuppressWarnings("unchecked")
            @Override public void handleFrame(StompHeaders hd, Object p) { q.add((Map<String, Object>) p); }
        });
        return q;
    }

    /** Espera el n-ésimo evento del tipo dado y lo devuelve. */
    private Map<String, Object> last(BlockingQueue<Map<String, Object>> q, String type, int nth) throws Exception {
        int seen = 0;
        for (int i = 0; i < 20; i++) {
            Map<String, Object> m = q.poll(5, TimeUnit.SECONDS);
            assertThat(m).as("evento " + type).isNotNull();
            if (type.equals(m.get("type")) && ++seen == nth) return m;
        }
        throw new AssertionError("no llegó " + type);
    }
}
