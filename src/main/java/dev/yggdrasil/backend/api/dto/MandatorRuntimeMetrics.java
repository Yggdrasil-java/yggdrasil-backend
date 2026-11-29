package dev.yggdrasil.backend.api.dto;

import java.time.Instant;
import java.util.Map;

/**
 * Real-time runtime health and evaluation metrics broken down per mandator.
 */
public record MandatorRuntimeMetrics(
    String mandatorId,
    long totalEvaluations,
    long alertCount,
    long errorCount,
    Map<String, Long> decisionCounts,
    LatencyPercentiles latency,
    Instant lastEvaluatedAt
) {
}
