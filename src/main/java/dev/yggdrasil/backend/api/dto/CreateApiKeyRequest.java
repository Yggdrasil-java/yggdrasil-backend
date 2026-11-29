package dev.yggdrasil.backend.api.dto;

import java.time.Instant;

/**
 * Payload for generating a new mandator-scoped runtime API key.
 */
public record CreateApiKeyRequest(
    String name,
    Instant expiresAt
) {
}
