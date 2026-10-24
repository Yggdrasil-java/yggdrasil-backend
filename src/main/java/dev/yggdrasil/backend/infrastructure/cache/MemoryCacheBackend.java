package dev.yggdrasil.backend.infrastructure.cache;

import dev.yggdrasil.backend.infrastructure.configuration.CacheProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Pure in-process JVM {@link CacheBackend} activated when {@code yggdrasil.storage.cache=MEMORY}.
 */
@Component
@ConditionalOnProperty(prefix = "yggdrasil.storage", name = "cache", havingValue = "MEMORY")
public class MemoryCacheBackend implements CacheBackend {

    private final String nodeId = UUID.randomUUID().toString();
    private final ConcurrentHashMap<String, MemoryCacheEntry> entries = new ConcurrentHashMap<>();
    private final List<Consumer<CacheInvalidationEvent>> listeners = new CopyOnWriteArrayList<>();

    private final AtomicLong hits = new AtomicLong();
    private final AtomicLong misses = new AtomicLong();
    private final AtomicLong puts = new AtomicLong();
    private final AtomicLong evictions = new AtomicLong();

    @Override
    public CacheProvider provider() {
        return CacheProvider.MEMORY;
    }

    @Override
    public Optional<String> get(String namespace, String key) {
        String fullKey = compositeKey(namespace, key);
        MemoryCacheEntry entry = entries.get(fullKey);
        if (entry == null) {
            misses.incrementAndGet();
            return Optional.empty();
        }
        if (entry.isExpired(System.currentTimeMillis())) {
            if (entries.remove(fullKey, entry)) {
                evictions.incrementAndGet();
            }
            misses.incrementAndGet();
            return Optional.empty();
        }
        hits.incrementAndGet();
        return Optional.ofNullable(entry.value());
    }

    @Override
    public void put(String namespace, String key, String value, Duration timeToLive) {
        Long expiresAt = (timeToLive != null && !timeToLive.isZero() && !timeToLive.isNegative())
            ? System.currentTimeMillis() + timeToLive.toMillis()
            : null;
        entries.put(compositeKey(namespace, key), new MemoryCacheEntry(namespace, value, expiresAt));
        puts.incrementAndGet();
    }

    @Override
    public void evict(String namespace, String key) {
        if (entries.remove(compositeKey(namespace, key)) != null) {
            evictions.incrementAndGet();
        }
    }

    @Override
    public void evictNamespace(String namespace) {
        entries.entrySet().removeIf(e -> {
            if (namespace.equals(e.getValue().namespace())) {
                evictions.incrementAndGet();
                return true;
            }
            return false;
        });
    }

    @Override
    public int purgeExpired() {
        long nowMs = System.currentTimeMillis();
        int[] removed = new int[]{0};
        entries.entrySet().removeIf(e -> {
            if (e.getValue().isExpired(nowMs)) {
                evictions.incrementAndGet();
                removed[0]++;
                return true;
            }
            return false;
        });
        return removed[0];
    }

    @Override
    public void subscribeInvalidations(Consumer<CacheInvalidationEvent> listener) {
        listeners.add(listener);
    }

    @Override
    public void publishInvalidation(String namespace, String key) {
        CacheInvalidationEvent event = new CacheInvalidationEvent(nodeId, namespace, key);
        for (Consumer<CacheInvalidationEvent> listener : listeners) {
            listener.accept(event);
        }
    }

    @Override
    public CacheStatistics statistics() {
        return CacheStatistics.of(
            CacheProvider.MEMORY,
            hits.get(),
            misses.get(),
            puts.get(),
            evictions.get(),
            entries.size()
        );
    }

    private String compositeKey(String namespace, String key) {
        return namespace + "::" + key;
    }
}
