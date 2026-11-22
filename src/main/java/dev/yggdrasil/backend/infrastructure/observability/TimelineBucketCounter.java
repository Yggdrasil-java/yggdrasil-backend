package dev.yggdrasil.backend.infrastructure.observability;

import dev.yggdrasil.backend.api.dto.ThroughputBucketMetrics;

import java.time.Instant;
import java.util.concurrent.atomic.LongAdder;

/**
 * Lock-free one-minute time-series accumulator for evaluation throughput, alerts, errors, and latency.
 */
final class TimelineBucketCounter {

    private final long epochMinute;
    private final LongAdder evaluations = new LongAdder();
    private final LongAdder alerts = new LongAdder();
    private final LongAdder errors = new LongAdder();
    private final LongAdder totalDurationMicros = new LongAdder();

    TimelineBucketCounter(long epochMinute) {
        this.epochMinute = epochMinute;
    }

    void recordEvaluation(boolean isAlert, long durationMicros) {
        evaluations.increment();
        if (isAlert) {
            alerts.increment();
        }
        totalDurationMicros.add(Math.max(0L, durationMicros));
    }

    void recordError() {
        errors.increment();
    }

    long epochMinute() {
        return epochMinute;
    }

    ThroughputBucketMetrics snapshot() {
        long evalCount = evaluations.sum();
        double avgLatency = evalCount == 0L ? 0.0 : (double) totalDurationMicros.sum() / evalCount;
        return new ThroughputBucketMetrics(
            Instant.ofEpochSecond(epochMinute * 60L),
            evalCount,
            alerts.sum(),
            errors.sum(),
            avgLatency
        );
    }
}
