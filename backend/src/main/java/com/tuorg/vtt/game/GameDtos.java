package com.tuorg.vtt.game;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class GameDtos {
    private GameDtos() {}

    public record CreateGameRequest(@NotBlank @Size(max = 200) String name) {}

    /** Todos los campos son opcionales: solo se cambia lo que venga informado. */
    public record UpdateGameRequest(@Size(min = 1, max = 200) String name, Map<String, Object> settings) {}

    public record JoinRequest(
            @NotBlank @Size(max = 12) String inviteCode,
            @Pattern(regexp = "player|spectator") String role) {}

    /** Resumen para listados y para /me. */
    public record GameSummary(UUID id, String name, String role, Instant createdAt) {}

    public record GameDto(UUID id, String name, String role, String system, Map<String, Object> settings,
                          String inviteCode, Instant inviteExpiresAt, Instant createdAt) {}
}
