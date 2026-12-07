package com.tuorg.vtt.auth;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.tuorg.vtt.auth.AuthDtos.UserDto;

@RestController
@RequestMapping("/api/v1/me")
public class MeController {

    private final AuthService auth;

    public MeController(AuthService auth) { this.auth = auth; }

    /** Usuario actual. Las membresías se añaden cuando exista el módulo de partidas. */
    @GetMapping
    public UserDto me(@AuthenticationPrincipal Jwt jwt) {
        return auth.findUser(UUID.fromString(jwt.getSubject()))
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "Sesión no válida."));
    }
}
