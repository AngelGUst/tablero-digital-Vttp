package com.tuorg.vtt.ws;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

import org.springframework.context.annotation.Lazy;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Publica eventos con envelope estándar y {@code seq} por partida (contracts.md §5.1.1).
 * El {@code seq} se asigna y se envía dentro del mismo lock, así que el orden de envío coincide con el de seq.
 */
@Component
public class GameEvents {

    /** Cambia en cada arranque: el cliente descarta su lastSeq si cambia. */
    public static final UUID BOOT_ID = UUID.randomUUID();

    private static final class GameClock {
        final ReentrantLock lock = new ReentrantLock();
        long seq;
    }

    private final ConcurrentHashMap<UUID, GameClock> clocks = new ConcurrentHashMap<>();
    private final SimpMessagingTemplate broker;

    public GameEvents(@Lazy SimpMessagingTemplate broker) { this.broker = broker; }

    private GameClock clock(UUID gameId) { return clocks.computeIfAbsent(gameId, k -> new GameClock()); }

    /** Ejecuta {@code body} con el lock de la partida (reentrante). */
    public <T> T withLock(UUID gameId, Supplier<T> body) {
        GameClock c = clock(gameId);
        c.lock.lock();
        try { return body.get(); } finally { c.lock.unlock(); }
    }

    public long lastSeq(UUID gameId) { return withLock(gameId, () -> clock(gameId).seq); }

    /** Publica ya. Úsalo solo cuando no hay transacción pendiente (p. ej. estado en memoria). */
    public void publish(UUID gameId, String channel, String type, UUID sceneId, String by, Long version,
                        Map<String, Object> payload) {
        GameClock c = clock(gameId);
        c.lock.lock();
        try {
            Map<String, Object> ev = new LinkedHashMap<>();
            ev.put("protocolVersion", 1);
            ev.put("eventId", UUID.randomUUID().toString());
            ev.put("type", type);
            ev.put("gameId", gameId.toString());
            ev.put("sceneId", sceneId == null ? null : sceneId.toString());
            ev.put("by", by);
            if (version != null) ev.put("version", version);
            ev.put("seq", ++c.seq);
            ev.put("ts", Instant.now().toString());
            ev.putAll(payload);
            broker.convertAndSend("/topic/games/" + gameId + "/" + channel, (Object) ev);
        } finally {
            c.lock.unlock();
        }
    }

    /** Publica tras el commit de la transacción en curso (o ya, si no hay ninguna). */
    public void publishAfterCommit(UUID gameId, String channel, String type, UUID sceneId, String by, Long version,
                                   Map<String, Object> payload) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { publish(gameId, channel, type, sceneId, by, version, payload); }
            });
        } else {
            publish(gameId, channel, type, sceneId, by, version, payload);
        }
    }

    /**
     * Evento efímero a un topic, sin {@code seq} ni lock: no forma parte del estado reconstruible,
     * así que el cliente no lo bufferea ni lo cuenta para detectar huecos (contracts.md §5.1.1).
     */
    public void broadcast(UUID gameId, String channel, String type, UUID sceneId, String by, Map<String, Object> payload) {
        Map<String, Object> ev = new LinkedHashMap<>();
        ev.put("protocolVersion", 1);
        ev.put("eventId", UUID.randomUUID().toString());
        ev.put("type", type);
        ev.put("gameId", gameId.toString());
        ev.put("sceneId", sceneId == null ? null : sceneId.toString());
        ev.put("by", by);
        ev.put("ts", Instant.now().toString());
        ev.putAll(payload);
        broker.convertAndSend("/topic/games/" + gameId + "/" + channel, (Object) ev);
    }

    /** Evento a la cola personal de un usuario: sin {@code seq}, no forma parte del estado reconstruible (§5.1.1). */
    public void sendToUser(String targetUserId, String queue, String type, UUID gameId, UUID by, Map<String, Object> payload) {
        Map<String, Object> ev = new LinkedHashMap<>();
        ev.put("protocolVersion", 1);
        ev.put("eventId", UUID.randomUUID().toString());
        ev.put("type", type);
        ev.put("gameId", gameId.toString());
        ev.put("by", by.toString());
        ev.put("ts", Instant.now().toString());
        ev.putAll(payload);
        broker.convertAndSendToUser(targetUserId, queue, ev);
    }

    /** Envía un ERROR a la cola personal del usuario (sin seq). */
    public void sendError(String userId, WsException ex, String requestId) {
        Map<String, Object> err = new LinkedHashMap<>();
        err.put("protocolVersion", 1);
        err.put("eventId", UUID.randomUUID().toString());
        err.put("type", "ERROR");
        err.put("code", ex.code());
        err.put("message", ex.getMessage());
        err.put("requestId", requestId);
        err.put("correlationId", UUID.randomUUID().toString());
        err.put("retryable", ex.retryable());
        err.put("retryAfterMs", ex.retryAfterMs());
        err.put("ts", Instant.now().toString());
        broker.convertAndSendToUser(userId, "/queue/errors", err);
    }
}
