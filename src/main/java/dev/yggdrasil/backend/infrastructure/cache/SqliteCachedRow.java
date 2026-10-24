package dev.yggdrasil.backend.infrastructure.cache;

/**
 * Row projection for a cached entry stored in the SQLite L2 cache table.
 */
record SqliteCachedRow(String valueJson, Long expiresAtEpochMs) {

    boolean isExpired(long nowMs) {
        return expiresAtEpochMs != null && expiresAtEpochMs <= nowMs;
    }
}
