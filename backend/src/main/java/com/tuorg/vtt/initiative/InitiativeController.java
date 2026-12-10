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

    /** Inicia el combate: avisa a los jugadores para que tiren y tira por las criaturas del máster. */
    @PostMapping("/games/{gameId}/combat/start")
    public InitiativeView start(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID gameId, @Valid @RequestBody StartCombatRequest req) {
        return initiative.start(gameId, uid(jwt), req.tokenIds());
    }

    /** Tira una iniciativa pendiente: el jugador al que le toca, o el máster. */
    @PostMapping("/initiative/{id}/roll")
    public InitiativeView roll(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestBody(required = false) RollEntryRequest req) {
        return initiative.roll(id, uid(jwt), req == null ? null : req.mode());
    }

    /** El máster tira por los que faltan. */
    @PostMapping("/games/{gameId}/combat/roll-pending")
    public InitiativeView rollPending(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID gameId) {
        return initiative.rollPending(gameId, uid(jwt));
    }

    @PostMapping("/games/{gameId}/combat/end")
    public ResponseEntity<Void> endCombat(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID gameId) {
        initiative.end(gameId, uid(jwt));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/games/{gameId}/initiative/end")
    public ResponseEntity<Void> end(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID gameId) {
        initiative.end(gameId, uid(jwt));
        return ResponseEntity.noContent().build();
    }
}
