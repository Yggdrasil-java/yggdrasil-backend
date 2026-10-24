package dev.yggdrasil.backend.infrastructure.cache;

/**
 * Broadcast event notifying peer replicas to evict or refresh their local L1 cache
 * after a Champion promotion or ReferenceList mutation.
 */
public record CacheInvalidationEvent(
    String originNodeId,
    String namespace,
    String key
) {
}
