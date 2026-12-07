package com.tuorg.vtt.scene;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import com.tuorg.vtt.scene.SceneDtos.*;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1")
public class SceneController {

    private final SceneCrudService scenes;

    public SceneController(SceneCrudService scenes) { this.scenes = scenes; }

    private static UUID uid(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }

    @GetMapping("/games/{gameId}/scenes")
    public List<SceneDto> list(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID gameId) { return scenes.list(gameId, uid(jwt)); }

    @PostMapping("/games/{gameId}/scenes")
    public ResponseEntity<SceneDto> create(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID gameId,
                                           @Valid @RequestBody CreateSceneRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(scenes.create(gameId, uid(jwt), req));
    }

    @PutMapping("/games/{gameId}/scenes/order")
    public List<SceneDto> reorder(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID gameId, @Valid @RequestBody ReorderRequest req) {
        return scenes.reorder(gameId, uid(jwt), req.ids());
    }

    @PatchMapping("/scenes/{id}")
    public SceneDto update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody UpdateSceneRequest req) {
        return scenes.update(id, uid(jwt), req);
    }

    @DeleteMapping("/scenes/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        scenes.delete(id, uid(jwt));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/scenes/{id}/activate")
    public ResponseEntity<Void> activate(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        scenes.activate(id, uid(jwt));
        return ResponseEntity.noContent().build();
    }
}
