package dev.yggdrasil.backend.infrastructure.persistence;

import dev.yggdrasil.core.profiling.EventRecord;

import java.util.function.Consumer;

/**
 * Cluster replication port for propagating real-time {@link EventRecord} writes across
 * peer Yggdrasil replicas so each node's hot in-memory profiling counters stay synchronized.
 */
public interface EventReplicationBridge {

    void publishEvent(EventRecord event);

    void registerConsumer(Consumer<EventRecord> consumer);

    boolean isActive();

    long publishedCount();

    long receivedCount();
}
