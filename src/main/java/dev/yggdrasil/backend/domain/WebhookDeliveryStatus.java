package dev.yggdrasil.backend.domain;

/**
 * Lifecycle state of an entry in the transactional webhook outbox.
 */
public enum WebhookDeliveryStatus {
    PENDING,
    DELIVERED,
    DEAD_LETTER
}
