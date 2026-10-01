package dev.yggdrasil.backend.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.Set;

/**
 * Outbound webhook endpoint configured per Mandator to receive asynchronous decision notifications.
 */
public record WebhookSubscription(
    String id,
    String mandatorId,
    String name,
    String targetUrl,
    String signingSecret,
    Set<String> decisions,
    boolean enabled,
    int timeoutMillis,
    int maxRetries,
    Instant createdAt,
    Instant updatedAt
) {
    public WebhookSubscription {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(mandatorId, "mandatorId must not be null");
        Objects.requireNonNull(name, "name must not be null");
        Objects.requireNonNull(targetUrl, "targetUrl must not be null");
        decisions = decisions == null ? Set.of() : Set.copyOf(decisions);
        timeoutMillis = timeoutMillis <= 0 ? 3_000 : Math.min(timeoutMillis, 30_000);
        maxRetries = maxRetries <= 0 ? 5 : Math.min(maxRetries, 20);
        createdAt = createdAt == null ? Instant.now() : createdAt;
        updatedAt = updatedAt == null ? createdAt : updatedAt;
    }

    public boolean matchesDecision(String decision) {
        if (!enabled) {
            return false;
        }
        if (decisions.isEmpty()) {
            return true;
        }
        return decision != null && decisions.contains(decision);
    }
}
