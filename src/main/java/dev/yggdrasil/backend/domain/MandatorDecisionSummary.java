package dev.yggdrasil.backend.domain;

import java.util.Map;

/**
 * Aggregated evaluation statistics and decision distribution for a mandator.
 */
public record MandatorDecisionSummary(
    String mandatorId,
    long totalEvaluations,
    double averageDurationMicros,
    Map<String, Long> decisionCounts
) {
}
