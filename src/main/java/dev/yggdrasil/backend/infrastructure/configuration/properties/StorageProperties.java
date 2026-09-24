package dev.yggdrasil.backend.infrastructure.configuration.properties;

import dev.yggdrasil.backend.infrastructure.configuration.CacheProvider;
import dev.yggdrasil.backend.infrastructure.configuration.DatabaseProvider;

/**
 * Selects the active database and cache providers under {@code yggdrasil.storage}.
 */
public record StorageProperties(
    DatabaseProvider database,
    CacheProvider cache
) {
    public StorageProperties {
        database = database == null ? DatabaseProvider.SQLITE : database;
        cache = cache == null ? CacheProvider.SQLITE : cache;
    }

    public static StorageProperties defaults() {
        return new StorageProperties(DatabaseProvider.SQLITE, CacheProvider.SQLITE);
    }
}
