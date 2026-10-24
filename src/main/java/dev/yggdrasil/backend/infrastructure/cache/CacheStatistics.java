package dev.yggdrasil.backend.infrastructure.cache;

import dev.yggdrasil.backend.infrastructure.configuration.CacheProvider;

/**
 * Live telemetry snapshot for the active L2 {@link CacheBackend}.
 */
public record CacheStatistics(
    CacheProvider provider,
    long hits,
    long misses,
    long puts,
    long evictions,
    long entryCount,
    double hitRatio
) {

    public static CacheStatistics of(
        CacheProvider provider,
        long hits,
        long misses,
        long puts,
        long evictions,
        long entryCount
    ) {
        long lookups = hits + misses;
        double ratio = lookups == 0 ? 0.0 : (double) hits / lookups;
        return new CacheStatistics(provider, hits, misses, puts, evictions, entryCount, ratio);
    }
}
