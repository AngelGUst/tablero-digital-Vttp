package com.tuorg.vtt.actor;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import com.tuorg.vtt.actor.ActorDtos.*;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1")
public class ActorController {

    private final ActorService actors;

    public ActorController(ActorService actors) { this.actors = actors; }

    private static UUID uid(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }

    @GetMapping("/games/{gameId}/actors")
    public ActorList list(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID gameId) { return actors.list(gameId, uid(jwt)); }

    @PostMapping("/games/{gameId}/actors")
    public ResponseEntity<ActorFull> create(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID gameId, @Valid @RequestBody CreateActorRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(actors.create(gameId, uid(jwt), req));
    }

    @GetMapping("/actors/{id}")
    public Object get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return actors.get(id, uid(jwt)); }

    @PatchMapping("/actors/{id}")
    public ActorFull update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody UpdateActorRequest req) {
        return actors.update(id, uid(jwt), req);
    }

    @DeleteMapping("/actors/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        actors.delete(id, uid(jwt));
        return ResponseEntity.noContent().build();
    }
}
