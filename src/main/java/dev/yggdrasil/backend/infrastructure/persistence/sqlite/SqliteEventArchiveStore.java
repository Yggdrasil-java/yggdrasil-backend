package dev.yggdrasil.backend.infrastructure.persistence.sqlite;

import dev.yggdrasil.backend.domain.EventArchiveStore;
import dev.yggdrasil.core.profiling.EventRecord;
import dev.yggdrasil.core.serialization.ModelSerializer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Repository
@ConditionalOnProperty(prefix = "yggdrasil.storage", name = "database", havingValue = "SQLITE", matchIfMissing = true)
public class SqliteEventArchiveStore implements EventArchiveStore {

    private static final String UPSERT_SQL = """
            INSERT OR REPLACE INTO events (
                event_id, mandator_id, timestamp_epoch_ms, timestamp_iso, actual_label, facts_json
            )
            VALUES (?, ?, ?, ?, ?, ?)
            """;

    private final JdbcClient jdbcClient;
    private final JdbcTemplate jdbcTemplate;
    private final ModelSerializer serializer;

    public SqliteEventArchiveStore(JdbcClient jdbcClient, JdbcTemplate jdbcTemplate, ModelSerializer serializer) {
        this.jdbcClient = jdbcClient;
        this.jdbcTemplate = jdbcTemplate;
        this.serializer = serializer;
    }

    @Override
    public void persist(EventRecord event) {
        String mandatorScope = (event.mandatorId() == null || event.mandatorId().isBlank())
            ? "__DEFAULT__"
            : event.mandatorId();
        jdbcTemplate.update(
            UPSERT_SQL,
            event.eventId(),
            mandatorScope,
            event.timestamp().toEpochMilli(),
            event.timestamp().toString(),
            event.actualLabel(),
            serializer.toJson(event.facts())
        );
    }

    @Override
    @Transactional
    public int persistBatch(List<EventRecord> events) {
        if (events == null || events.isEmpty()) {
            return 0;
        }
        List<EventRecord> validEvents = new ArrayList<>(events.size());
        for (EventRecord event : events) {
            if (event != null) {
                validEvents.add(event);
            }
        }
        if (validEvents.isEmpty()) {
            return 0;
        }
        jdbcTemplate.batchUpdate(UPSERT_SQL, validEvents, 200, (ps, event) -> {
            String mandatorScope = (event.mandatorId() == null || event.mandatorId().isBlank())
                ? "__DEFAULT__"
                : event.mandatorId();
            ps.setString(1, event.eventId());
            ps.setString(2, mandatorScope);
            ps.setLong(3, event.timestamp().toEpochMilli());
            ps.setString(4, event.timestamp().toString());
            ps.setString(5, event.actualLabel());
            ps.setString(6, serializer.toJson(event.facts()));
        });
        return validEvents.size();
    }

    @Override
    public List<EventRecord> findRecentSince(Instant cutoffInclusive) {
        return jdbcClient.sql("""
                SELECT event_id, mandator_id, timestamp_iso, actual_label, facts_json
                FROM events
                WHERE timestamp_epoch_ms >= :cutoffMs
                ORDER BY timestamp_epoch_ms ASC
                """)
            .param("cutoffMs", cutoffInclusive.toEpochMilli())
            .query((rs, rowNum) -> mapRow(
                rs.getString("event_id"),
                rs.getString("mandator_id"),
                rs.getString("timestamp_iso"),
                rs.getString("actual_label"),
                rs.getString("facts_json")
            ))
            .list();
    }

    @Override
    public List<EventRecord> findByTimeRange(String mandatorId, Instant fromInclusive, Instant toInclusive) {
        long fromMs = fromInclusive == null ? Long.MIN_VALUE : fromInclusive.toEpochMilli();
        long toMs = toInclusive == null ? Long.MAX_VALUE : toInclusive.toEpochMilli();

        return jdbcClient.sql("""
                SELECT event_id, mandator_id, timestamp_iso, actual_label, facts_json
                FROM events
                WHERE mandator_id = :mandatorId
                  AND timestamp_epoch_ms >= :fromMs
                  AND timestamp_epoch_ms <= :toMs
                ORDER BY timestamp_epoch_ms ASC
                """)
            .param("mandatorId", mandatorId)
            .param("fromMs", fromMs)
            .param("toMs", toMs)
            .query((rs, rowNum) -> mapRow(
                rs.getString("event_id"),
                rs.getString("mandator_id"),
                rs.getString("timestamp_iso"),
                rs.getString("actual_label"),
                rs.getString("facts_json")
            ))
            .list();
    }

    private EventRecord mapRow(
        String eventId,
        String mandatorId,
        String timestampIso,
        String actualLabel,
        String factsJson
    ) {
        Map<String, Object> facts = serializer.mapFromJson(factsJson);
        return new EventRecord(eventId, mandatorId, Instant.parse(timestampIso), facts, actualLabel);
    }
}
