package dev.yggdrasil.backend.api.dto;

import dev.yggdrasil.backend.infrastructure.configuration.CacheProvider;

/**
 * Result of purging expired cache entries via {@code POST /api/v1/system/cache/purge-expired}.
 */
public record PurgeExpiredResponse(
    CacheProvider cacheProvider,
    int purgedEntries
) {
}
