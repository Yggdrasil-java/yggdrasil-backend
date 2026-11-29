package dev.yggdrasil.backend.api.dto;

import dev.yggdrasil.backend.infrastructure.cache.CacheStatistics;
import dev.yggdrasil.backend.infrastructure.configuration.CacheProvider;
import dev.yggdrasil.backend.infrastructure.configuration.DatabaseProvider;

/**
 * Active storage and cache telemetry returned by {@code GET /api/v1/system/storage}.
 */
public record StorageStatusResponse(
    DatabaseProvider databaseProvider,
    CacheProvider cacheProvider,
    CacheStatistics cacheStatistics
) {
}
