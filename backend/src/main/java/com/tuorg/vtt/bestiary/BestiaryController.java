package com.tuorg.vtt.bestiary;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import com.tuorg.vtt.bestiary.BestiaryService.Entry;
import com.tuorg.vtt.bestiary.BestiaryService.SaveRequest;
import com.tuorg.vtt.bestiary.BestiaryService.SpawnRequest;
import com.tuorg.vtt.token.TokenDtos.TokenDto;

/** Bestiario del usuario: privado, reutilizable en todas las partidas donde es máster. */
@RestController
@RequestMapping("/api/v1")
public class BestiaryController {

    private final BestiaryService bestiary;

    public BestiaryController(BestiaryService bestiary) { this.bestiary = bestiary; }

    private static UUID uid(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }

    @GetMapping("/bestiary")
    public List<Entry> list(@AuthenticationPrincipal Jwt jwt) { return bestiary.list(uid(jwt)); }

    @GetMapping("/bestiary/{id}")
    public Entry get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return bestiary.get(id, uid(jwt)); }

    @PostMapping("/bestiary")
    public ResponseEntity<Entry> create(@AuthenticationPrincipal Jwt jwt, @RequestBody SaveRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(bestiary.create(uid(jwt), req));
    }

    @PutMapping("/bestiary/{id}")
    public Entry update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestBody SaveRequest req) {
        return bestiary.update(id, uid(jwt), req);
    }

    @DeleteMapping("/bestiary/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        bestiary.delete(id, uid(jwt));
        return ResponseEntity.noContent().build();
    }

    /** Saca criaturas de mi bestiario a la escena activa de una partida donde soy máster. */
    @PostMapping("/games/{gameId}/bestiary/{id}/spawn")
    public ResponseEntity<List<TokenDto>> spawn(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID gameId, @PathVariable UUID id,
                                                @RequestBody SpawnRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(bestiary.spawn(gameId, id, uid(jwt), req));
    }
}
