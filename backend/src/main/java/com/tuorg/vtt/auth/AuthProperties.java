package com.tuorg.vtt.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Configuración de autenticación (prefijo {@code vtt.auth}). */
@ConfigurationProperties("vtt.auth")
public record AuthProperties(
        String jwtSecret,
        String registrationMode,
        String registrationInviteCode,
        boolean cookieSecure) {

    public AuthProperties {
        if (jwtSecret == null || jwtSecret.getBytes().length < 32) {
            throw new IllegalStateException("JWT_SECRET debe tener al menos 32 bytes (256 bits)");
        }
        if (registrationMode == null || registrationMode.isBlank()) registrationMode = "open";
    }

    public boolean inviteOnly() {
        return "invite".equalsIgnoreCase(registrationMode);
    }
}
