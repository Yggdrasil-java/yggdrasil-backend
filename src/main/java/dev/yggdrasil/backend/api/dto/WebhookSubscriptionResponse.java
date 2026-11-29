package dev.yggdrasil.backend.api.dto;

import java.time.Instant;
import java.util.Set;

/**
 * Public view of a webhook subscription (never exposes the raw HMAC signing secret).
 */
public record WebhookSubscriptionResponse(
    String id,
    String mandatorId,
    String name,
    String targetUrl,
    boolean hasSigningSecret,
    Set<String> decisions,
    boolean enabled,
    int timeoutMillis,
    int maxRetries,
    Instant createdAt,
    Instant updatedAt
) {
}
