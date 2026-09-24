package dev.yggdrasil.backend.infrastructure.configuration.properties;

/**
 * Connection settings for SQLite L2 cache storage under {@code yggdrasil.cache.sqlite}.
 */
public record SqliteCacheProperties(
    String path,
    int busyTimeoutMillis
) {
    public SqliteCacheProperties {
        path = (path == null || path.isBlank()) ? "./data/yggdrasil-cache.db" : path;
        busyTimeoutMillis = busyTimeoutMillis <= 0 ? 3000 : busyTimeoutMillis;
    }

    public static SqliteCacheProperties defaults() {
        return new SqliteCacheProperties("./data/yggdrasil-cache.db", 3000);
    }
}
