package dev.yggdrasil.backend.infrastructure.configuration;

/**
 * L2 cache provider selected at startup via {@code yggdrasil.storage.cache}.
 */
public enum CacheProvider {
    /** Embedded persistent SQLite cache (survives restarts with zero external infrastructure). */
    SQLITE,
    /** Distributed Redis cache via Lettuce with Pub/Sub L1 invalidation across replicas. */
    REDIS,
    /** Pure in-process JVM memory cache (lowest overhead, ephemeral across restarts). */
    MEMORY
}
