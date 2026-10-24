package dev.yggdrasil.backend.infrastructure.persistence;

import dev.yggdrasil.backend.domain.EventArchiveStore;
import dev.yggdrasil.backend.infrastructure.configuration.YggdrasilProperties;
import dev.yggdrasil.core.profiling.EventRecord;
import dev.yggdrasil.core.profiling.EventStore;
import dev.yggdrasil.core.profiling.InMemoryEventStore;
import dev.yggdrasil.core.profiling.IndexLookup;
import dev.yggdrasil.core.profiling.RetentionPolicy;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Database-agnostic hybrid {@link EventStore} combining:
 * <ul>
 *   <li>A warm in-memory {@link InMemoryEventStore} for sub-millisecond real-time Counter/Precedent reads</li>
 *   <li>An {@link AsyncWriteBehindPersistencePipeline} keeping disk I/O off the critical evaluation path</li>
 *   <li>An optional {@link EventReplicationBridge} (Redis Streams) keeping peer replicas synchronized in real time</li>
 * </ul>
 */
@Component
public class HybridEventStore implements EventStore {

    private final EventArchiveStore archiveStore;
    private final AsyncWriteBehindPersistencePipeline writeBehindPipeline;
    private final EventReplicationBridge replicationBridge;
    private final YggdrasilProperties properties;
    private final InMemoryEventStore hotMemoryStore;

    public HybridEventStore(
        EventArchiveStore archiveStore,
        AsyncWriteBehindPersistencePipeline writeBehindPipeline,
        EventReplicationBridge replicationBridge,
        YggdrasilProperties properties
    ) {
        this.archiveStore = archiveStore;
        this.writeBehindPipeline = writeBehindPipeline;
        this.replicationBridge = replicationBridge;
        this.properties = properties;
        this.hotMemoryStore = InMemoryEventStore.withRetention(RetentionPolicy.of(
            Duration.ofDays(properties.profiling().hotWindowDays()),
            properties.profiling().maxEventsInMemoryPerMandator()
        ));
    }

    @PostConstruct
    public void hydrateHotWindow() {
        Instant cutoff = Instant.now().minus(Duration.ofDays(properties.profiling().hotWindowDays()));
        List<EventRecord> recent = archiveStore.findRecentSince(cutoff);
        for (EventRecord event : recent) {
            hotMemoryStore.record(event);
        }
        replicationBridge.registerConsumer(this::ingestReplicatedEvent);
    }

    @Override
    public void record(EventRecord event) {
        Objects.requireNonNull(event, "event must not be null");
        // Update hot RAM first so subsequent concurrent evaluations immediately see updated counters
        hotMemoryStore.record(event);
        writeBehindPipeline.submitEvent(event);
        replicationBridge.publishEvent(event);
    }

    /**
     * Ingests an event replicated from a peer cluster node directly into hot memory
     * without re-persisting to the shared database or re-broadcasting.
     */
    public void ingestReplicatedEvent(EventRecord event) {
        if (event != null) {
            hotMemoryStore.record(event);
        }
    }

    public int recordBatch(List<EventRecord> events) {
        if (events == null || events.isEmpty()) {
            return 0;
        }
        int persisted = archiveStore.persistBatch(events);
        for (EventRecord event : events) {
            if (event != null) {
                hotMemoryStore.record(event);
                replicationBridge.publishEvent(event);
            }
        }
        return persisted;
    }

    public void flushPendingWrites() {
        writeBehindPipeline.flushNow();
    }

    @Override
    public void registerIndex(String mandatorId, List<String> indexFields) {
        hotMemoryStore.registerIndex(mandatorId, indexFields);
    }

    @Override
    public boolean hasIndex(String mandatorId, List<String> indexFields) {
        return hotMemoryStore.hasIndex(mandatorId, indexFields);
    }

    @Override
    public List<List<EventRecord>> findBatch(String mandatorId, List<IndexLookup> lookups) {
        return hotMemoryStore.findBatch(mandatorId, lookups);
    }

    @Override
    public List<EventRecord> findWindow(
        String mandatorId,
        List<String> indexFields,
        List<Object> indexValues,
        Instant fromInclusive,
        Instant toInclusive,
        String excludeEventId
    ) {
        return hotMemoryStore.findWindow(mandatorId, indexFields, indexValues, fromInclusive, toInclusive, excludeEventId);
    }

    @Override
    public Optional<EventRecord> findLatest(
        String mandatorId,
        List<String> indexFields,
        List<Object> indexValues,
        Instant earliestInclusive,
        Instant beforeOrAt,
        String excludeEventId
    ) {
        return hotMemoryStore.findLatest(mandatorId, indexFields, indexValues, earliestInclusive, beforeOrAt, excludeEventId);
    }

    @Override
    public List<EventRecord> findByTimeRange(String mandatorId, Instant fromInclusive, Instant toInclusive) {
        writeBehindPipeline.flushNow();
        return archiveStore.findByTimeRange(mandatorId, fromInclusive, toInclusive);
    }
}
