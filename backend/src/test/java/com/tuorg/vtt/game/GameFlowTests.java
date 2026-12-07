package com.tuorg.vtt.game;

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
class GameFlowTests {

    @Autowired MockMvc mvc;
    @Autowired RateLimiter limiter;
    final JsonMapper json = JsonMapper.builder().build();

    @BeforeEach
    void clean() { limiter.reset(); }

    private String newUserToken() throws Exception {
        String u = "g" + UUID.randomUUID().toString().substring(0, 8);
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"%s\",\"email\":\"%s@x.com\",\"password\":\"correct-horse-1\"}".formatted(u, u)));
        MvcResult r = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"identifier\":\"%s\",\"password\":\"correct-horse-1\"}".formatted(u))).andReturn();
        return json.readTree(r.getResponse().getContentAsString()).get("accessToken").asString();
    }

    private MvcResult call(MockHttpServletRequestBuilder req, String token, String body) throws Exception {
        req.header("Authorization", "Bearer " + token);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(req).andReturn();
    }

    private int status(MvcResult r) { return r.getResponse().getStatus(); }
    private JsonNode body(MvcResult r) throws Exception { return json.readTree(r.getResponse().getContentAsString()); }

    private JsonNode createGame(String token) throws Exception {
        MvcResult r = call(post("/api/v1/games"), token, "{\"name\":\"Mazmorra\"}");
        assertThat(status(r)).isEqualTo(201);
        return body(r);
    }

    @Test
    void createListAndMeShowMembership() throws Exception {
        String master = newUserToken();
        JsonNode g = createGame(master);
        assertThat(g.get("role").asString()).isEqualTo("master");
        assertThat(g.get("inviteCode").asString()).hasSize(10);

        assertThat(body(call(get("/api/v1/games"), master, null))).hasSize(1);
        JsonNode me = body(call(get("/api/v1/me"), master, null));
        assertThat(me.get("memberships")).hasSize(1);
        assertThat(me.get("memberships").get(0).get("role").asString()).isEqualTo("master");
    }

    @Test
    void nonMemberGets404NotFound() throws Exception {
        JsonNode g = createGame(newUserToken());
        String stranger = newUserToken();
        String id = g.get("id").asString();
        assertThat(status(call(get("/api/v1/games/" + id), stranger, null))).isEqualTo(404);
        assertThat(status(call(patch("/api/v1/games/" + id), stranger, "{\"name\":\"x\"}"))).isEqualTo(404);
        assertThat(status(call(delete("/api/v1/games/" + id), stranger, null))).isEqualTo(404);
        assertThat(status(call(get("/api/v1/games/" + UUID.randomUUID()), stranger, null))).isEqualTo(404);
    }

    @Test
    void joinByInviteAndRolePermissions() throws Exception {
        String master = newUserToken();
        JsonNode g = createGame(master);
        String id = g.get("id").asString();
        String code = g.get("inviteCode").asString();

        String player = newUserToken();
        MvcResult j = call(post("/api/v1/games/join"), player, "{\"inviteCode\":\"%s\"}".formatted(code.toLowerCase()));
        assertThat(status(j)).isEqualTo(200);
        assertThat(body(j).get("role").asString()).isEqualTo("player");
        // Unirse otra vez no duplica ni cambia el rol.
        assertThat(status(call(post("/api/v1/games/join"), player, "{\"inviteCode\":\"%s\",\"role\":\"spectator\"}".formatted(code)))).isEqualTo(200);
        assertThat(body(call(get("/api/v1/games/" + id), player, null)).get("role").asString()).isEqualTo("player");

        // Un jugador no puede editar, borrar ni rotar; no puede pedir rol master.
        assertThat(status(call(patch("/api/v1/games/" + id), player, "{\"name\":\"x\"}"))).isEqualTo(403);
        assertThat(status(call(delete("/api/v1/games/" + id), player, null))).isEqualTo(403);
        assertThat(status(call(post("/api/v1/games/" + id + "/invite/rotate"), player, null))).isEqualTo(403);
        assertThat(status(call(post("/api/v1/games/join"), newUserToken(), "{\"inviteCode\":\"%s\",\"role\":\"master\"}".formatted(code)))).isEqualTo(400);
    }

    @Test
    void invalidCodeAndRotation() throws Exception {
        String master = newUserToken();
        JsonNode g = createGame(master);
        String id = g.get("id").asString();
        String old = g.get("inviteCode").asString();

        assertThat(status(call(post("/api/v1/games/join"), newUserToken(), "{\"inviteCode\":\"NOEXISTE12\"}"))).isEqualTo(409);

        JsonNode rotated = body(call(post("/api/v1/games/" + id + "/invite/rotate"), master, null));
        assertThat(rotated.get("inviteCode").asString()).isNotEqualTo(old);
        assertThat(status(call(post("/api/v1/games/join"), newUserToken(), "{\"inviteCode\":\"%s\"}".formatted(old)))).isEqualTo(409);
    }

    @Test
    void masterUpdatesSettingsAndLeaveRules() throws Exception {
        String master = newUserToken();
        JsonNode g = createGame(master);
        String id = g.get("id").asString();

        JsonNode u = body(call(patch("/api/v1/games/" + id), master, "{\"name\":\"Nuevo\",\"settings\":{\"showMonsterHp\":true}}"));
        assertThat(u.get("name").asString()).isEqualTo("Nuevo");
        assertThat(u.get("settings").get("showMonsterHp").asBoolean()).isTrue();

        assertThat(status(call(delete("/api/v1/games/" + id + "/members/me"), master, null))).isEqualTo(409);

        String player = newUserToken();
        call(post("/api/v1/games/join"), player, "{\"inviteCode\":\"%s\"}".formatted(g.get("inviteCode").asString()));
        assertThat(status(call(delete("/api/v1/games/" + id + "/members/me"), player, null))).isEqualTo(204);
        assertThat(status(call(get("/api/v1/games/" + id), player, null))).isEqualTo(404);

        assertThat(status(call(delete("/api/v1/games/" + id), master, null))).isEqualTo(204);
        assertThat(status(call(get("/api/v1/games/" + id), master, null))).isEqualTo(404);
    }
}
