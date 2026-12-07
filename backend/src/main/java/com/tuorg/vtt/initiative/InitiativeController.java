package com.tuorg.vtt.initiative;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import com.tuorg.vtt.initiative.InitiativeDtos.*;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1")
public class InitiativeController {

    private final InitiativeService initiative;

    public InitiativeController(InitiativeService initiative) { this.initiative = initiative; }

    private static UUID uid(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }

    @GetMapping("/games/{gameId}/initiative")
    public InitiativeView get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID gameId) { return initiative.view(gameId, uid(jwt)); }

    @PostMapping("/games/{gameId}/initiative")
    public ResponseEntity<EntryDto> add(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID gameId, @Valid @RequestBody AddEntryRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(initiative.add(gameId, uid(jwt), req));
    }

    @PatchMapping("/initiative/{id}")
    public EntryDto update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody UpdateEntryRequest req) {
        return initiative.update(id, uid(jwt), req);
    }

    @DeleteMapping("/initiative/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        initiative.delete(id, uid(jwt));
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/games/{gameId}/initiative/order")
    public InitiativeView reorder(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID gameId, @Valid @RequestBody OrderRequest req) {
        return initiative.reorder(gameId, uid(jwt), req.ids());
    }

    @PostMapping("/games/{gameId}/initiative/next")
    public InitiativeView next(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID gameId) { return initiative.next(gameId, uid(jwt)); }

    @PostMapping("/games/{gameId}/initiative/end")
    public ResponseEntity<Void> end(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID gameId) {
        initiative.end(gameId, uid(jwt));
        return ResponseEntity.noContent().build();
    }
}
