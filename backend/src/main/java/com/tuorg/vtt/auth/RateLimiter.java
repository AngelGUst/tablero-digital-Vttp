package com.tuorg.vtt.auth;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

/** Ventana deslizante en memoria. Suficiente para una sola instancia (ver ADR de despliegue). */
@Component
public class RateLimiter {

    private final ConcurrentHashMap<String, ArrayDeque<Long>> hits = new ConcurrentHashMap<>();

    /** Registra un intento; lanza 429 si se supera {@code max} dentro de {@code window}. */
    public void check(String key, int max, Duration window) {
        long now = System.nanoTime();
        long limit = now - window.toNanos();
        ArrayDeque<Long> q = hits.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (q) {
            while (!q.isEmpty() && q.peekFirst() < limit) q.pollFirst();
            if (q.size() >= max) {
                throw new ApiException(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS,
                        "RATE_LIMITED", "Demasiados intentos. Inténtalo más tarde.");
            }
            q.addLast(now);
        }
    }

    public void reset() { hits.clear(); }
}
