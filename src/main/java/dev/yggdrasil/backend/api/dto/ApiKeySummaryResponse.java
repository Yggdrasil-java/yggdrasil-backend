package dev.yggdrasil.backend.api.dto;

import java.time.Instant;

/**
 * Non-sensitive metadata view of a persisted Mandator API key (never exposes hash or raw secret).
 */
public record ApiKeySummaryResponse(
    String id,
    String mandatorId,
    String name,
    String keyPrefix,
    boolean active,
    String createdBy,
    Instant createdAt,
    Instant expiresAt,
    Instant lastUsedAt
) {
}
