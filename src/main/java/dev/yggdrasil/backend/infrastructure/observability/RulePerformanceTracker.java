package dev.yggdrasil.backend.infrastructure.observability;

import dev.yggdrasil.backend.api.dto.RulePerformanceMetrics;

import java.util.concurrent.atomic.LongAdder;

/**
 * Lock-free per-rule hit, shadow-hit, evaluation count, and microsecond latency accumulator.
 */
final class RulePerformanceTracker {

    private final String mandatorId;
    private final String ruleId;
    private volatile String ruleName;
    private final LongAdder matchedCount = new LongAdder();
    private final LongAdder shadowMatchedCount = new LongAdder();
    private final LongAdder evaluatedCount = new LongAdder();
    private final LongAdder totalDurationMicros = new LongAdder();

    RulePerformanceTracker(String mandatorId, String ruleId, String ruleName) {
        this.mandatorId = mandatorId;
        this.ruleId = ruleId;
        this.ruleName = ruleName;
    }

    void recordTrace(String latestName, boolean matched, boolean shadow, long durationMicros) {
        if (latestName != null && !latestName.isBlank()) {
            this.ruleName = latestName;
        }
        evaluatedCount.increment();
        if (matched) {
            if (shadow) {
                shadowMatchedCount.increment();
            } else {
                matchedCount.increment();
            }
        }
        totalDurationMicros.add(Math.max(0L, durationMicros));
    }

    void recordMatchedWithoutTrace(String latestName, boolean shadow) {
        if (latestName != null && !latestName.isBlank()) {
            this.ruleName = latestName;
        }
        evaluatedCount.increment();
        if (shadow) {
            shadowMatchedCount.increment();
        } else {
            matchedCount.increment();
        }
    }

    RulePerformanceMetrics snapshot() {
        long evaluated = evaluatedCount.sum();
        long matched = matchedCount.sum();
        long shadow = shadowMatchedCount.sum();
        double hitRate = evaluated == 0L ? 0.0 : ((double) (matched + shadow) / evaluated) * 100.0;
        double avgMicros = evaluated == 0L ? 0.0 : (double) totalDurationMicros.sum() / evaluated;
        return new RulePerformanceMetrics(
            mandatorId,
            ruleId,
            ruleName == null ? ruleId : ruleName,
            matched,
            shadow,
            evaluated,
            hitRate,
            avgMicros
        );
    }
}
