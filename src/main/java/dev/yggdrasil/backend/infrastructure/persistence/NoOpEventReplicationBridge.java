package dev.yggdrasil.backend.infrastructure.persistence;

import dev.yggdrasil.core.profiling.EventRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.function.Consumer;

/**
 * Default single-node / sidecar no-op implementation when cluster Redis Streams replication
 * ({@code yggdrasil.profiling.redis-event-replication-enabled}) is disabled.
 */
@Component
@ConditionalOnProperty(
    prefix = "yggdrasil.profiling",
    name = "redis-event-replication-enabled",
    havingValue = "false",
    matchIfMissing = true
)
public class NoOpEventReplicationBridge implements EventReplicationBridge {

    @Override
    public void publishEvent(EventRecord event) {
        // Single-node mode: no peer replicas to notify
    }

    @Override
    public void registerConsumer(Consumer<EventRecord> consumer) {
        // No-op
    }

    @Override
    public boolean isActive() {
        return false;
    }

    @Override
    public long publishedCount() {
        return 0L;
    }

    @Override
    public long receivedCount() {
        return 0L;
    }
}
