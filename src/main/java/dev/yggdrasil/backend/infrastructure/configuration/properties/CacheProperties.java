package dev.yggdrasil.backend.infrastructure.configuration.properties;

/**
 * Cache TTL and provider-specific settings under {@code yggdrasil.cache}.
 */
public record CacheProperties(
    long timeToLiveSeconds,
    SqliteCacheProperties sqlite,
    RedisCacheProperties redis
) {
    public CacheProperties {
        timeToLiveSeconds = timeToLiveSeconds <= 0 ? 3600L : timeToLiveSeconds;
        sqlite = sqlite == null ? SqliteCacheProperties.defaults() : sqlite;
        redis = redis == null ? RedisCacheProperties.defaults() : redis;
    }

    public static CacheProperties defaults() {
        return new CacheProperties(
            3600L,
            SqliteCacheProperties.defaults(),
            RedisCacheProperties.defaults()
        );
    }
}
