package dev.yggdrasil.backend.api.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Structured JSON envelope delivered asynchronously to outbound decision webhook subscribers.
 */
public record WebhookPayload(
    String eventId,
    String mandatorId,
    String modelKey,
    String revisionId,
    int revisionVersion,
    String decision,
    double score,
    List<String> reasonCodes,
    List<String> matchedRuleIds,
    Map<String, Object> output,
    long durationMicros,
    Instant evaluatedAt
) {
}
