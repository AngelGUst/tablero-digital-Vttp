package com.tuorg.vtt.dice;

import java.util.List;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.tuorg.vtt.dice.DiceDtos.RollDto;

@RestController
@RequestMapping("/api/v1/games/{gameId}/dice")
public class DiceController {

    private final DiceService dice;

    public DiceController(DiceService dice) { this.dice = dice; }

    @GetMapping
    public List<RollDto> history(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID gameId,
                                 @RequestParam(defaultValue = "50") int limit) {
        return dice.history(gameId, UUID.fromString(jwt.getSubject()), limit);
    }
}
