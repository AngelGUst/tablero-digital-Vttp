package com.tuorg.vtt.ws;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.lang.reflect.Type;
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
class RealtimeTests {

    @LocalServerPort int port;
    @Autowired MockMvc mvc;
    @Autowired RateLimiter limiter;
    final JsonMapper json = JsonMapper.builder().build();

    record User(String id, String token) {}

    @BeforeEach
    void clean() { limiter.reset(); }

    // ---------- helpers REST ----------

    private User newUser() throws Exception {
        String u = "w" + UUID.randomUUID().toString().substring(0, 8);
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"%s\",\"email\":\"%s@x.com\",\"password\":\"correct-horse-1\"}".formatted(u, u)));
        MvcResult r = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"identifier\":\"%s\",\"password\":\"correct-horse-1\"}".formatted(u))).andReturn();
        JsonNode n = json.readTree(r.getResponse().getContentAsString());
        return new User(n.get("user").get("id").asString(), n.get("accessToken").asString());
    }

    private JsonNode rest(MockHttpServletRequestBuilder req, User u, String body) throws Exception {
        req.header("Authorization", "Bearer " + u.token());
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        MvcResult r = mvc.perform(req).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isLessThan(300);
        return json.readTree(r.getResponse().getContentAsString());
    }

    record Fixture(User master, User player, String gameId, String sceneId) {}

    private Fixture game() throws Exception {
        User master = newUser(), player = newUser();
        JsonNode g = rest(post("/api/v1/games"), master, "{\"name\":\"Mazmorra\"}");
        rest(post("/api/v1/games/join"), player, "{\"inviteCode\":\"%s\"}".formatted(g.get("inviteCode").asString()));
        String gameId = g.get("id").asString();
        String sceneId = rest(get("/api/v1/games/" + gameId + "/state"), master, null).get("activeSceneId").asString();
        return new Fixture(master, player, gameId, sceneId);
    }

    private String token(Fixture f, String name, boolean visible, String ownerId) throws Exception {
        String owner = ownerId == null ? "" : ",\"ownerId\":\"" + ownerId + "\"";
        return rest(post("/api/v1/games/" + f.gameId() + "/tokens"), f.master(),
                "{\"name\":\"%s\",\"x\":100,\"y\":100,\"visible\":%s%s}".formatted(name, visible, owner)).get("id").asString();
    }

    // ---------- helpers STOMP ----------

    private StompSession connect(String bearer, String protocol, BlockingQueue<Object> errors) throws Exception {
        WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
        client.setMessageConverter(new JacksonJsonMessageConverter());
        StompHeaders h = new StompHeaders();
        if (bearer != null) h.add("Authorization", "Bearer " + bearer);
        if (protocol != null) h.add("X-VTT-Protocol", protocol);
        return client.connectAsync("ws://localhost:" + port + "/ws", new WebSocketHttpHeaders(), h,
                new StompSessionHandlerAdapter() {
                    @Override public void handleTransportError(StompSession s, Throwable ex) { errors.add(ex); }
                    @Override public void handleException(StompSession s, org.springframework.messaging.simp.stomp.StompCommand c,
                                                          StompHeaders hd, byte[] p, Throwable ex) { errors.add(ex); }
                    @Override public void handleFrame(StompHeaders hd, Object payload) { errors.add(hd.getFirst("message")); }
                }).get(5, TimeUnit.SECONDS);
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

    private Map<String, Object> next(BlockingQueue<Map<String, Object>> q) throws Exception {
        Map<String, Object> m = q.poll(5, TimeUnit.SECONDS);
        assertThat(m).as("evento esperado").isNotNull();
        return m;
    }

    private void move(StompSession s, Fixture f, String tokenId, double x, double y, boolean end) {
        String dest = "/app/games/" + f.gameId() + "/" + (end ? "tokens.moveEnd" : "tokens.move");
        s.send(dest, Map.of("protocolVersion", 1, "requestId", UUID.randomUUID().toString(),
                "type", end ? "TOKEN_MOVE_END_REQUEST" : "TOKEN_MOVE_REQUEST", "gameId", f.gameId(),
                "sceneId", f.sceneId(), "tokenId", tokenId, "x", x, "y", y, "rotation", 0));
    }

    private void pause() throws Exception { Thread.sleep(400); }

    // ---------- tests ----------

    @Test
    void connectRequiresValidTokenAndProtocol() throws Exception {
        User u = newUser();
        BlockingQueue<Object> errs = new LinkedBlockingQueue<>();
        assertThatThrownBy(() -> connect(null, "1", errs)).isNotNull();
        assertThatThrownBy(() -> connect("basura", "1", errs)).isNotNull();
        assertThatThrownBy(() -> connect(u.token(), null, errs)).isNotNull();
        assertThatThrownBy(() -> connect(u.token(), "2", errs)).isNotNull();
        StompSession ok = connect(u.token(), "1", errs);
        assertThat(ok.isConnected()).isTrue();
        ok.disconnect();
    }

    @Test
    void subscribeIsAuthorizedByMembershipAndRole() throws Exception {
        Fixture f = game();
        User stranger = newUser();
        BlockingQueue<Object> errs = new LinkedBlockingQueue<>();

        StompSession player = connect(f.player().token(), "1", errs);
        subscribe(player, "/topic/games/" + f.gameId() + "/dm");
        assertThat(errs.poll(5, TimeUnit.SECONDS)).as("jugador en /dm").isNotNull();

        StompSession out = connect(stranger.token(), "1", errs);
        subscribe(out, "/topic/games/" + f.gameId() + "/tokens");
        assertThat(errs.poll(5, TimeUnit.SECONDS)).as("ajeno en tokens").isNotNull();

        StompSession master = connect(f.master().token(), "1", errs);
        BlockingQueue<Map<String, Object>> dm = subscribe(master, "/topic/games/" + f.gameId() + "/dm");
        pause();
        assertThat(master.isConnected()).isTrue();
        assertThat(dm).isEmpty();
        master.disconnect();
    }

    @Test
    void ownerMovesTokenAndEveryoneSeesOrderedVersionedEvents() throws Exception {
        Fixture f = game();
        String tokenId = token(f, "Aria", true, f.player().id());
        BlockingQueue<Object> errs = new LinkedBlockingQueue<>();
        StompSession master = connect(f.master().token(), "1", errs);
        StompSession player = connect(f.player().token(), "1", errs);
        BlockingQueue<Map<String, Object>> seenByMaster = subscribe(master, "/topic/games/" + f.gameId() + "/tokens");
        BlockingQueue<Map<String, Object>> seenByPlayer = subscribe(player, "/topic/games/" + f.gameId() + "/tokens");
        pause();

        move(player, f, tokenId, 150, 160, false);
        move(player, f, tokenId, 200, 210, false);
        move(player, f, tokenId, 250, 260, true);

        for (var q : List.of(seenByMaster, seenByPlayer)) {
            Map<String, Object> a = next(q), b = next(q), c = next(q);
            assertThat(a.get("type")).isEqualTo("TOKEN_MOVED");
            assertThat(c.get("type")).isEqualTo("TOKEN_MOVE_END");
            assertThat(((Number) a.get("version")).longValue()).isEqualTo(1);
            assertThat(((Number) b.get("version")).longValue()).isEqualTo(2);
            assertThat(((Number) c.get("version")).longValue()).isEqualTo(3);
            assertThat(((Number) b.get("seq")).longValue()).isGreaterThan(((Number) a.get("seq")).longValue());
            assertThat(((Number) c.get("seq")).longValue()).isGreaterThan(((Number) b.get("seq")).longValue());
            assertThat(c.get("by")).isEqualTo(f.player().id());
        }

        // El snapshot refleja la posición final y un lastSeq consistente con los eventos recibidos.
        JsonNode snap = rest(get("/api/v1/games/" + f.gameId() + "/state"), f.player(), null);
        JsonNode t = snap.get("tokens").get(0);
        assertThat(t.get("x").asDouble()).isEqualTo(250.0);
        assertThat(t.get("version").asLong()).isEqualTo(3);
        assertThat(snap.get("lastSeq").asLong()).isGreaterThanOrEqualTo(3);
        assertThat(snap.get("serverBootId").asString()).isEqualTo(GameEvents.BOOT_ID.toString());
        master.disconnect();
        player.disconnect();
    }

    @Test
    void permissionErrorsGoToTheUserQueue() throws Exception {
        Fixture f = game();
        String foreign = token(f, "Goblin", true, null);       // sin dueño
        String locked = token(f, "Estatua", true, f.player().id());
        BlockingQueue<Object> errs = new LinkedBlockingQueue<>();
        StompSession player = connect(f.player().token(), "1", errs);
        BlockingQueue<Map<String, Object>> errors = subscribe(player, "/user/queue/errors");
        BlockingQueue<Map<String, Object>> pub = subscribe(player, "/topic/games/" + f.gameId() + "/tokens");
        pause();

        move(player, f, foreign, 5, 5, false);
        assertThat(next(errors).get("code")).isEqualTo("NOT_OWNER");

        move(player, f, UUID.randomUUID().toString(), 5, 5, false);
        assertThat(next(errors).get("code")).isEqualTo("TOKEN_NOT_FOUND");

        move(player, f, locked, 1e12, 5, false);
        assertThat(next(errors).get("code")).isEqualTo("INVALID_COORDINATES");

        assertThat(pub.poll(500, TimeUnit.MILLISECONDS)).as("no se difundió nada").isNull();
        player.disconnect();
    }

    @Test
    void hiddenTokensOnlyReachTheMasterAndAreFilteredFromSnapshot() throws Exception {
        Fixture f = game();
        String hidden = token(f, "Emboscada", false, null);
        BlockingQueue<Object> errs = new LinkedBlockingQueue<>();
        StompSession master = connect(f.master().token(), "1", errs);
        StompSession player = connect(f.player().token(), "1", errs);
        BlockingQueue<Map<String, Object>> dm = subscribe(master, "/topic/games/" + f.gameId() + "/dm");
        BlockingQueue<Map<String, Object>> pubPlayer = subscribe(player, "/topic/games/" + f.gameId() + "/tokens");
        BlockingQueue<Map<String, Object>> errorsPlayer = subscribe(player, "/user/queue/errors");
        pause();

        move(master, f, hidden, 300, 300, false);
        assertThat(next(dm).get("type")).isEqualTo("TOKEN_MOVED");
        assertThat(pubPlayer.poll(500, TimeUnit.MILLISECONDS)).isNull();

        move(player, f, hidden, 1, 1, false);
        assertThat(next(errorsPlayer).get("code")).isEqualTo("TOKEN_NOT_FOUND"); // no revela que existe

        assertThat(rest(get("/api/v1/games/" + f.gameId() + "/state"), f.player(), null).get("tokens")).isEmpty();
        assertThat(rest(get("/api/v1/games/" + f.gameId() + "/state"), f.master(), null).get("tokens")).hasSize(1);
        master.disconnect();
        player.disconnect();
    }

    private int raw(MockHttpServletRequestBuilder req, User u, String body) throws Exception {
        req.header("Authorization", "Bearer " + u.token());
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(req).andReturn().getResponse().getStatus();
    }

    @Test
    void assigningOwnerLetsThePlayerMoveAndLockBlocksThem() throws Exception {
        Fixture f = game();
        String tokenId = token(f, "Aria", true, null);
        BlockingQueue<Object> errs = new LinkedBlockingQueue<>();
        StompSession player = connect(f.player().token(), "1", errs);
        BlockingQueue<Map<String, Object>> pub = subscribe(player, "/topic/games/" + f.gameId() + "/tokens");
        BlockingQueue<Map<String, Object>> errors = subscribe(player, "/user/queue/errors");
        pause();

        move(player, f, tokenId, 5, 5, false);
        assertThat(next(errors).get("code")).isEqualTo("NOT_OWNER");

        assertThat(raw(patch("/api/v1/tokens/" + tokenId), f.player(), "{\"name\":\"x\"}")).isEqualTo(403);
        rest(patch("/api/v1/tokens/" + tokenId), f.master(), "{\"ownerId\":\"%s\"}".formatted(f.player().id()));
        assertThat(next(pub).get("type")).isEqualTo("TOKEN_UPDATED");

        move(player, f, tokenId, 70, 70, false);
        assertThat(next(pub).get("type")).isEqualTo("TOKEN_MOVED");

        rest(patch("/api/v1/tokens/" + tokenId), f.master(), "{\"locked\":true}");
        assertThat(next(pub).get("type")).isEqualTo("TOKEN_UPDATED");
        move(player, f, tokenId, 140, 140, false);
        assertThat(next(errors).get("code")).isEqualTo("TOKEN_LOCKED");

        // Quitar el dueño: ya no es suyo. Un dueño que no es miembro se rechaza.
        rest(patch("/api/v1/tokens/" + tokenId), f.master(), "{\"locked\":false,\"clearOwner\":true}");
        assertThat(raw(patch("/api/v1/tokens/" + tokenId), f.master(), "{\"ownerId\":\"%s\"}".formatted(UUID.randomUUID()))).isEqualTo(400);
        player.disconnect();
    }

    @Test
    void visibilityTransitionsFollowTheContract() throws Exception {
        Fixture f = game();
        String tokenId = token(f, "Trampa", true, null);
        BlockingQueue<Object> errs = new LinkedBlockingQueue<>();
        StompSession master = connect(f.master().token(), "1", errs), player = connect(f.player().token(), "1", errs);
        BlockingQueue<Map<String, Object>> pub = subscribe(player, "/topic/games/" + f.gameId() + "/tokens");
        BlockingQueue<Map<String, Object>> dm = subscribe(master, "/topic/games/" + f.gameId() + "/dm");
        pause();

        rest(patch("/api/v1/tokens/" + tokenId), f.master(), "{\"visible\":false}"); // visible -> oculto
        assertThat(next(pub).get("type")).isEqualTo("TOKEN_DELETED");
        assertThat(next(dm).get("type")).isEqualTo("TOKEN_CREATED");

        rest(patch("/api/v1/tokens/" + tokenId), f.master(), "{\"visible\":true}");  // oculto -> visible
        assertThat(next(pub).get("type")).isEqualTo("TOKEN_CREATED");
        assertThat(next(dm).get("type")).isEqualTo("TOKEN_DELETED");

        assertThat(raw(delete("/api/v1/tokens/" + tokenId), f.player(), null)).isEqualTo(403);
        assertThat(raw(delete("/api/v1/tokens/" + tokenId), f.master(), null)).isEqualTo(204);
        assertThat(next(pub).get("type")).isEqualTo("TOKEN_DELETED");
        assertThat(rest(get("/api/v1/games/" + f.gameId() + "/state"), f.master(), null).get("tokens")).isEmpty();
        master.disconnect();
        player.disconnect();
    }

    private void roll(StompSession s, Fixture f, String expression, String visibility) {
        s.send("/app/games/" + f.gameId() + "/dice.roll", Map.of("protocolVersion", 1, "requestId", UUID.randomUUID().toString(),
                "type", "DICE_ROLL_REQUEST", "gameId", f.gameId(), "expression", expression, "visibility", visibility));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> rollOf(Map<String, Object> ev) { return (Map<String, Object>) ev.get("roll"); }

    @Test
    void rollsAreMadeByTheServerAndRespectVisibility() throws Exception {
        Fixture f = game();
        User spectator = newUser();
        String code = rest(get("/api/v1/games/" + f.gameId()), f.master(), null).get("inviteCode").asString();
        rest(post("/api/v1/games/join"), spectator, "{\"inviteCode\":\"%s\",\"role\":\"spectator\"}".formatted(code));

        BlockingQueue<Object> errs = new LinkedBlockingQueue<>();
        StompSession master = connect(f.master().token(), "1", errs), player = connect(f.player().token(), "1", errs),
                spec = connect(spectator.token(), "1", errs);
        String pub = "/topic/games/" + f.gameId() + "/dice", priv = "/user/queue/games/" + f.gameId() + "/dice";
        BlockingQueue<Map<String, Object>> mPub = subscribe(master, pub), pPub = subscribe(player, pub), sPub = subscribe(spec, pub);
        BlockingQueue<Map<String, Object>> mPriv = subscribe(master, priv), pPriv = subscribe(player, priv);
        BlockingQueue<Map<String, Object>> sErr = subscribe(spec, "/user/queue/errors"), pErr = subscribe(player, "/user/queue/errors");
        pause();

        // Pública: la ven todos, con seq, total correcto y el requestId de quien la pidió.
        roll(player, f, "2d6+3", "public");
        for (var q : List.of(mPub, pPub, sPub)) {
            Map<String, Object> ev = next(q);
            assertThat(ev.get("type")).isEqualTo("DICE_ROLLED");
            assertThat(ev.get("seq")).isNotNull();
            Map<String, Object> r = rollOf(ev);
            @SuppressWarnings("unchecked") Map<String, Object> res = (Map<String, Object>) r.get("result");
            assertThat(((Number) res.get("modifier")).intValue()).isEqualTo(3);
            assertThat(((Number) res.get("total")).intValue()).isBetween(5, 15);
            assertThat(r.get("userId")).isEqualTo(f.player().id());
        }

        // Privada: solo el emisor. El máster no la ve.
        roll(player, f, "d20", "private");
        Map<String, Object> mine = next(pPriv);
        assertThat(mine.get("seq")).as("las colas de usuario no llevan seq").isNull();
        assertThat(rollOf(mine).get("visibility")).isEqualTo("private");
        assertThat(mPriv.poll(600, TimeUnit.MILLISECONDS)).isNull();
        assertThat(pPub.poll(300, TimeUnit.MILLISECONDS)).isNull();

        // gm: el emisor y el máster.
        roll(player, f, "d8", "gm");
        assertThat(rollOf(next(pPriv)).get("visibility")).isEqualTo("gm");
        assertThat(rollOf(next(mPriv)).get("visibility")).isEqualTo("gm");

        // Errores: expresión inválida, visibilidad inválida, espectador no puede tirar en privado.
        roll(player, f, "2d6+1d8", "public");
        assertThat(next(pErr).get("code")).isEqualTo("INVALID_EXPRESSION");
        roll(player, f, "d20", "secreta");
        assertThat(next(pErr).get("code")).isEqualTo("INVALID_VISIBILITY");
        roll(spec, f, "d20", "private");
        assertThat(next(sErr).get("code")).isEqualTo("FORBIDDEN");
        roll(spec, f, "d20", "public"); // pero sí pública
        assertThat(rollOf(next(mPub)).get("userId")).isEqualTo(spectator.id());

        // Historial: cada uno ve lo suyo; el máster no ve la privada del jugador pero sí la gm.
        JsonNode forPlayer = rest(get("/api/v1/games/" + f.gameId() + "/dice"), f.player(), null);
        JsonNode forMaster = rest(get("/api/v1/games/" + f.gameId() + "/dice?limit=50"), f.master(), null);
        assertThat(vis(forPlayer)).containsExactlyInAnyOrder("public", "private", "gm", "public");
        assertThat(vis(forMaster)).containsExactlyInAnyOrder("public", "gm", "public");
        assertThat(raw(get("/api/v1/games/" + f.gameId() + "/dice"), newUser(), null)).isEqualTo(404);
        master.disconnect();
        player.disconnect();
        spec.disconnect();
    }

    private List<String> vis(JsonNode arr) {
        java.util.ArrayList<String> out = new java.util.ArrayList<>();
        arr.forEach(n -> out.add(n.get("visibility").asString()));
        return out;
    }

    @Test
    void actorOwnerMovesLinkedTokenAndActorEventsFollowAudience() throws Exception {
        Fixture f = game();
        BlockingQueue<Object> errs = new LinkedBlockingQueue<>();
        StompSession master = connect(f.master().token(), "1", errs), player = connect(f.player().token(), "1", errs);
        BlockingQueue<Map<String, Object>> pubActors = subscribe(player, "/topic/games/" + f.gameId() + "/actors");
        BlockingQueue<Map<String, Object>> dm = subscribe(master, "/topic/games/" + f.gameId() + "/dm");
        BlockingQueue<Map<String, Object>> errors = subscribe(player, "/user/queue/errors");
        BlockingQueue<Map<String, Object>> pubTokens = subscribe(player, "/topic/games/" + f.gameId() + "/tokens");
        pause();

        String actorId = rest(post("/api/v1/games/" + f.gameId() + "/actors"), f.master(),
                "{\"type\":\"pc\",\"name\":\"Aria\",\"ownerId\":\"%s\",\"data\":{\"hp\":{\"current\":9,\"max\":9,\"temp\":0},\"ac\":14,\"notes\":\"privado\"}}"
                        .formatted(f.player().id())).get("id").asString();

        // Variante pública: solo resumen. Variante dm: resumen y ficha completa.
        Map<String, Object> pub = next(pubActors);
        assertThat(pub.get("type")).isEqualTo("ACTOR_UPDATED");
        assertThat(pub.get("audience")).isEqualTo("public");
        assertThat(pub).doesNotContainKey("full");
        assertThat(pub.toString()).doesNotContain("privado");
        Map<String, Object> dmEv = next(dm);
        while (!"ACTOR_UPDATED".equals(dmEv.get("type"))) dmEv = next(dm);
        assertThat(dmEv.get("audience")).isEqualTo("dm");
        assertThat(dmEv).containsKey("full");

        // El dueño de la ficha mueve un token vinculado aunque el token no tenga dueño propio.
        String tokenId = token(f, "Aria", true, null);
        assertThat(next(pubTokens).get("type")).isEqualTo("TOKEN_CREATED");
        move(player, f, tokenId, 5, 5, false);
        assertThat(next(errors).get("code")).isEqualTo("NOT_OWNER");
        rest(patch("/api/v1/tokens/" + tokenId), f.master(), "{\"actorId\":\"%s\"}".formatted(actorId));
        assertThat(next(pubTokens).get("type")).isEqualTo("TOKEN_UPDATED");
        move(player, f, tokenId, 70, 70, false);
        assertThat(next(pubTokens).get("type")).isEqualTo("TOKEN_MOVED");

        // Al borrar la ficha, el vínculo se pierde y el permiso también (caché invalidada).
        rest(delete("/api/v1/actors/" + actorId), f.master(), null);
        assertThat(next(pubActors).get("type")).isEqualTo("ACTOR_DELETED");
        assertThat(next(pubTokens).get("type")).isEqualTo("TOKEN_UPDATED");
        move(player, f, tokenId, 140, 140, false);
        assertThat(next(errors).get("code")).isEqualTo("NOT_OWNER");
        master.disconnect();
        player.disconnect();
    }

    @Test
    void presenceCountsUsersNotTabs() throws Exception {
        Fixture f = game();
        String topic = "/topic/games/" + f.gameId() + "/presence";
        StompSession master = connect(f.master().token(), "1", new LinkedBlockingQueue<>());
        BlockingQueue<Map<String, Object>> seen = subscribe(master, topic);
        pause();
        seen.clear(); // el alta del propio máster

        StompSession tab1 = connect(f.player().token(), "1", new LinkedBlockingQueue<>());
        subscribe(tab1, topic);
        Map<String, Object> joined = next(seen);
        assertThat(joined.get("type")).isEqualTo("PRESENCE_JOINED");
        assertThat(((Map<?, ?>) joined.get("member")).get("userId")).isEqualTo(f.player().id());

        StompSession tab2 = connect(f.player().token(), "1", new LinkedBlockingQueue<>());
        subscribe(tab2, topic);
        pause();
        tab1.disconnect();
        pause();
        assertThat(seen).as("con una pestaña abierta sigue presente").isEmpty();
        JsonNode state = rest(get("/api/v1/games/" + f.gameId() + "/state"), f.master(), null);
        assertThat(state.get("presence").size()).isEqualTo(2);

        tab2.disconnect();
        Map<String, Object> left = next(seen);
        assertThat(left.get("type")).isEqualTo("PRESENCE_LEFT");
        assertThat(left.get("userId")).isEqualTo(f.player().id());
        master.disconnect();
    }

    @Test
    void pingAndRulerAreRelayedWithoutSeqAndSpectatorsCannotSendThem() throws Exception {
        Fixture f = game();
        User watcher = newUser();
        String code = rest(get("/api/v1/games/" + f.gameId()), f.master(), null).get("inviteCode").asString();
        rest(post("/api/v1/games/join"), watcher, "{\"inviteCode\":\"%s\",\"role\":\"spectator\"}".formatted(code));
        BlockingQueue<Object> errs = new LinkedBlockingQueue<>();
        StompSession master = connect(f.master().token(), "1", errs);
        StompSession player = connect(f.player().token(), "1", errs);
        StompSession spec = connect(watcher.token(), "1", errs);
        String topic = "/topic/games/" + f.gameId() + "/pointers";
        BlockingQueue<Map<String, Object>> seenByMaster = subscribe(master, topic);
        BlockingQueue<Map<String, Object>> seenBySpec = subscribe(spec, topic);
        BlockingQueue<Map<String, Object>> playerErrors = subscribe(player, "/user/queue/errors");
        BlockingQueue<Map<String, Object>> specErrors = subscribe(spec, "/user/queue/errors");
        pause();
        long seqBefore = rest(get("/api/v1/games/" + f.gameId() + "/state"), f.master(), null).get("lastSeq").asLong();

        String app = "/app/games/" + f.gameId() + "/";
        player.send(app + "pointer.ping", Map.of("protocolVersion", 1, "requestId", "p1", "type", "PING_REQUEST",
                "sceneId", f.sceneId(), "x", 120.5, "y", 80));
        for (var q : List.of(seenByMaster, seenBySpec)) {
            Map<String, Object> ping = next(q);
            assertThat(ping.get("type")).isEqualTo("POINTER_PING");
            assertThat(ping.get("by")).isEqualTo(f.player().id());
            assertThat(ping.get("sceneId")).isEqualTo(f.sceneId());
            assertThat(((Number) ping.get("x")).doubleValue()).isEqualTo(120.5);
            assertThat(ping).doesNotContainKey("seq");
        }

        player.send(app + "pointer.ruler", Map.of("protocolVersion", 1, "requestId", "r1", "type", "RULER_REQUEST",
                "sceneId", f.sceneId(), "fromX", 35, "fromY", 35, "toX", 245, "toY", 105));
        Map<String, Object> ruler = next(seenByMaster);
        assertThat(ruler.get("type")).isEqualTo("POINTER_RULER");
        assertThat(((Number) ruler.get("toX")).doubleValue()).isEqualTo(245.0);
        player.send(app + "pointer.ruler", Map.of("protocolVersion", 1, "requestId", "r2", "type", "RULER_REQUEST",
                "sceneId", f.sceneId(), "clear", true));
        assertThat(next(seenByMaster).get("cleared")).isEqualTo(true);

        // Errores: coordenadas, escena que no es la activa y espectador.
        player.send(app + "pointer.ping", Map.of("protocolVersion", 1, "requestId", "p2", "type", "PING_REQUEST",
                "sceneId", f.sceneId(), "x", 1e12, "y", 0));
        assertThat(next(playerErrors).get("code")).isEqualTo("INVALID_COORDINATES");
        player.send(app + "pointer.ping", Map.of("protocolVersion", 1, "requestId", "p3", "type", "PING_REQUEST",
                "sceneId", UUID.randomUUID().toString(), "x", 1, "y", 1));
        assertThat(next(playerErrors).get("code")).isEqualTo("SCENE_NOT_ACTIVE");
        spec.send(app + "pointer.ping", Map.of("protocolVersion", 1, "requestId", "p4", "type", "PING_REQUEST",
                "sceneId", f.sceneId(), "x", 1, "y", 1));
        assertThat(next(specErrors).get("code")).isEqualTo("FORBIDDEN");

        // Límite: 5 pings en 5 s.
        for (int i = 0; i < 6; i++) {
            player.send(app + "pointer.ping", Map.of("protocolVersion", 1, "requestId", "q" + i, "type", "PING_REQUEST",
                    "sceneId", f.sceneId(), "x", i, "y", i));
        }
        assertThat(next(playerErrors).get("code")).isEqualTo("RATE_LIMITED");

        // Son efímeros: no avanzan el seq de la partida.
        long seqAfter = rest(get("/api/v1/games/" + f.gameId() + "/state"), f.master(), null).get("lastSeq").asLong();
        assertThat(seqAfter).isEqualTo(seqBefore);
        master.disconnect();
        player.disconnect();
        spec.disconnect();
    }

    @Test
    void stateOfForeignGameIs404() throws Exception {
        Fixture f = game();
        User stranger = newUser();
        MvcResult r = mvc.perform(get("/api/v1/games/" + f.gameId() + "/state")
                .header("Authorization", "Bearer " + stranger.token())).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(404);
    }
}
