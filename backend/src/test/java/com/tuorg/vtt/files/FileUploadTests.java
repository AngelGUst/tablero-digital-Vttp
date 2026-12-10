package com.tuorg.vtt.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.tuorg.vtt.TestStorageConfig;
import com.tuorg.vtt.TestcontainersConfigurationHolder;
import com.tuorg.vtt.auth.RateLimiter;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Import(TestcontainersConfigurationHolder.class)
@SpringBootTest
@AutoConfigureMockMvc
class FileUploadTests {

    @Autowired MockMvc mvc;
    @Autowired RateLimiter limiter;
    final JsonMapper json = JsonMapper.builder().build();

    @BeforeEach
    void clean() { limiter.reset(); }

    record U(String id, String token) {}

    private U user() throws Exception {
        String u = "f" + UUID.randomUUID().toString().substring(0, 8);
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"%s\",\"email\":\"%s@x.com\",\"password\":\"correct-horse-1\"}".formatted(u, u)));
        MvcResult r = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"identifier\":\"%s\",\"password\":\"correct-horse-1\"}".formatted(u))).andReturn();
        JsonNode n = json.readTree(r.getResponse().getContentAsString());
        return new U(n.get("user").get("id").asString(), n.get("accessToken").asString());
    }

    private String game(U master, U... members) throws Exception {
        MvcResult r = mvc.perform(post("/api/v1/games").header("Authorization", "Bearer " + master.token())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"G\"}")).andReturn();
        JsonNode g = json.readTree(r.getResponse().getContentAsString());
        for (U m : members) {
            mvc.perform(post("/api/v1/games/join").header("Authorization", "Bearer " + m.token())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"inviteCode\":\"%s\"}".formatted(g.get("inviteCode").asString())));
        }
        return g.get("id").asString();
    }

    private byte[] png(int w, int h, int rgb) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        img.setRGB(0, 0, rgb);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    private MvcResult upload(U u, String gameId, String kind, String filename, String declaredType, byte[] bytes) throws Exception {
        return mvc.perform(multipart("/api/v1/games/" + gameId + "/files")
                .file(new MockMultipartFile("file", filename, declaredType, bytes))
                .param("kind", kind).header("Authorization", "Bearer " + u.token())).andReturn();
    }

    private int status(MvcResult r) { return r.getResponse().getStatus(); }

    @Test
    void masterUploadsMapWithServerSideTypeAndDimensions() throws Exception {
        U master = user();
        String g = game(master);
        MvcResult r = upload(master, g, "map", "dungeon.png", "text/plain", png(640, 480, 0xFF0000)); // el tipo declarado no cuenta
        assertThat(status(r)).isEqualTo(201);
        JsonNode a = json.readTree(r.getResponse().getContentAsString());
        assertThat(a.get("mime").asString()).isEqualTo("image/png");
        assertThat(a.get("width").asInt()).isEqualTo(640);
        assertThat(a.get("height").asInt()).isEqualTo(480);
        assertThat(a.get("key").asString()).startsWith("games/" + g + "/map/").endsWith(".png");
        assertThat(TestStorageConfig.OBJECTS.get(a.get("key").asString()).contentType()).isEqualTo("image/png");
    }

    @Test
    void sameContentIsDeduplicated() throws Exception {
        U master = user();
        String g = game(master);
        byte[] img = png(100, 100, 0x00FF00);
        JsonNode a = json.readTree(upload(master, g, "map", "a.png", "image/png", img).getResponse().getContentAsString());
        JsonNode b = json.readTree(upload(master, g, "map", "otro-nombre.png", "image/png", img).getResponse().getContentAsString());
        assertThat(b.get("id").asString()).isEqualTo(a.get("id").asString());
    }

    @Test
    void rejectsNonImagesEvenIfNamedPng() throws Exception {
        U master = user();
        String g = game(master);
        byte[] svg = "<svg xmlns='http://www.w3.org/2000/svg'><script>alert(1)</script></svg>".getBytes(StandardCharsets.UTF_8);
        assertThat(status(upload(master, g, "map", "x.png", "image/png", svg))).isEqualTo(415);
        assertThat(status(upload(master, g, "map", "x.png", "image/png", "hola".getBytes()))).isEqualTo(415);
        // Firma PNG válida pero contenido corrupto.
        byte[] fake = new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3};
        assertThat(status(upload(master, g, "map", "x.png", "image/png", fake))).isEqualTo(400);
    }

    @Test
    void rejectsOversizedDimensionsAndFiles() throws Exception {
        U master = user();
        String g = game(master);
        assertThat(status(upload(master, g, "map", "grande.png", "image/png", png(9000, 10, 0)))).isEqualTo(400);
        byte[] huge = new byte[(2 << 20) + 1];
        assertThat(status(upload(master, g, "token", "t.png", "image/png", huge))).isEqualTo(413);
    }

    @Test
    void tokenImageMustBelongToTheGame() throws Exception {
        U master = user();
        String g = game(master), other = game(master);
        String mine = json.readTree(upload(master, g, "token", "t.png", "image/png", png(64, 64, 0x123456))
                .getResponse().getContentAsString()).get("key").asString();
        String foreign = json.readTree(upload(master, other, "token", "t.png", "image/png", png(64, 64, 0x654321))
                .getResponse().getContentAsString()).get("key").asString();
        String tok = json.readTree(mvc.perform(post("/api/v1/games/" + g + "/tokens").header("Authorization", "Bearer " + master.token())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"T\"}")).andReturn().getResponse().getContentAsString())
                .get("id").asString();
        MvcResult ok = mvc.perform(patch("/api/v1/tokens/" + tok).header("Authorization", "Bearer " + master.token())
                .contentType(MediaType.APPLICATION_JSON).content("{\"imageKey\":\"%s\"}".formatted(mine))).andReturn();
        assertThat(status(ok)).isEqualTo(200);
        assertThat(json.readTree(ok.getResponse().getContentAsString()).get("imageKey").asString()).isEqualTo(mine);
        assertThat(status(mvc.perform(patch("/api/v1/tokens/" + tok).header("Authorization", "Bearer " + master.token())
                .contentType(MediaType.APPLICATION_JSON).content("{\"imageKey\":\"%s\"}".formatted(foreign))).andReturn())).isEqualTo(400);
        MvcResult cleared = mvc.perform(patch("/api/v1/tokens/" + tok).header("Authorization", "Bearer " + master.token())
                .contentType(MediaType.APPLICATION_JSON).content("{\"clearImage\":true}")).andReturn();
        assertThat(json.readTree(cleared.getResponse().getContentAsString()).get("imageKey").isNull()).isTrue();
    }

    @Test
    void permissionsByRoleAndMembership() throws Exception {
        U master = user(), player = user(), stranger = user();
        String g = game(master, player);
        byte[] img = png(64, 64, 0x0000FF);
        assertThat(status(upload(player, g, "map", "m.png", "image/png", img))).isEqualTo(403);
        assertThat(status(upload(player, g, "avatar", "a.png", "image/png", img))).isEqualTo(201);
        assertThat(status(upload(stranger, g, "avatar", "a.png", "image/png", img))).isEqualTo(404);
        assertThat(status(upload(master, g, "raro", "a.png", "image/png", img))).isEqualTo(400);
    }
}
