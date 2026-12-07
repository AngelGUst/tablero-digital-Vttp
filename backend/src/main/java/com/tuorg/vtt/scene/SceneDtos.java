package com.tuorg.vtt.scene;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class SceneDtos {
    private SceneDtos() {}

    public record SceneDto(UUID id, String name, String mapKey, int width, int height, int gridSize, String gridType,
                           int sortOrder) {}

    public record CreateSceneRequest(
            @NotBlank @Size(max = 200) String name,
            @Size(max = 500) String mapKey,
            @Min(10) @Max(500) Integer gridSize,
            @Pattern(regexp = "square|hex|none") String gridType) {}

    /** Campos opcionales: solo cambia lo que venga informado. */
    public record UpdateSceneRequest(
            @Size(min = 1, max = 200) String name,
            @Size(max = 500) String mapKey,
            @Min(10) @Max(500) Integer gridSize,
            @Pattern(regexp = "square|hex|none") String gridType) {}

    public record ReorderRequest(@NotEmpty List<UUID> ids) {}
}
