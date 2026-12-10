package com.tuorg.vtt.ws;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.stereotype.Component;

import com.tuorg.vtt.auth.ApiException;
import com.tuorg.vtt.auth.AuthService;
import com.tuorg.vtt.auth.RateLimiter;
import com.tuorg.vtt.game.GameService;

/** Autentica CONNECT y autoriza SUBSCRIBE/SEND (contracts.md §3). */
@Component
public class StompAuthInterceptor implements ChannelInterceptor {

    private static final String UUID_RE = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
    static final Pattern TOPIC = Pattern.compile("^/topic/games/(" + UUID_RE + ")/(tokens|initiative|dice|scene|actors|presence|pointers|dm)$");
    static final Pattern USER_DICE = Pattern.compile("^/user/queue/games/(" + UUID_RE + ")/dice$");
    static final Pattern SEND = Pattern.compile("^/app/games/(" + UUID_RE + ")/(tokens\\.move|tokens\\.moveEnd|dice\\.roll|pointer\\.ping|pointer\\.ruler)$");

    private static final String ATTR_EXPIRES = "expiresAt";

    private final JwtDecoder decoder;
    private final AuthService auth;
    private final GameService games;
    private final RateLimiter limiter;
    private final GameEvents events;

    public StompAuthInterceptor(JwtDecoder decoder, AuthService auth, GameService games, RateLimiter limiter, GameEvents events) {
        this.decoder = decoder;
        this.auth = auth;
        this.games = games;
        this.limiter = limiter;
        this.events = events;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor acc = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (acc == null || acc.getCommand() == null) return message;
        StompCommand cmd = acc.getCommand();
        if (cmd == StompCommand.CONNECT) {
            connect(acc);
        } else if (cmd == StompCommand.SUBSCRIBE) {
            subscribe(acc);
        } else if (cmd == StompCommand.SEND) {
            return send(acc, message);
        }
        return message;
    }

    private void connect(StompHeaderAccessor acc) {
        if (!"1".equals(acc.getFirstNativeHeader("X-VTT-Protocol"))) {
            throw new WsException("UNSUPPORTED_PROTOCOL", "Versión de protocolo no soportada.");
        }
        String header = acc.getFirstNativeHeader("Authorization");
        if (header == null || !header.startsWith("Bearer ")) {
            throw new WsException("UNAUTHENTICATED", "Falta el token de acceso.");
        }
        Jwt jwt;
        try {
            jwt = decoder.decode(header.substring(7).trim());
        } catch (JwtValidationException ex) {
            boolean expired = ex.getMessage() != null && ex.getMessage().toLowerCase().contains("expired");
            throw new WsException(expired ? "TOKEN_EXPIRED" : "UNAUTHENTICATED", "Token no válido.");
        } catch (RuntimeException ex) {
            throw new WsException("UNAUTHENTICATED", "Token no válido.");
        }
        UUID userId = UUID.fromString(jwt.getSubject());
        if (auth.findUser(userId).isEmpty()) throw new WsException("UNAUTHENTICATED", "Usuario no válido.");
        acc.setUser(new UsernamePasswordAuthenticationToken(userId.toString(), null, List.of()));
        Map<String, Object> attrs = acc.getSessionAttributes();
        if (attrs != null) attrs.put(ATTR_EXPIRES, jwt.getExpiresAt());
    }

    private void subscribe(StompHeaderAccessor acc) {
        UUID userId = requireUser(acc);
        requireNotExpired(acc);
        try {
            limiter.check("sub:" + acc.getSessionId(), 30, Duration.ofMinutes(1));
        } catch (ApiException ex) {
            throw new WsException("RATE_LIMITED", "Demasiadas suscripciones.", true, 60_000L);
        }
        String dest = acc.getDestination();
        if (dest == null) throw new WsException("UNKNOWN_DESTINATION", "Destino no permitido.");
        if ("/user/queue/errors".equals(dest)) return;
        Matcher d = USER_DICE.matcher(dest);
        if (d.matches()) {
            roleOrThrow(UUID.fromString(d.group(1)), userId);
            return;
        }
        Matcher m = TOPIC.matcher(dest);
        if (!m.matches()) throw new WsException("UNKNOWN_DESTINATION", "Destino no permitido.");
        String role = roleOrThrow(UUID.fromString(m.group(1)), userId);
        if ("dm".equals(m.group(2)) && !"master".equals(role)) {
            throw new WsException("NOT_MASTER", "Solo el máster puede suscribirse a este canal.");
        }
    }

    /** En SEND los errores no cierran la sesión: se responden por la cola de errores y se descarta el frame. */
    private Message<?> send(StompHeaderAccessor acc, Message<?> message) {
        UUID userId = requireUser(acc);
        requireNotExpired(acc);
        try {
            String dest = acc.getDestination();
            Matcher m = dest == null ? null : SEND.matcher(dest);
            if (m == null || !m.matches()) throw new WsException("UNKNOWN_DESTINATION", "Destino no permitido.");
            roleOrThrow(UUID.fromString(m.group(1)), userId);
            return message;
        } catch (WsException ex) {
            events.sendError(userId.toString(), ex, null);
            return null;
        }
    }

    private UUID requireUser(StompHeaderAccessor acc) {
        if (acc.getUser() == null) throw new WsException("UNAUTHENTICATED", "Sesión no autenticada.");
        return UUID.fromString(acc.getUser().getName());
    }

    private void requireNotExpired(StompHeaderAccessor acc) {
        Map<String, Object> attrs = acc.getSessionAttributes();
        Object exp = attrs == null ? null : attrs.get(ATTR_EXPIRES);
        if (exp instanceof Instant t && t.isBefore(Instant.now())) {
            throw new WsException("TOKEN_EXPIRED", "El token de acceso ha caducado.", true, null);
        }
    }

    private String roleOrThrow(UUID gameId, UUID userId) {
        try {
            return games.roleOf(gameId, userId);
        } catch (ApiException ex) {
            throw new WsException("NOT_MEMBER", "No perteneces a esta partida.");
        }
    }
}
