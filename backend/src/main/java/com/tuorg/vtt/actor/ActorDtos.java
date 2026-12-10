package com.tuorg.vtt.actor;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;


import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

public final class ActorDtos {
    private ActorDtos() {}

    public record Hp(int current, int max, int temp) {}

    /** Lo que ve cualquier miembro (canal público). {@code hp} y {@code ac} pueden ser null según tipo y ajustes. */
    public record ActorSummary(UUID id, String type, String name, String imageKey, Hp hp, Integer ac, long version, Instant updatedAt) {}

    /** Ficha completa: solo máster y, en un PC, su dueño. */
    public record ActorFull(UUID id, String type, String name, String imageKey, Hp hp, Integer ac, long version, Instant updatedAt,
                            UUID ownerId, int dataSchemaVersion, JsonNode data, Instant createdAt) {}

    /** Resultado de listar según el rol: todos los resúmenes y las fichas completas que el usuario puede ver. */
    public record ActorList(List<ActorSummary> actors, List<ActorFull> actorsFull) {}

    public record CreateActorRequest(
            @NotNull @Pattern(regexp = "pc|npc|monster") String type,
            @NotBlank @Size(max = 200) String name,
            @Size(max = 500) String imageKey,
            UUID ownerId,
            JsonNode data) {}

    /** JSON Merge Patch sobre {@code data} (RFC 7386) con control optimista por {@code version}. */
    public record UpdateActorRequest(
            @NotNull Long version,
            @Size(min = 1, max = 200) String name,
            @Size(max = 500) String imageKey,
            UUID ownerId,
            JsonNode data) {}

    /** Combate ágil: {@code damage}, {@code heal} o {@code temp} (fija los PG temporales). */
    public record HpRequest(
            @jakarta.validation.constraints.NotNull @jakarta.validation.constraints.Pattern(regexp = "damage|heal|temp") String kind,
            @jakarta.validation.constraints.NotNull @jakarta.validation.constraints.Min(0) @jakarta.validation.constraints.Max(9999) Integer amount,
            Boolean critical) {}

    public record DeathSaveRequest(String mode) {}

    /** Para el cuerpo de un 409: la ficha actual tal y como la ve quien la pidió. */
    public static Map<String, Object> conflict(Object current) { return Map.of("current", current); }
}
