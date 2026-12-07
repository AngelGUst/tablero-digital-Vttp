package com.tuorg.vtt.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.tuorg.vtt.TestcontainersConfigurationHolder;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Import(TestcontainersConfigurationHolder.class)
@SpringBootTest
@AutoConfigureMockMvc
class AuthFlowTests {

    @Autowired MockMvc mvc;
    @Autowired RateLimiter limiter;
    final ObjectMapper json = new ObjectMapper();

    @BeforeEach
    void clean() { limiter.reset(); }

    private String body(String user, String email, String pass) {
        return """
            {"username":"%s","email":"%s","password":"%s"}""".formatted(user, email, pass);
    }

    private String uniq() { return "u" + UUID.randomUUID().toString().substring(0, 8); }

    private MvcResult register(String user, String pass) throws Exception {
        return mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(body(user, user + "@example.com", pass))).andReturn();
    }

    private MvcResult login(String user, String pass) throws Exception {
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"identifier\":\"%s\",\"password\":\"%s\"}".formatted(user, pass))).andReturn();
    }

    private MvcResult refresh(Cookie refresh, Cookie csrf, String header) throws Exception {
        var req = post("/api/v1/auth/refresh");
        if (refresh != null) req.cookie(refresh);
        if (csrf != null) req.cookie(csrf);
        if (header != null) req.header("X-XSRF-TOKEN", header);
        return mvc.perform(req).andReturn();
    }

    private String access(MvcResult r) throws Exception {
        JsonNode n = json.readTree(r.getResponse().getContentAsString());
        return n.get("accessToken").asString();
    }

    @Test
    void fullLifecycle() throws Exception {
        String u = uniq();
        assertThat(register(u, "correct-horse-1").getResponse().getStatus()).isEqualTo(201);

        MvcResult l = login(u, "correct-horse-1");
        assertThat(l.getResponse().getStatus()).isEqualTo(200);
        Cookie r1 = l.getResponse().getCookie("refresh_token");
        Cookie x1 = l.getResponse().getCookie("XSRF-TOKEN");
        assertThat(r1.isHttpOnly()).isTrue();
        assertThat(r1.getPath()).isEqualTo("/api/v1/auth");
        assertThat(x1.isHttpOnly()).isFalse();

        mvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + access(l)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.username").value(u));

        MvcResult rf = refresh(r1, x1, x1.getValue());
        assertThat(rf.getResponse().getStatus()).isEqualTo(200);
        Cookie r2 = rf.getResponse().getCookie("refresh_token");
        Cookie x2 = rf.getResponse().getCookie("XSRF-TOKEN");
        assertThat(r2.getValue()).isNotEqualTo(r1.getValue());

        // Reutilizar el token ya rotado: rechazado y se revoca toda la familia.
        assertThat(refresh(r1, x1, x1.getValue()).getResponse().getStatus()).isEqualTo(401);
        assertThat(refresh(r2, x2, x2.getValue()).getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void logoutRevokesSession() throws Exception {
        String u = uniq();
        register(u, "correct-horse-1");
        MvcResult l = login(u, "correct-horse-1");
        Cookie r = l.getResponse().getCookie("refresh_token");
        Cookie x = l.getResponse().getCookie("XSRF-TOKEN");
        mvc.perform(post("/api/v1/auth/logout").cookie(r, x).header("X-XSRF-TOKEN", x.getValue()))
                .andExpect(status().isNoContent());
        assertThat(refresh(r, x, x.getValue()).getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void refreshAndLogoutRequireCsrf() throws Exception {
        String u = uniq();
        register(u, "correct-horse-1");
        MvcResult l = login(u, "correct-horse-1");
        Cookie r = l.getResponse().getCookie("refresh_token");
        Cookie x = l.getResponse().getCookie("XSRF-TOKEN");
        assertThat(refresh(r, x, null).getResponse().getStatus()).isEqualTo(403);
        assertThat(refresh(r, x, "otro").getResponse().getStatus()).isEqualTo(403);
        mvc.perform(post("/api/v1/auth/logout").cookie(r, x)).andExpect(status().isForbidden());
        // Tras los rechazos la sesión sigue válida.
        assertThat(refresh(r, x, x.getValue()).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void wrongPasswordAndUnknownUserGiveSameError() throws Exception {
        String u = uniq();
        register(u, "correct-horse-1");
        MvcResult bad = login(u, "incorrecta-123");
        MvcResult none = login("no-existe-" + u, "incorrecta-123");
        assertThat(bad.getResponse().getStatus()).isEqualTo(401);
        assertThat(none.getResponse().getStatus()).isEqualTo(401);
        assertThat(bad.getResponse().getContentAsString().replaceAll("\"correlationId\":\"[^\"]+\"", ""))
                .isEqualTo(none.getResponse().getContentAsString().replaceAll("\"correlationId\":\"[^\"]+\"", ""));
    }

    @Test
    void registerValidatesAndRejectsDuplicates() throws Exception {
        String u = uniq();
        assertThat(register(u, "corta").getResponse().getStatus()).isEqualTo(400);
        assertThat(register(u, "correct-horse-1").getResponse().getStatus()).isEqualTo(201);
        assertThat(register(u, "correct-horse-1").getResponse().getStatus()).isEqualTo(409);
        // El nombre de usuario no distingue mayúsculas (citext).
        assertThat(register(u.toUpperCase(), "correct-horse-1").getResponse().getStatus()).isEqualTo(409);
    }

    @Test
    void protectedEndpointsNeedAccessToken() throws Exception {
        mvc.perform(get("/api/v1/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/me").header("Authorization", "Bearer basura")).andExpect(status().isUnauthorized());
    }

    @Test
    void loginIsRateLimited() throws Exception {
        for (int i = 0; i < 10; i++) login("nadie", "incorrecta-123");
        assertThat(login("nadie", "incorrecta-123").getResponse().getStatus()).isEqualTo(429);
    }
}
