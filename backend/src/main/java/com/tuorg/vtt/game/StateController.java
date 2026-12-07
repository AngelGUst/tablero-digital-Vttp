package com.tuorg.vtt.game;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.tuorg.vtt.auth.RateLimiter;

@RestController
@RequestMapping("/api/v1/games/{gameId}/state")
public class StateController {

    private final StateService state;
    private final RateLimiter limiter;

    public StateController(StateService state, RateLimiter limiter) {
        this.state = state;
        this.limiter = limiter;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID gameId) {
        limiter.check("state:" + jwt.getSubject(), 30, Duration.ofMinutes(1));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(state.snapshot(gameId, UUID.fromString(jwt.getSubject())));
    }
}
