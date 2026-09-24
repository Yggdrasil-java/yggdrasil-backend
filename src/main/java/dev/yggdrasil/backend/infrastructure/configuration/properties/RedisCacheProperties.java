package dev.yggdrasil.backend.infrastructure.configuration.properties;

/**
 * Connection settings for Redis L2 cache and Pub/Sub invalidation under {@code yggdrasil.cache.redis}.
 */
public record RedisCacheProperties(
    String uri,
    String keyPrefix
) {
    public RedisCacheProperties {
        uri = (uri == null || uri.isBlank()) ? "redis://localhost:6379" : uri;
        keyPrefix = (keyPrefix == null || keyPrefix.isBlank()) ? "yggdrasil" : keyPrefix;
    }

    public static RedisCacheProperties defaults() {
        return new RedisCacheProperties("redis://localhost:6379", "yggdrasil");
    }
}
