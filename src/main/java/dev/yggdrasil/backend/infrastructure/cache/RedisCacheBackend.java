package dev.yggdrasil.backend.infrastructure.cache;


import dev.yggdrasil.backend.infrastructure.configuration.CacheProvider;
import dev.yggdrasil.backend.infrastructure.configuration.YggdrasilProperties;
import dev.yggdrasil.backend.infrastructure.configuration.properties.RedisCacheProperties;
import dev.yggdrasil.core.serialization.ModelSerializer;
import io.lettuce.core.KeyScanCursor;
import io.lettuce.core.RedisClient;
import io.lettuce.core.ScanArgs;
import io.lettuce.core.ScanCursor;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;
import io.lettuce.core.pubsub.RedisPubSubAdapter;
import io.lettuce.core.pubsub.StatefulRedisPubSubConnection;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Distributed Redis L2 {@link CacheBackend} backed by Lettuce (activated when
 * {@code yggdrasil.storage.cache=REDIS}).
 * <p>
 * Features:
 * <ul>
 *   <li>Multiplexed, Virtual-Thread-friendly Lettuce connections</li>
 *   <li>Native millisecond TTL ({@code PSETEX}) and non-blocking {@code SCAN} namespace eviction</li>
 *   <li>Real-time Redis Pub/Sub invalidation broadcasting so peer replicas evict stale L1
 *       {@link CompiledRevisionCache} and {@link CachedListProvider} entries immediately</li>
 * </ul>
 */
@Component
@ConditionalOnProperty(prefix = "yggdrasil.storage", name = "cache", havingValue = "REDIS")
public class RedisCacheBackend implements CacheBackend {

    private static final Logger LOGGER = LoggerFactory.getLogger(RedisCacheBackend.class);

    private final String nodeId = UUID.randomUUID().toString();
    private final String keyPrefix;
    private final String invalidationChannel;
    private final ModelSerializer serializer;

    private final RedisClient redisClient;
    private final StatefulRedisConnection<String, String> connection;
    private final StatefulRedisPubSubConnection<String, String> pubSubConnection;
    private final List<Consumer<CacheInvalidationEvent>> listeners = new CopyOnWriteArrayList<>();

    private final AtomicLong hits = new AtomicLong();
    private final AtomicLong misses = new AtomicLong();
    private final AtomicLong puts = new AtomicLong();
    private final AtomicLong evictions = new AtomicLong();

    public RedisCacheBackend(YggdrasilProperties properties, ModelSerializer serializer) {
        RedisCacheProperties redisProps = properties.cache().redis();
        this.keyPrefix = redisProps.keyPrefix();
        this.invalidationChannel = this.keyPrefix + ":invalidations";
        this.serializer = serializer;

        this.redisClient = RedisClient.create(redisProps.uri());
        this.connection = redisClient.connect();
        this.pubSubConnection = redisClient.connectPubSub();

        this.pubSubConnection.addListener(new RedisPubSubAdapter<>() {
            @Override
            public void message(String channel, String message) {
                if (!invalidationChannel.equals(channel)) {
                    return;
                }
                handleIncomingInvalidation(message);
            }
        });
        this.pubSubConnection.sync().subscribe(invalidationChannel);
    }

    @Override
    public CacheProvider provider() {
        return CacheProvider.REDIS;
    }

    @Override
    public Optional<String> get(String namespace, String key) {
        String value = connection.sync().get(redisKey(namespace, key));
        if (value == null) {
            misses.incrementAndGet();
            return Optional.empty();
        }
        hits.incrementAndGet();
        return Optional.of(value);
    }

    @Override
    public void put(String namespace, String key, String value, Duration timeToLive) {
        RedisCommands<String, String> commands = connection.sync();
        String fullKey = redisKey(namespace, key);
        if (timeToLive != null && !timeToLive.isZero() && !timeToLive.isNegative()) {
            commands.psetex(fullKey, timeToLive.toMillis(), value);
        } else {
            commands.set(fullKey, value);
        }
        puts.incrementAndGet();
    }

    @Override
    public void evict(String namespace, String key) {
        Long deleted = connection.sync().del(redisKey(namespace, key));
        if (deleted != null && deleted > 0) {
            evictions.addAndGet(deleted);
        }
    }

    @Override
    public void evictNamespace(String namespace) {
        RedisCommands<String, String> commands = connection.sync();
        String pattern = keyPrefix + ":" + namespace + ":*";
        ScanCursor cursor = ScanCursor.INITIAL;
        ScanArgs scanArgs = ScanArgs.Builder.matches(pattern).limit(200);

        while (!cursor.isFinished()) {
            KeyScanCursor<String> page = commands.scan(cursor, scanArgs);
            List<String> keys = page.getKeys();
            if (!keys.isEmpty()) {
                Long deleted = commands.del(keys.toArray(String[]::new));
                if (deleted != null && deleted > 0) {
                    evictions.addAndGet(deleted);
                }
            }
            cursor = page;
        }
    }

    @Override
    public void subscribeInvalidations(Consumer<CacheInvalidationEvent> listener) {
        listeners.add(listener);
    }

    @Override
    public void publishInvalidation(String namespace, String key) {
        CacheInvalidationEvent event = new CacheInvalidationEvent(nodeId, namespace, key);
        connection.sync().publish(invalidationChannel, serializer.toJson(event));
    }

    @Override
    public CacheStatistics statistics() {
        long estimatedEntries = countNamespacedKeys();
        return CacheStatistics.of(
            CacheProvider.REDIS,
            hits.get(),
            misses.get(),
            puts.get(),
            evictions.get(),
            estimatedEntries
        );
    }

    @PreDestroy
    public void close() {
        try {
            pubSubConnection.close();
        } catch (Exception ignored) {
        }
        try {
            connection.close();
        } catch (Exception ignored) {
        }
        try {
            redisClient.shutdown();
        } catch (Exception ignored) {
        }
    }

    private void handleIncomingInvalidation(String payload) {
        try {
            CacheInvalidationEvent event = serializer.jsonMapper().readValue(payload, CacheInvalidationEvent.class);
            if (event == null || nodeId.equals(event.originNodeId())) {
                return;
            }
            for (Consumer<CacheInvalidationEvent> listener : listeners) {
                listener.accept(event);
            }
        } catch (Exception e) {
            LOGGER.warn("Failed to process Redis cache invalidation payload: {}", payload, e);
        }
    }

    private long countNamespacedKeys() {
        RedisCommands<String, String> commands = connection.sync();
        String pattern = keyPrefix + ":*";
        ScanCursor cursor = ScanCursor.INITIAL;
        ScanArgs scanArgs = ScanArgs.Builder.matches(pattern).limit(500);
        long total = 0L;
        while (!cursor.isFinished()) {
            KeyScanCursor<String> page = commands.scan(cursor, scanArgs);
            total += page.getKeys().size();
            cursor = page;
        }
        return total;
    }

    private String redisKey(String namespace, String key) {
        return keyPrefix + ":" + namespace + ":" + key;
    }
}
