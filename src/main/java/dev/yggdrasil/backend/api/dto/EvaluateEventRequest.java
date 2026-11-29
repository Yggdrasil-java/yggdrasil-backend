package dev.yggdrasil.backend.api.dto;

import java.time.Instant;
import java.util.Map;

/**
 * Payload representing a single event to evaluate against a rule model.
 */
public record EvaluateEventRequest(
    String eventId,
    Instant timestamp,
    Map<String, Object> facts,
    String actualLabel
) {
}
