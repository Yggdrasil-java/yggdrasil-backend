package dev.yggdrasil.backend.infrastructure.persistence.sqlite;

import dev.yggdrasil.backend.domain.WebhookDeliveryStatus;
import dev.yggdrasil.backend.domain.WebhookOutboxMessage;
import dev.yggdrasil.backend.domain.WebhookOutboxStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
@ConditionalOnProperty(prefix = "yggdrasil.storage", name = "database", havingValue = "SQLITE", matchIfMissing = true)
public class SqliteWebhookOutboxStore implements WebhookOutboxStore {

    private final JdbcClient jdbcClient;

    public SqliteWebhookOutboxStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public long enqueue(WebhookOutboxMessage message) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcClient.sql("""
                INSERT INTO webhook_outbox (
                    subscription_id, mandator_id, event_id, decision, payload_json,
                    status, attempt_count, max_retries, next_attempt_epoch_ms, next_attempt_iso,
                    last_http_status, last_error, created_at_iso, delivered_at_iso
                )
                VALUES (
                    :subscriptionId, :mandatorId, :eventId, :decision, :payloadJson,
                    :status, :attemptCount, :maxRetries, :nextAttemptEpochMs, :nextAttemptIso,
                    :lastHttpStatus, :lastError, :createdAtIso, :deliveredAtIso
                )
                """)
            .param("subscriptionId", message.subscriptionId())
            .param("mandatorId", message.mandatorId())
            .param("eventId", message.eventId())
            .param("decision", message.decision())
            .param("payloadJson", message.payloadJson())
            .param("status", message.status().name())
            .param("attemptCount", message.attemptCount())
            .param("maxRetries", message.maxRetries())
            .param("nextAttemptEpochMs", message.nextAttemptAt().toEpochMilli())
            .param("nextAttemptIso", message.nextAttemptAt().toString())
            .param("lastHttpStatus", message.lastHttpStatus())
            .param("lastError", message.lastError())
            .param("createdAtIso", message.createdAt().toString())
            .param("deliveredAtIso", message.deliveredAt() == null ? null : message.deliveredAt().toString())
            .update(keyHolder);

        Number generated = keyHolder.getKey();
        return generated == null ? 0L : generated.longValue();
    }

    @Override
    public List<WebhookOutboxMessage> findDuePending(Instant now, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 500));
        return jdbcClient.sql("""
                SELECT id, subscription_id, mandator_id, event_id, decision, payload_json,
                       status, attempt_count, max_retries, next_attempt_iso,
                       last_http_status, last_error, created_at_iso, delivered_at_iso
                FROM webhook_outbox
                WHERE status = 'PENDING'
                  AND next_attempt_epoch_ms <= :nowMs
                ORDER BY next_attempt_epoch_ms ASC, id ASC
                LIMIT :limit
                """)
            .param("nowMs", now.toEpochMilli())
            .param("limit", safeLimit)
            .query((rs, rowNum) -> mapRow(rs))
            .list();
    }

    @Override
    public List<WebhookOutboxMessage> findRecentByMandator(String mandatorId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 500));
        return jdbcClient.sql("""
                SELECT id, subscription_id, mandator_id, event_id, decision, payload_json,
                       status, attempt_count, max_retries, next_attempt_iso,
                       last_http_status, last_error, created_at_iso, delivered_at_iso
                FROM webhook_outbox
                WHERE mandator_id = :mandatorId
                ORDER BY id DESC
                LIMIT :limit
                """)
            .param("mandatorId", mandatorId)
            .param("limit", safeLimit)
            .query((rs, rowNum) -> mapRow(rs))
            .list();
    }

    @Override
    public Optional<WebhookOutboxMessage> findById(String mandatorId, long messageId) {
        return jdbcClient.sql("""
                SELECT id, subscription_id, mandator_id, event_id, decision, payload_json,
                       status, attempt_count, max_retries, next_attempt_iso,
                       last_http_status, last_error, created_at_iso, delivered_at_iso
                FROM webhook_outbox
                WHERE mandator_id = :mandatorId AND id = :id
                """)
            .param("mandatorId", mandatorId)
            .param("id", messageId)
            .query((rs, rowNum) -> mapRow(rs))
            .optional();
    }

    @Override
    public void markDelivered(long messageId, int httpStatus, Instant deliveredAt) {
        jdbcClient.sql("""
                UPDATE webhook_outbox
                SET status = 'DELIVERED',
                    attempt_count = attempt_count + 1,
                    last_http_status = :httpStatus,
                    last_error = NULL,
                    delivered_at_iso = :deliveredAtIso
                WHERE id = :id
                """)
            .param("id", messageId)
            .param("httpStatus", httpStatus)
            .param("deliveredAtIso", deliveredAt.toString())
            .update();
    }

    @Override
    public void markRetryScheduled(
        long messageId,
        int attemptCount,
        Instant nextAttemptAt,
        Integer httpStatus,
        String error
    ) {
        jdbcClient.sql("""
                UPDATE webhook_outbox
                SET status = 'PENDING',
                    attempt_count = :attemptCount,
                    next_attempt_epoch_ms = :nextAttemptEpochMs,
                    next_attempt_iso = :nextAttemptIso,
                    last_http_status = :httpStatus,
                    last_error = :error
                WHERE id = :id
                """)
            .param("id", messageId)
            .param("attemptCount", attemptCount)
            .param("nextAttemptEpochMs", nextAttemptAt.toEpochMilli())
            .param("nextAttemptIso", nextAttemptAt.toString())
            .param("httpStatus", httpStatus)
            .param("error", truncateError(error))
            .update();
    }

    @Override
    public void markDeadLetter(long messageId, int attemptCount, Integer httpStatus, String error) {
        jdbcClient.sql("""
                UPDATE webhook_outbox
                SET status = 'DEAD_LETTER',
                    attempt_count = :attemptCount,
                    last_http_status = :httpStatus,
                    last_error = :error
                WHERE id = :id
                """)
            .param("id", messageId)
            .param("attemptCount", attemptCount)
            .param("httpStatus", httpStatus)
            .param("error", truncateError(error))
            .update();
    }

    @Override
    public boolean requeueForRetry(String mandatorId, long messageId, Instant nextAttemptAt) {
        int updated = jdbcClient.sql("""
                UPDATE webhook_outbox
                SET status = 'PENDING',
                    attempt_count = 0,
                    next_attempt_epoch_ms = :nextAttemptEpochMs,
                    next_attempt_iso = :nextAttemptIso,
                    last_error = NULL
                WHERE mandator_id = :mandatorId AND id = :id
                """)
            .param("mandatorId", mandatorId)
            .param("id", messageId)
            .param("nextAttemptEpochMs", nextAttemptAt.toEpochMilli())
            .param("nextAttemptIso", nextAttemptAt.toString())
            .update();
        return updated > 0;
    }

    @Override
    public long countByStatus(WebhookDeliveryStatus status) {
        Long count = jdbcClient.sql("SELECT COUNT(*) FROM webhook_outbox WHERE status = :status")
            .param("status", status.name())
            .query(Long.class)
            .single();
        return count == null ? 0L : count;
    }

    private WebhookOutboxMessage mapRow(ResultSet rs) throws SQLException {
        int statusCode = rs.getInt("last_http_status");
        Integer lastHttpStatus = rs.wasNull() ? null : statusCode;
        String deliveredAtIso = rs.getString("delivered_at_iso");
        return new WebhookOutboxMessage(
            rs.getLong("id"),
            rs.getString("subscription_id"),
            rs.getString("mandator_id"),
            rs.getString("event_id"),
            rs.getString("decision"),
            rs.getString("payload_json"),
            WebhookDeliveryStatus.valueOf(rs.getString("status")),
            rs.getInt("attempt_count"),
            rs.getInt("max_retries"),
            Instant.parse(rs.getString("next_attempt_iso")),
            lastHttpStatus,
            rs.getString("last_error"),
            Instant.parse(rs.getString("created_at_iso")),
            deliveredAtIso == null ? null : Instant.parse(deliveredAtIso)
        );
    }

    private String truncateError(String error) {
        if (error == null) {
            return null;
        }
        return error.length() > 512 ? error.substring(0, 512) : error;
    }
}
