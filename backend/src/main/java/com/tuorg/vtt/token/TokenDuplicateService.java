package com.tuorg.vtt.token;

import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.tuorg.vtt.actor.ActorService;
import com.tuorg.vtt.token.TokenDtos.TokenDto;

/**
 * Duplicar un token y borrarlo junto con su ficha copiada (docs/plan-mejoras.md, lote 3).
 * Aparte de {@link TokenService} porque necesita las fichas,
 * y {@link ActorService} ya depende de los tokens.
 */
@Service
public class TokenDuplicateService {

    private static final Pattern NUMBERED = Pattern.compile("^(.*?) (\\d+)$");

    private final TokenService tokens;
    private final ActorService actors;

    public TokenDuplicateService(TokenService tokens, ActorService actors) {
        this.tokens = tokens;
        this.actors = actors;
    }

    @Transactional
    public TokenDto duplicate(UUID tokenId, UUID userId) {
        TokenDto src = tokens.currentForMaster(tokenId, userId);
        String name = nextName(src.name(), tokens.namesInScene(src.sceneId()));
        UUID actorId = src.actorId() == null ? null : actors.copyForToken(src.actorId(), name, userId);
        return tokens.insertCopy(tokenId, name, actorId, userId);
    }

    /** Borra el token y, si su ficha era una copia hecha al duplicar y ya no la usa nadie, también la ficha. */
    @Transactional
    public void delete(UUID tokenId, UUID userId) {
        UUID actorId = tokens.currentForMaster(tokenId, userId).actorId();
        tokens.delete(tokenId, userId);
        if (actorId != null) actors.deleteCopyIfUnused(actorId, userId);
    }

    /** "Goblin" o "Goblin 2" → el siguiente número libre de la escena: "Goblin 3". El original cuenta como 1. */
    static String nextName(String name, List<String> taken) {
        Matcher m = NUMBERED.matcher(name);
        String base = m.matches() ? m.group(1) : name;
        int max = 1;
        for (String other : taken) {
            Matcher o = NUMBERED.matcher(other);
            if (o.matches() && o.group(1).equals(base) && o.group(2).length() < 9) max = Math.max(max, Integer.parseInt(o.group(2)));
        }
        String suffix = " " + (max + 1);
        return (base.length() + suffix.length() > 200 ? base.substring(0, 200 - suffix.length()) : base) + suffix;
    }
}
