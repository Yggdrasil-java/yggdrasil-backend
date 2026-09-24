package dev.yggdrasil.backend.infrastructure.configuration.properties;

/**
 * Connection settings for SQLite primary database storage under {@code yggdrasil.database.sqlite}.
 */
public record SqliteDatabaseProperties(
    String path,
    int busyTimeoutMillis,
    int maxPoolSize
) {
    public SqliteDatabaseProperties {
        path = (path == null || path.isBlank()) ? "./data/yggdrasil.db" : path;
        busyTimeoutMillis = busyTimeoutMillis <= 0 ? 5000 : busyTimeoutMillis;
        maxPoolSize = maxPoolSize <= 0 ? 4 : maxPoolSize;
    }

    public static SqliteDatabaseProperties defaults() {
        return new SqliteDatabaseProperties("./data/yggdrasil.db", 5000, 4);
    }
}
