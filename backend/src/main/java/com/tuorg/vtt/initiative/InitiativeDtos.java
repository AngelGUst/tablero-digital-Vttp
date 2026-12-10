package com.tuorg.vtt.initiative;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class InitiativeDtos {
    private InitiativeDtos() {}

    /** {@code value} es null mientras falta la tirada; {@code rollerId}, el jugador que debe tirarla (null: el máster). */
    public record EntryDto(UUID id, UUID actorId, UUID tokenId, String name, Integer value, int orderIndex, UUID rollerId) {}

    /**
     * Estado de la iniciativa tal y como lo ve un rol (contracts.md §7.9). {@code phase}: null sin combate,
     * {@code rolling} esperando tiradas, {@code active} con turnos.
     */
    public record InitiativeView(Integer round, UUID turnId, boolean turnHidden, List<EntryDto> entries, String phase) {}

    /** Sin {@code tokenIds}, entran todos los tokens de la escena activa. */
    public record StartCombatRequest(@Size(max = 200) List<UUID> tokenIds) {}

    /** Ventaja o desventaja en la tirada de iniciativa (opcional). */
    public record RollEntryRequest(String mode) {}

    /**
     * {@code name} es opcional si se indica un token (se toma el del token). Sin {@code value}, el servidor tira
     * 1d20 + modificador de Destreza + bono de iniciativa de la ficha (la del token o {@code actorId}).
     */
    public record AddEntryRequest(
            @Size(min = 1, max = 200) String name,
            @Min(-100) @Max(1000) Integer value,
            UUID tokenId,
            UUID actorId) {}

    public record UpdateEntryRequest(@Size(min = 1, max = 200) String name, @Min(-100) @Max(1000) Integer value) {}

    public record OrderRequest(@NotEmpty List<UUID> ids) {}
}
