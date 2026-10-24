package dev.yggdrasil.backend.infrastructure.cache;

/**
 * In-memory cache entry with optional expiration timestamp in epoch milliseconds.
 */
record MemoryCacheEntry(String namespace, String value, Long expiresAtEpochMs) {

    boolean isExpired(long nowMs) {
        return expiresAtEpochMs != null && expiresAtEpochMs <= nowMs;
    }
}
