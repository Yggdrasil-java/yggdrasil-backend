package dev.yggdrasil.backend.infrastructure.persistence;

import dev.yggdrasil.backend.infrastructure.configuration.YggdrasilProperties;
import dev.yggdrasil.backend.infrastructure.configuration.properties.ProfilingProperties;
import dev.yggdrasil.core.profiling.EventRecord;
import dev.yggdrasil.core.serialization.ModelSerializer;
import io.lettuce.core.RedisClient;
import io.lettuce.core.StreamMessage;
import io.lettuce.core.XAddArgs;
import io.lettuce.core.XReadArgs;
import io.lettuce.core.api.StatefulRedisConnection;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;

/**
 * Real-time multi-replica event replication over Redis Streams ({@code XADD} / {@code XREAD BLOCK}).
 * <p>
 * Keeps every replica's in-memory {@link dev.yggdrasil.core.profiling.InMemoryEventStore} synchronized
 * in sub-milliseconds without cross-node RPC on the read path. Self-originated messages are filtered
 * out via {@code originNodeId}.
 */
@Component
@ConditionalOnProperty(
    prefix = "yggdrasil.profiling",
    name = "redis-event-replication-enabled",
    havingValue = "true"
)
public class RedisStreamsEventReplicationBridge implements EventReplicationBridge {

    private static final Logger LOGGER = LoggerFactory.getLogger(RedisStreamsEventReplicationBridge.class);

    private final String nodeId = UUID.randomUUID().toString();
    private final String streamKey;
    private final long streamMaxLength;
    private final ModelSerializer serializer;

    private final RedisClient redisClient;
    private final StatefulRedisConnection<String, String> publisherConnection;
    private final StatefulRedisConnection<String, String> consumerConnection;

    private final List<Consumer<EventRecord>> consumers = new CopyOnWriteArrayList<>();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final LongAdder published = new LongAdder();
    private final LongAdder received = new LongAdder();

    private volatile Thread readerThread;

    public RedisStreamsEventReplicationBridge(YggdrasilProperties properties, ModelSerializer serializer) {
        ProfilingProperties profiling = properties.profiling();
        this.streamKey = profiling.redisStreamKey();
        this.streamMaxLength = profiling.redisStreamMaxLength();
        this.serializer = serializer;

        String redisUri = properties.cache().redis().uri();
        this.redisClient = RedisClient.create(redisUri);
        this.publisherConnection = redisClient.connect();
        this.consumerConnection = redisClient.connect();
    }

    @PostConstruct
    public void start() {
        if (running.compareAndSet(false, true)) {
            this.readerThread = Thread.ofVirtual()
                .name("yggdrasil-redis-stream-reader")
                .start(this::consumeLoop);
            LOGGER.info("Redis Streams event replication active on stream '{}' (nodeId={})", streamKey, nodeId);
        }
    }

    @Override
    public void publishEvent(EventRecord event) {
        if (event == null || !running.get()) {
            return;
        }
        try {
            String payloadJson = serializer.toJson(event);
            XAddArgs args = XAddArgs.Builder.maxlen(streamMaxLength).approximateTrimming(true);
            publisherConnection.async().xadd(
                streamKey,
                args,
                Map.of("originNodeId", nodeId, "eventJson", payloadJson)
            );
            published.increment();
        } catch (Exception e) {
            LOGGER.warn("Failed to publish EventRecord {} to Redis Stream '{}'", event.eventId(), streamKey, e);
        }
    }

    @Override
    public void registerConsumer(Consumer<EventRecord> consumer) {
        if (consumer != null) {
            consumers.add(consumer);
        }
    }

    @Override
    public boolean isActive() {
        return running.get();
    }

    @Override
    public long publishedCount() {
        return published.sum();
    }

    @Override
    public long receivedCount() {
        return received.sum();
    }

    @PreDestroy
    public void close() {
        running.set(false);
        Thread thread = this.readerThread;
        if (thread != null) {
            thread.interrupt();
        }
        try {
            consumerConnection.close();
        } catch (Exception ignored) {
        }
        try {
            publisherConnection.close();
        } catch (Exception ignored) {
        }
        try {
            redisClient.shutdown();
        } catch (Exception ignored) {
        }
    }

    private void consumeLoop() {
        String lastOffset = "$";
        while (running.get()) {
            try {
                XReadArgs readArgs = XReadArgs.Builder.block(1_000L).count(200);
                List<StreamMessage<String, String>> messages = consumerConnection.sync()
                    .xread(readArgs, XReadArgs.StreamOffset.from(streamKey, lastOffset));
                if (messages == null || messages.isEmpty()) {
                    continue;
                }
                for (StreamMessage<String, String> message : messages) {
                    lastOffset = message.getId();
                    Map<String, String> body = message.getBody();
                    if (body == null) {
                        continue;
                    }
                    if (nodeId.equals(body.get("originNodeId"))) {
                        continue;
                    }
                    String eventJson = body.get("eventJson");
                    if (eventJson == null || eventJson.isBlank()) {
                        continue;
                    }
                    EventRecord event = serializer.jsonMapper().readValue(eventJson, EventRecord.class);
                    received.increment();
                    for (Consumer<EventRecord> consumer : consumers) {
                        consumer.accept(event);
                    }
                }
            } catch (Exception e) {
                if (!running.get()) {
                    break;
                }
                LOGGER.warn("Redis Streams reader encountered error; retrying in 500ms", e);
                try {
                    Thread.sleep(500L);
                } catch (InterruptedException ie) {
                    if (!running.get()) {
                        break;
                    }
                }
            }
        }
    }
}
