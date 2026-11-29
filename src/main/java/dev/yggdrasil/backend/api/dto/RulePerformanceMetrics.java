package dev.yggdrasil.backend.api.dto;

/**
 * Aggregated execution count, hit rate, and latency statistics for a single rule.
 */
public record RulePerformanceMetrics(
    String mandatorId,
    String ruleId,
    String ruleName,
    long matchedCount,
    long shadowMatchedCount,
    long evaluatedCount,
    double hitRatePercent,
    double averageDurationMicros
) {
}
