package com.tuorg.vtt.scene;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Type;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import javax.imageio.ImageIO;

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
import org.springframework.mock.web.MockMultipartFile;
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
class SceneTests {

    @LocalServerPort int port;
    @Autowired MockMvc mvc;
    @Autowired RateLimiter limiter;
    final JsonMapper json = JsonMapper.builder().build();

    record U(String id, String token) {}
    record F(U master, U player, String gameId, String firstScene) {}

    @BeforeEach
    void clean() { limiter.reset(); }

    private U user() throws Exception {
        String u = "s" + UUID.randomUUID().toString().substring(0, 8);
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
        String gid = g.get("id").asString();
        String first = ok(call(get("/api/v1/games/" + gid + "/scenes"), m, null)).get(0).get("id").asString();
        return new F(m, p, gid, first);
    }

    private String uploadMap(F f, int w, int h) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        MvcResult r = mvc.perform(multipart("/api/v1/games/" + f.gameId() + "/files")
                .file(new MockMultipartFile("file", "m.png", "image/png", out.toByteArray()))
                .param("kind", "map").header("Authorization", "Bearer " + f.master().token())).andReturn();
        return ok(r).get("key").asString();
    }

    @Test
    void fogIsEditedByTheMasterAndTravelsInTheSnapshot() throws Exception {
        F f = fixture();
        String fog = "/api/v1/scenes/" + f.firstScene() + "/fog";
        JsonNode snap = ok(call(get("/api/v1/games/" + f.gameId() + "/state"), f.player(), null));
        assertThat(snap.get("fog").get("enabled").asBoolean()).isFalse();

        ok(call(patch(fog), f.master(), "{\"enabled\":true,\"reveal\":[[0,0],[1,0],[2,3],[2,3]]}"));
        ok(call(patch(fog), f.master(), "{\"hide\":[[1,0]],\"reveal\":[[5,5]]}"));
        snap = ok(call(get("/api/v1/games/" + f.gameId() + "/state"), f.player(), null));
        assertThat(snap.get("fog").get("enabled").asBoolean()).isTrue();
        assertThat(snap.get("fog").get("cells").toString()).isEqualTo("[[0,0],[2,3],[5,5]]");

        // Permisos y validación: mapa por defecto de 2000 px con casillas de 70 → columnas 0..28.
        assertThat(st(call(patch(fog), f.player(), "{\"reveal\":[[0,1]]}"))).isEqualTo(403);
        assertThat(st(call(patch(fog), f.master(), "{\"reveal\":[[29,0]]}"))).isEqualTo(400);
        assertThat(st(call(patch(fog), f.master(), "{\"reveal\":[[-1,0]]}"))).isEqualTo(400);
        assertThat(st(call(patch(fog), f.master(), "{\"reveal\":[[1]]}"))).isEqualTo(400);

        // Cambiar la cuadrícula vuelve a cubrirlo todo; "cubrir todo" también.
        ok(call(patch("/api/v1/scenes/" + f.firstScene()), f.master(), "{\"gridSize\":50}"));
        assertThat(ok(call(patch(fog), f.master(), "{}")).get("cells")).isEmpty();
        ok(call(patch(fog), f.master(), "{\"reveal\":[[3,3]]}"));
        JsonNode cleared = ok(call(patch(fog), f.master(), "{\"hideAll\":true}"));
        assertThat(cleared.get("cells")).isEmpty();
        assertThat(cleared.get("enabled").asBoolean()).isTrue();
    }

    @Test
    void createSceneWithUploadedMapTakesItsSize() throws Exception {
        F f = fixture();
        String key = uploadMap(f, 1200, 800);
        JsonNode s = ok(call(post("/api/v1/games/" + f.gameId() + "/scenes"), f.master(),
                "{\"name\":\"Cripta\",\"mapKey\":\"%s\",\"gridSize\":50}".formatted(key)));
        assertThat(s.get("width").asInt()).isEqualTo(1200);
        assertThat(s.get("height").asInt()).isEqualTo(800);
        assertThat(s.get("gridSize").asInt()).isEqualTo(50);
        assertThat(s.get("sortOrder").asInt()).isEqualTo(1);
        assertThat(ok(call(get("/api/v1/games/" + f.gameId() + "/scenes"), f.player(), null))).hasSize(2);
    }

    @Test
    void rejectsForeignOrUnknownMapAndEnforcesPermissions() throws Exception {
        F f = fixture();
        assertThat(st(call(post("/api/v1/games/" + f.gameId() + "/scenes"), f.master(),
                "{\"name\":\"X\",\"mapKey\":\"games/otra/map/inventado.png\"}"))).isEqualTo(400);
        assertThat(st(call(post("/api/v1/games/" + f.gameId() + "/scenes"), f.player(), "{\"name\":\"X\"}"))).isEqualTo(403);
        assertThat(st(call(patch("/api/v1/scenes/" + f.firstScene()), f.player(), "{\"name\":\"X\"}"))).isEqualTo(403);
        assertThat(st(call(post("/api/v1/scenes/" + f.firstScene() + "/activate"), f.player(), null))).isEqualTo(403);
        U stranger = user();
        assertThat(st(call(get("/api/v1/games/" + f.gameId() + "/scenes"), stranger, null))).isEqualTo(404);
        assertThat(st(call(patch("/api/v1/scenes/" + f.firstScene()), stranger, "{\"name\":\"X\"}"))).isEqualTo(404);
        assertThat(st(call(delete("/api/v1/scenes/" + UUID.randomUUID()), f.master(), null))).isEqualTo(404);
    }

    @Test
    void activateReorderUpdateAndDelete() throws Exception {
        F f = fixture();
        String second = ok(call(post("/api/v1/games/" + f.gameId() + "/scenes"), f.master(), "{\"name\":\"Bosque\"}")).get("id").asString();

        assertThat(st(call(post("/api/v1/scenes/" + second + "/activate"), f.master(), null))).isEqualTo(204);
        assertThat(ok(call(get("/api/v1/games/" + f.gameId() + "/state"), f.player(), null)).get("activeSceneId").asString()).isEqualTo(second);

        JsonNode order = ok(call(put("/api/v1/games/" + f.gameId() + "/scenes/order"), f.master(),
                "{\"ids\":[\"%s\",\"%s\"]}".formatted(second, f.firstScene())));
        assertThat(order.get(0).get("id").asString()).isEqualTo(second);
        assertThat(st(call(put("/api/v1/games/" + f.gameId() + "/scenes/order"), f.master(), "{\"ids\":[\"%s\"]}".formatted(second)))).isEqualTo(400);

        assertThat(ok(call(patch("/api/v1/scenes/" + second), f.master(), "{\"name\":\"Bosque oscuro\",\"gridType\":\"none\"}")).get("gridType").asString()).isEqualTo("none");

        // Borrar la escena activa activa la siguiente por orden.
        assertThat(st(call(delete("/api/v1/scenes/" + second), f.master(), null))).isEqualTo(204);
        assertThat(ok(call(get("/api/v1/games/" + f.gameId() + "/state"), f.player(), null)).get("activeSceneId").asString()).isEqualTo(f.firstScene());
        // Borrar la última deja la partida sin escena y sin tokens.
        assertThat(st(call(delete("/api/v1/scenes/" + f.firstScene()), f.master(), null))).isEqualTo(204);
        JsonNode empty = ok(call(get("/api/v1/games/" + f.gameId() + "/state"), f.master(), null));
        assertThat(empty.get("activeSceneId").isNull()).isTrue();
        assertThat(empty.get("tokens")).isEmpty();
    }

    @Test
    void activationBroadcastsPublicAndDmVariants() throws Exception {
        F f = fixture();
        // Un token visible y otro oculto en la escena 1; la escena 2 queda vacía.
        ok(call(post("/api/v1/games/" + f.gameId() + "/tokens"), f.master(), "{\"name\":\"Visible\"}"));
        ok(call(post("/api/v1/games/" + f.gameId() + "/tokens"), f.master(), "{\"name\":\"Oculto\",\"visible\":false}"));
        String second = ok(call(post("/api/v1/games/" + f.gameId() + "/scenes"), f.master(), "{\"name\":\"Otra\"}")).get("id").asString();

        StompSession master = connect(f.master().token()), player = connect(f.player().token());
        BlockingQueue<Map<String, Object>> pub = subscribe(player, "/topic/games/" + f.gameId() + "/scene");
        BlockingQueue<Map<String, Object>> dm = subscribe(master, "/topic/games/" + f.gameId() + "/dm");
        Thread.sleep(400);

        // Se activa la 2 y luego se vuelve a la 1: la activación de la 1 lleva tokens.
        ok(call(post("/api/v1/scenes/" + second + "/activate"), f.master(), null));
        ok(call(post("/api/v1/scenes/" + f.firstScene() + "/activate"), f.master(), null));

        Map<String, Object> pubActivation = nextOfType(pub, "SCENE_ACTIVATED"); // la 2
        Map<String, Object> pubBack = nextOfType(pub, "SCENE_ACTIVATED");       // la 1
        Map<String, Object> dmBack = nextOfType(dm, "SCENE_ACTIVATED");
        dmBack = nextOfType(dm, "SCENE_ACTIVATED");
        assertThat(pubActivation.get("audience")).isEqualTo("public");
        assertThat((java.util.List<?>) pubBack.get("tokens")).hasSize(1);       // solo el visible
        assertThat(dmBack.get("audience")).isEqualTo("dm");
        assertThat((java.util.List<?>) dmBack.get("tokens")).hasSize(2);        // todos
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

    private Map<String, Object> nextOfType(BlockingQueue<Map<String, Object>> q, String type) throws Exception {
        for (int i = 0; i < 10; i++) {
            Map<String, Object> m = q.poll(5, TimeUnit.SECONDS);
            assertThat(m).as("evento " + type).isNotNull();
            if (type.equals(m.get("type"))) return m;
        }
        throw new AssertionError("no llegó " + type);
    }
}
