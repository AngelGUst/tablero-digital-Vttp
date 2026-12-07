package com.tuorg.vtt.ws;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;

import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;
import org.springframework.web.socket.messaging.SessionSubscribeEvent;

/**
 * Quién está conectado a cada partida (contracts.md §9). Solo en memoria.
 * El estado y su evento se cambian dentro del lock de la partida, así el snapshot y el {@code seq} son coherentes.
 */
@Component
public class PresenceService {

    private record Online(String displayName, String role, Instant since, Set<String> sessions) {}

    private final Map<UUID, Map<UUID, Online>> byGame = new ConcurrentHashMap<>();
    private final Map<String, Set<UUID>> gamesBySession = new ConcurrentHashMap<>();
    private final Map<String, UUID> userBySession = new ConcurrentHashMap<>();

    private final GameEvents events;
    private final JdbcClient jdbc;

    public PresenceService(GameEvents events, JdbcClient jdbc) {
        this.events = events;
        this.jdbc = jdbc;
    }

    /** Solo llega si el interceptor autorizó la suscripción: basta el primer topic de la partida. */
    @EventListener
    public void onSubscribe(SessionSubscribeEvent e) {
        StompHeaderAccessor acc = StompHeaderAccessor.wrap(e.getMessage());
        String dest = acc.getDestination();
        if (dest == null || e.getUser() == null) return;
        Matcher m = StompAuthInterceptor.TOPIC.matcher(dest);
        if (!m.matches()) return;
        join(UUID.fromString(m.group(1)), UUID.fromString(e.getUser().getName()), acc.getSessionId());
    }

    /** Puede dispararse más de una vez por sesión: es idempotente. */
    @EventListener
    public void onDisconnect(SessionDisconnectEvent e) {
        String sessionId = e.getSessionId();
        Set<UUID> games = gamesBySession.remove(sessionId);
        UUID userId = userBySession.remove(sessionId);
        if (games == null || userId == null) return;
        for (UUID gameId : games) leave(gameId, userId, sessionId);
    }

    private void join(UUID gameId, UUID userId, String sessionId) {
        if (!gamesBySession.computeIfAbsent(sessionId, k -> ConcurrentHashMap.newKeySet()).add(gameId)) return;
        userBySession.put(sessionId, userId);
        events.withLock(gameId, () -> {
            Map<UUID, Online> users = byGame.computeIfAbsent(gameId, k -> new ConcurrentHashMap<>());
            Online current = users.get(userId);
            if (current != null) {
                current.sessions().add(sessionId);
                return null;
            }
            Online online = jdbc.sql("""
                    SELECT COALESCE(u.display_name, u.username) AS display_name, m.role
                    FROM vtt.members m JOIN vtt.users u ON u.id = m.user_id WHERE m.game_id = :g AND m.user_id = :u
                    """).param("g", gameId).param("u", userId)
                    .query((rs, n) -> new Online(rs.getString("display_name"), rs.getString("role"), Instant.now(),
                            new HashSet<>(List.of(sessionId))))
                    .optional().orElse(null);
            if (online == null) return null;
            users.put(userId, online);
            events.publish(gameId, "presence", "PRESENCE_JOINED", null, userId.toString(), null,
                    Map.of("member", dto(userId, online)));
            return null;
        });
    }

    private void leave(UUID gameId, UUID userId, String sessionId) {
        events.withLock(gameId, () -> {
            Map<UUID, Online> users = byGame.get(gameId);
            Online online = users == null ? null : users.get(userId);
            if (online == null || !online.sessions().remove(sessionId) || !online.sessions().isEmpty()) return null;
            users.remove(userId);
            events.publish(gameId, "presence", "PRESENCE_LEFT", null, userId.toString(), null,
                    Map.of("userId", userId.toString(), "sessions", 0));
            return null;
        });
    }

    /** Conectados ahora (para el snapshot). */
    public List<Map<String, Object>> list(UUID gameId) {
        return events.withLock(gameId, () -> {
            List<Map<String, Object>> out = new ArrayList<>();
            byGame.getOrDefault(gameId, Map.of()).forEach((userId, o) -> out.add(dto(userId, o)));
            return out;
        });
    }

    private static Map<String, Object> dto(UUID userId, Online o) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("userId", userId.toString());
        m.put("displayName", o.displayName());
        m.put("role", o.role());
        m.put("sessions", o.sessions().size());
        m.put("since", o.since().toString());
        return m;
    }
}
