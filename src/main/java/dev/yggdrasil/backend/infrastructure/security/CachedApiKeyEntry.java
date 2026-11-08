package dev.yggdrasil.backend.infrastructure.security;

import dev.yggdrasil.backend.domain.MandatorApiKey;

import java.time.Instant;

/**
 * Cached L1 entry for an authenticated mandator API key to eliminate database roundtrips
 * on the hot {@code /evaluate} critical path.
 */
public record CachedApiKeyEntry(
    MandatorApiKey apiKey,
    Instant expiresAtInCache,
    Instant lastTouchedAt
) {
    public boolean isValidAt(Instant now) {
        return apiKey != null && now.isBefore(expiresAtInCache) && apiKey.isUsableAt(now);
    }
}
