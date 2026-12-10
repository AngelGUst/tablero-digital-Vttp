package com.tuorg.vtt.dice;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public final class DiceDtos {
    private DiceDtos() {}

    /** Petición de tirada por WebSocket (contracts.md §6.3). */
    public record RollRequest(Integer protocolVersion, String requestId, String type, UUID gameId, String expression,
                              String visibility, UUID actorId, String mode) {}

    public record RollDto(UUID rollId, UUID userId, String userName, UUID actorId, String expression,
                          Map<String, Object> result, String visibility, String requestId, Instant createdAt) {}
}
