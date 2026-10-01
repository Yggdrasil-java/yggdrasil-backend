package dev.yggdrasil.backend.domain;

import java.time.Instant;

/**
 * Persisted runtime API key scoped to a single Mandator.
 * Only the SHA-256 hash and non-sensitive prefix are persisted; the raw key is returned once on creation.
 */
public record MandatorApiKey(
    String id,
    String mandatorId,
    String name,
    String keyPrefix,
    String keyHash,
    boolean active,
    String createdBy,
    Instant createdAt,
    Instant expiresAt,
    Instant lastUsedAt
) {
    public boolean isUsableAt(Instant now) {
        if (!active) {
            return false;
        }
        return expiresAt == null || !expiresAt.isBefore(now);
    }
}
