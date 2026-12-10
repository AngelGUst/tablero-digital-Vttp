package com.tuorg.vtt.token;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.tuorg.vtt.token.TokenDtos.CreateTokenRequest;
import com.tuorg.vtt.token.TokenDtos.TokenDto;
import com.tuorg.vtt.token.TokenDtos.UpdateTokenRequest;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1")
public class TokenController {

    private final TokenService tokens;
    private final TokenDuplicateService duplicates;

    public TokenController(TokenService tokens, TokenDuplicateService duplicates) {
        this.tokens = tokens;
        this.duplicates = duplicates;
    }

    /** Crea un token en la escena activa (solo máster). */
    @PostMapping("/games/{gameId}/tokens")
    public ResponseEntity<TokenDto> create(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID gameId,
                                           @Valid @RequestBody CreateTokenRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(tokens.create(gameId, UUID.fromString(jwt.getSubject()), req));
    }

    /** Edita un token: nombre, color, visibilidad, bloqueo y dueño (solo máster). */
    @PatchMapping("/tokens/{id}")
    public TokenDto update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody UpdateTokenRequest req) {
        return tokens.update(id, UUID.fromString(jwt.getSubject()), req);
    }

    /** Copia el token a su lado; si su ficha es de PNJ o monstruo, también la copia (solo máster). */
    @PostMapping("/tokens/{id}/duplicate")
    public ResponseEntity<TokenDto> duplicate(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return ResponseEntity.status(HttpStatus.CREATED).body(duplicates.duplicate(id, UUID.fromString(jwt.getSubject())));
    }

    @DeleteMapping("/tokens/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        duplicates.delete(id, UUID.fromString(jwt.getSubject())); // con la ficha copiada, si se queda sin tokens
        return ResponseEntity.noContent().build();
    }
}
