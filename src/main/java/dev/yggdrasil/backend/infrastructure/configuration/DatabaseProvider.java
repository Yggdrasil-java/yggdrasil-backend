package dev.yggdrasil.backend.infrastructure.configuration;

/**
 * Primary persistence database engine selected at startup via {@code yggdrasil.storage.database}.
 */
public enum DatabaseProvider {
    SQLITE,
    MONGODB
}
