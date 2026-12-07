package com.tuorg.vtt.ws;

import java.security.Principal;
import java.util.UUID;

import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Controller;

import com.tuorg.vtt.token.TokenDtos.MoveRequest;
import com.tuorg.vtt.token.TokenService;

/** Destinos de envío del MVP (contracts.md §4.3). Los errores van a /user/queue/errors con el requestId. */
@Controller
public class TokenWsController {

    private final TokenService tokens;
    private final GameEvents events;

    public TokenWsController(TokenService tokens, GameEvents events) {
        this.tokens = tokens;
        this.events = events;
    }

    @MessageMapping("/games/{gameId}/tokens.move")
    public void move(@DestinationVariable UUID gameId, Principal principal, @Payload MoveRequest req) {
        handle(gameId, principal, req, false);
    }

    @MessageMapping("/games/{gameId}/tokens.moveEnd")
    public void moveEnd(@DestinationVariable UUID gameId, Principal principal, @Payload MoveRequest req) {
        handle(gameId, principal, req, true);
    }

    private void handle(UUID gameId, Principal principal, MoveRequest req, boolean end) {
        try {
            tokens.move(gameId, UUID.fromString(principal.getName()), req, end);
        } catch (WsException ex) {
            events.sendError(principal.getName(), ex, req.requestId());
        }
    }
}
