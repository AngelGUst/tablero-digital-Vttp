package com.tuorg.vtt.game;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import com.tuorg.vtt.auth.RateLimiter;
import com.tuorg.vtt.game.GameDtos.*;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/games")
public class GameController {

    private final GameService games;
    private final RateLimiter limiter;

    public GameController(GameService games, RateLimiter limiter) {
        this.games = games;
        this.limiter = limiter;
    }

    private static UUID uid(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }

    @GetMapping
    public List<GameSummary> list(@AuthenticationPrincipal Jwt jwt) { return games.list(uid(jwt)); }

    @PostMapping
    public ResponseEntity<GameDto> create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateGameRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(games.create(uid(jwt), req.name()));
    }

    @GetMapping("/{id}")
    public GameDto get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return games.get(id, uid(jwt)); }

    @PatchMapping("/{id}")
    public GameDto update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody UpdateGameRequest req) {
        return games.update(id, uid(jwt), req.name(), req.settings());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        games.delete(id, uid(jwt));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/join")
    public GameDto join(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody JoinRequest req) {
        // Frena la adivinación de códigos de invitación.
        limiter.check("join:" + jwt.getSubject(), 20, Duration.ofMinutes(10));
        return games.join(uid(jwt), req.inviteCode(), req.role());
    }

    @PostMapping("/{id}/invite/rotate")
    public GameDto rotate(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return games.rotateInvite(id, uid(jwt));
    }

    @DeleteMapping("/{id}/members/me")
    public ResponseEntity<Void> leave(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        games.leave(id, uid(jwt));
        return ResponseEntity.noContent().build();
    }
}
