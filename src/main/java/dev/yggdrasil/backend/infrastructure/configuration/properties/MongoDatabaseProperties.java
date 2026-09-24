package dev.yggdrasil.backend.infrastructure.configuration.properties;

/**
 * Connection settings for MongoDB primary database storage under {@code yggdrasil.database.mongodb}.
 */
public record MongoDatabaseProperties(
    String uri,
    String database
) {
    public MongoDatabaseProperties {
        uri = (uri == null || uri.isBlank()) ? "mongodb://localhost:27017" : uri;
        database = (database == null || database.isBlank()) ? "yggdrasil" : database;
    }

    public static MongoDatabaseProperties defaults() {
        return new MongoDatabaseProperties("mongodb://localhost:27017", "yggdrasil");
    }
}
