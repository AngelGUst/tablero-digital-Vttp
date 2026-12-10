package com.tuorg.vtt.ws;

import java.security.Principal;
import java.util.UUID;

import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Controller;

import com.tuorg.vtt.pointer.PointerService;
import com.tuorg.vtt.pointer.PointerService.PingRequest;
import com.tuorg.vtt.pointer.PointerService.RulerRequest;

/** Ping y regla compartida (contracts.md §6.5): se reenvían a /topic/games/{id}/pointers sin guardarse. */
@Controller
public class PointerWsController {

    private final PointerService pointers;
    private final GameEvents events;

    public PointerWsController(PointerService pointers, GameEvents events) {
        this.pointers = pointers;
        this.events = events;
    }

    @MessageMapping("/games/{gameId}/pointer.ping")
    public void ping(@DestinationVariable UUID gameId, Principal principal, @Payload PingRequest req) {
        try {
            pointers.ping(gameId, UUID.fromString(principal.getName()), req);
        } catch (WsException ex) {
            events.sendError(principal.getName(), ex, req.requestId());
        }
    }

    @MessageMapping("/games/{gameId}/pointer.ruler")
    public void ruler(@DestinationVariable UUID gameId, Principal principal, @Payload RulerRequest req) {
        try {
            pointers.ruler(gameId, UUID.fromString(principal.getName()), req);
        } catch (WsException ex) {
            events.sendError(principal.getName(), ex, req.requestId());
        }
    }
}
