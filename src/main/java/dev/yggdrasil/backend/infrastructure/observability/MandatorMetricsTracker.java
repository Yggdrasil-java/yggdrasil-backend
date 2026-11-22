package dev.yggdrasil.backend.infrastructure.observability;

import dev.yggdrasil.backend.api.dto.MandatorRuntimeMetrics;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.LongAdder;

/**
 * Lock-free runtime metrics tracker scoped to a single mandator.
 */
final class MandatorMetricsTracker {

    private final String mandatorId;
    private final LongAdder totalEvaluations = new LongAdder();
    private final LongAdder alertCount = new LongAdder();
    private final LongAdder errorCount = new LongAdder();
    private final ConcurrentHashMap<String, LongAdder> decisionCounts = new ConcurrentHashMap<>();
    private final LatencyWindowBuffer latencyWindow = new LatencyWindowBuffer(2048);
    private final AtomicReference<Instant> lastEvaluatedAt = new AtomicReference<>();

    MandatorMetricsTracker(String mandatorId) {
        this.mandatorId = mandatorId;
    }

    void recordEvaluation(String decisionKey, boolean isAlert, long durationMicros, Instant evaluatedAt) {
        totalEvaluations.increment();
        if (isAlert) {
            alertCount.increment();
        }
        decisionCounts.computeIfAbsent(decisionKey, k -> new LongAdder()).increment();
        latencyWindow.record(durationMicros);
        lastEvaluatedAt.set(evaluatedAt);
    }

    void recordError() {
        errorCount.increment();
    }

    MandatorRuntimeMetrics snapshot() {
        Map<String, Long> decisions = new LinkedHashMap<>();
        decisionCounts.entrySet().stream()
            .sorted((a, b) -> Long.compare(b.getValue().sum(), a.getValue().sum()))
            .forEach(e -> decisions.put(e.getKey(), e.getValue().sum()));

        return new MandatorRuntimeMetrics(
            mandatorId,
            totalEvaluations.sum(),
            alertCount.sum(),
            errorCount.sum(),
            decisions,
            latencyWindow.snapshot(),
            lastEvaluatedAt.get()
        );
    }
}
