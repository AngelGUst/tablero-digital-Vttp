package com.tuorg.vtt.auth;

import java.util.UUID;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class AuthDtos {
    private AuthDtos() {}

    public record RegisterRequest(
            @NotBlank @Size(min = 3, max = 30) @Pattern(regexp = "[A-Za-z0-9_.-]+", message = "solo letras, números, _ . -") String username,
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 10, max = 128) String password,
            @Size(max = 100) String displayName,
            @Size(max = 100) String inviteCode) {}

    public record LoginRequest(
            @NotBlank @Size(max = 254) String identifier,
            @NotBlank @Size(max = 128) String password) {}

    public record UserDto(UUID id, String username, String email, String displayName) {}

    public record TokenResponse(String accessToken, long expiresIn, UserDto user) {}
}
