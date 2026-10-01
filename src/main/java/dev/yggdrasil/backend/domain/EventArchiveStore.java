package dev.yggdrasil.backend.domain;

import dev.yggdrasil.core.profiling.EventRecord;

import java.time.Instant;
import java.util.List;

/**
 * Primary database persistence port for events (implemented by SQLite and MongoDB adapters).
 */
public interface EventArchiveStore {

    void persist(EventRecord event);

    int persistBatch(List<EventRecord> events);

    List<EventRecord> findRecentSince(Instant cutoffInclusive);

    List<EventRecord> findByTimeRange(String mandatorId, Instant fromInclusive, Instant toInclusive);
}
