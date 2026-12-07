package com.tuorg.vtt.token;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.tuorg.vtt.token.TokenDtos.CreateTokenRequest;
import com.tuorg.vtt.token.TokenDtos.TokenDto;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/games/{gameId}/tokens")
public class TokenController {

    private final TokenService tokens;

    public TokenController(TokenService tokens) { this.tokens = tokens; }

    /** Crea un token en la escena activa (solo máster). */
    @PostMapping
    public ResponseEntity<TokenDto> create(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID gameId,
                                           @Valid @RequestBody CreateTokenRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(tokens.create(gameId, UUID.fromString(jwt.getSubject()), req));
    }
}
