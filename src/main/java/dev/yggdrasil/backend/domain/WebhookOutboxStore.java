package dev.yggdrasil.backend.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface WebhookOutboxStore {

    long enqueue(WebhookOutboxMessage message);

    List<WebhookOutboxMessage> findDuePending(Instant now, int limit);

    List<WebhookOutboxMessage> findRecentByMandator(String mandatorId, int limit);

    Optional<WebhookOutboxMessage> findById(String mandatorId, long messageId);

    void markDelivered(long messageId, int httpStatus, Instant deliveredAt);

    void markRetryScheduled(long messageId, int attemptCount, Instant nextAttemptAt, Integer httpStatus, String error);

    void markDeadLetter(long messageId, int attemptCount, Integer httpStatus, String error);

    boolean requeueForRetry(String mandatorId, long messageId, Instant nextAttemptAt);

    long countByStatus(WebhookDeliveryStatus status);
}
