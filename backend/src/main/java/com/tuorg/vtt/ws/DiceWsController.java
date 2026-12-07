package com.tuorg.vtt.ws;

import java.security.Principal;
import java.util.UUID;

import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Controller;

import com.tuorg.vtt.dice.DiceDtos.RollRequest;
import com.tuorg.vtt.dice.DiceService;

@Controller
public class DiceWsController {

    private final DiceService dice;
    private final GameEvents events;

    public DiceWsController(DiceService dice, GameEvents events) {
        this.dice = dice;
        this.events = events;
    }

    @MessageMapping("/games/{gameId}/dice.roll")
    public void roll(@DestinationVariable UUID gameId, Principal principal, @Payload RollRequest req) {
        try {
            dice.roll(gameId, UUID.fromString(principal.getName()), req);
        } catch (WsException ex) {
            events.sendError(principal.getName(), ex, req.requestId());
        }
    }
}
