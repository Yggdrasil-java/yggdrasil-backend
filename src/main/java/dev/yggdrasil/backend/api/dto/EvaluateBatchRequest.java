package dev.yggdrasil.backend.api.dto;

import dev.yggdrasil.core.engine.TraceLevel;

import java.util.List;

/**
 * Payload for evaluating a batch of events sequentially or concurrently via Virtual Threads.
 */
public record EvaluateBatchRequest(
    List<EvaluateEventRequest> events,
    Boolean recordEvent,
    TraceLevel traceLevel,
    boolean concurrent,
    int maxConcurrency
) {
}
