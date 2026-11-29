package dev.yggdrasil.backend.api.dto;

import java.util.Set;

/**
 * Request body to create or update an outbound decision webhook subscription.
 */
public record WebhookSubscriptionRequest(
    String name,
    String targetUrl,
    String signingSecret,
    Set<String> decisions,
    Boolean enabled,
    Integer timeoutMillis,
    Integer maxRetries
) {
}
