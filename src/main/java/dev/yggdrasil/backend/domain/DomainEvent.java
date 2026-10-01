package dev.yggdrasil.backend.domain;

import java.time.Instant;

/**
 * Marker interface for domain events emitted by bounded contexts.
 */
public interface DomainEvent {

    Instant occurredAt();
}
