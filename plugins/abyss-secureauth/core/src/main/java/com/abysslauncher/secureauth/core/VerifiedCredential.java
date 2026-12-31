package com.abysslauncher.secureauth.core;

/** Immutable verified identity produced by SecureAuthCredentialVerifier or official Mojang auth. */
public record VerifiedCredential(
        String kid,
        String serverId,
        String connectionId,
        String jti,
        String accountId,
        String abyssUsername,
        String mcUsername,
        String mcUuid,
        String sessionId,
        String deviceId,
        AuthSource source,
        long issuedAtMs,
        long expiresAtMs
) {}
