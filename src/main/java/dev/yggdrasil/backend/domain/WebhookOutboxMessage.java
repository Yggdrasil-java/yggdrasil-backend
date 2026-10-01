package dev.yggdrasil.backend.domain;

import java.time.Instant;
import java.util.Objects;

/**
 * Durable outbox record representing a pending, delivered, or dead-lettered webhook dispatch.
 */
public record WebhookOutboxMessage(
    long id,
    String subscriptionId,
    String mandatorId,
    String eventId,
    String decision,
    String payloadJson,
    WebhookDeliveryStatus status,
    int attemptCount,
    int maxRetries,
    Instant nextAttemptAt,
    Integer lastHttpStatus,
    String lastError,
    Instant createdAt,
    Instant deliveredAt
) {
    public WebhookOutboxMessage {
        Objects.requireNonNull(subscriptionId, "subscriptionId must not be null");
        Objects.requireNonNull(mandatorId, "mandatorId must not be null");
        Objects.requireNonNull(eventId, "eventId must not be null");
        Objects.requireNonNull(payloadJson, "payloadJson must not be null");
        status = status == null ? WebhookDeliveryStatus.PENDING : status;
        maxRetries = maxRetries <= 0 ? 5 : maxRetries;
        createdAt = createdAt == null ? Instant.now() : createdAt;
        nextAttemptAt = nextAttemptAt == null ? createdAt : nextAttemptAt;
    }
}
