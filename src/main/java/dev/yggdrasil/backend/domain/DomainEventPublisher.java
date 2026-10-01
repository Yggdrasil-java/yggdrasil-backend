package dev.yggdrasil.backend.domain;

/**
 * Domain port for publishing {@link DomainEvent}s without coupling application services
 * to Spring's event infrastructure.
 */
public interface DomainEventPublisher {

    void publish(DomainEvent event);
}
