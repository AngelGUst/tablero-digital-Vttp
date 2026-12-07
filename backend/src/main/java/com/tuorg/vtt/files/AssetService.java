package com.tuorg.vtt.files;

import java.io.IOException;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.tuorg.vtt.auth.ApiException;
import com.tuorg.vtt.auth.RateLimiter;
import com.tuorg.vtt.game.GameService;

@Service
public class AssetService {

    public record AssetDto(UUID id, String key, String kind, String mime, long size, int width, int height) {}

    private static final Set<String> KINDS = Set.of("map", "token", "avatar", "attachment");
    private static final Map<String, Long> MAX_BYTES = Map.of(
            "map", 10L << 20, "token", 2L << 20, "avatar", 2L << 20, "attachment", 5L << 20);

    private final JdbcClient jdbc;
    private final AssetStorage storage;
    private final GameService games;
    private final RateLimiter limiter;

    public AssetService(JdbcClient jdbc, AssetStorage storage, GameService games, RateLimiter limiter) {
        this.jdbc = jdbc;
        this.storage = storage;
        this.games = games;
        this.limiter = limiter;
    }

    public AssetDto upload(UUID gameId, UUID userId, String kind, MultipartFile file) {
        String role = games.roleOf(gameId, userId); // 404 si no es miembro
        if (!KINDS.contains(kind)) throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Tipo de archivo desconocido.");
        // Cualquier miembro puede subir su avatar; el resto de recursos de la partida son del máster.
        if (!"avatar".equals(kind) && !"master".equals(role)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Solo el máster puede subir este tipo de archivo.");
        }
        limiter.check("upload:" + userId, 30, Duration.ofHours(1));
        if (file == null || file.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Falta el archivo.");
        if (file.getSize() > MAX_BYTES.get(kind)) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE",
                    "El archivo supera el máximo de " + (MAX_BYTES.get(kind) >> 20) + " MB para '" + kind + "'.");
        }
        byte[] bytes;
        try { bytes = file.getBytes(); }
        catch (IOException e) { throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "No se pudo leer el archivo."); }

        ImageInspector.Info img = ImageInspector.inspect(bytes);
        String sha = sha256(bytes);
        // Direccionado por contenido: el mismo archivo da la misma clave, así que subirlo dos veces no duplica nada.
        String key = "games/%s/%s/%s.%s".formatted(gameId, kind, sha, img.ext());

        AssetDto existing = find(key);
        if (existing != null) return existing;

        storage.put(key, bytes, img.mime());
        jdbc.sql("""
                INSERT INTO vtt.assets (game_id, uploaded_by, object_key, kind, mime, size_bytes, sha256, width, height)
                VALUES (:g, :u, :k, :kind, :m, :s, :h, :w, :ht)
                ON CONFLICT (object_key) DO NOTHING
                """).param("g", gameId).param("u", userId).param("k", key).param("kind", kind).param("m", img.mime())
                .param("s", (long) bytes.length).param("h", sha).param("w", img.width()).param("ht", img.height()).update();
        return find(key);
    }

    private AssetDto find(String key) {
        return jdbc.sql("SELECT id, object_key, kind, mime, size_bytes, width, height FROM vtt.assets WHERE object_key = :k")
                .param("k", key)
                .query((rs, n) -> new AssetDto(rs.getObject("id", UUID.class), rs.getString("object_key"), rs.getString("kind"),
                        rs.getString("mime"), rs.getLong("size_bytes"), rs.getInt("width"), rs.getInt("height")))
                .optional().orElse(null);
    }

    private static String sha256(byte[] b) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b)); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
