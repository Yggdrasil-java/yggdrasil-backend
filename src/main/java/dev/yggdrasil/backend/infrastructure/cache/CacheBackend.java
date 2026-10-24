package dev.yggdrasil.backend.infrastructure.cache;

import dev.yggdrasil.backend.infrastructure.configuration.CacheProvider;

import java.time.Duration;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Pluggable L2 cache contract supporting embedded SQLite, distributed Redis (with Pub/Sub),
 * and pure in-process JVM memory.
 */
public interface CacheBackend {

    CacheProvider provider();

    Optional<String> get(String namespace, String key);

    void put(String namespace, String key, String value, Duration timeToLive);

    void evict(String namespace, String key);

    void evictNamespace(String namespace);

    default int purgeExpired() {
        return 0;
    }

    default void subscribeInvalidations(Consumer<CacheInvalidationEvent> listener) {
        // Optional cross-node invalidation hook
    }

    default void publishInvalidation(String namespace, String key) {
        // Optional cross-node invalidation broadcast
    }

    CacheStatistics statistics();
}
