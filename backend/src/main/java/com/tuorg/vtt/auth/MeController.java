package com.tuorg.vtt.auth;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import com.tuorg.vtt.game.GameDtos.GameSummary;
import com.tuorg.vtt.game.GameService;

@RestController
@RequestMapping("/api/v1/me")
public class MeController {

    public record MeResponse(UUID id, String username, String email, String displayName, List<GameSummary> memberships) {}

    private final AuthService auth;
    private final GameService games;

    public MeController(AuthService auth, GameService games) {
        this.auth = auth;
        this.games = games;
    }

    /** Usuario actual y sus partidas. */
    @GetMapping
    public MeResponse me(@AuthenticationPrincipal Jwt jwt) {
        UUID id = UUID.fromString(jwt.getSubject());
        var u = auth.findUser(id)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "Sesión no válida."));
        return new MeResponse(u.id(), u.username(), u.email(), u.displayName(), games.list(id));
    }
}
