package com.tuorg.vtt.token;

import java.time.Instant;
import java.util.UUID;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class TokenDtos {
    private TokenDtos() {}

    public record TokenDto(UUID id, UUID sceneId, UUID actorId, String name, String imageKey, double x, double y,
                           double width, double height, double rotation, String color, boolean visible, boolean locked,
                           int zIndex, long version, String layer, UUID ownerId, Instant updatedAt) {}

    public record CreateTokenRequest(
            @NotBlank @Size(max = 200) String name,
            @DecimalMin("-1000000") @DecimalMax("1000000") Double x,
            @DecimalMin("-1000000") @DecimalMax("1000000") Double y,
            @Pattern(regexp = "#[0-9a-fA-F]{6}") String color,
            Boolean visible,
            UUID ownerId) {}

    /** Campos opcionales: solo cambia lo que venga informado. {@code clearOwner} quita el dueño. */
    public record UpdateTokenRequest(
            @Size(min = 1, max = 200) String name,
            @Pattern(regexp = "#[0-9a-fA-F]{6}") String color,
            Boolean visible,
            Boolean locked,
            UUID ownerId,
            Boolean clearOwner,
            UUID actorId,
            Boolean clearActor) {}

    /** Petición de movimiento por WebSocket (contracts.md §6.1). */
    public record MoveRequest(Integer protocolVersion, String requestId, String type, UUID gameId, UUID sceneId,
                              UUID tokenId, Double x, Double y, Double rotation) {}
}
