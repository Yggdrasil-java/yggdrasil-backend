package dev.yggdrasil.backend.infrastructure.configuration.properties;

/**
 * Groups provider-specific primary database settings under {@code yggdrasil.database}.
 */
public record DatabaseProperties(
    SqliteDatabaseProperties sqlite,
    MongoDatabaseProperties mongodb
) {
    public DatabaseProperties {
        sqlite = sqlite == null ? SqliteDatabaseProperties.defaults() : sqlite;
        mongodb = mongodb == null ? MongoDatabaseProperties.defaults() : mongodb;
    }

    public static DatabaseProperties defaults() {
        return new DatabaseProperties(
            SqliteDatabaseProperties.defaults(),
            MongoDatabaseProperties.defaults()
        );
    }
}
