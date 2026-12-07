package com.tuorg.vtt.files;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.tuorg.vtt.files.AssetService.AssetDto;

@RestController
@RequestMapping("/api/v1/games/{gameId}/files")
public class FileController {

    private final AssetService assets;

    public FileController(AssetService assets) { this.assets = assets; }

    /** Sube una imagen (multipart: {@code file} y {@code kind} = map | token | avatar | attachment). */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<AssetDto> upload(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID gameId,
                                           @RequestParam("kind") String kind, @RequestParam("file") MultipartFile file) {
        return ResponseEntity.status(HttpStatus.CREATED).body(assets.upload(gameId, UUID.fromString(jwt.getSubject()), kind, file));
    }
}
