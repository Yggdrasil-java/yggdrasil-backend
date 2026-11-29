package dev.yggdrasil.backend.api.dto;

import java.time.Instant;

/**
 * Per-minute throughput and latency time-series bucket for real-time backend charts.
 */
public record ThroughputBucketMetrics(
    Instant bucketStart,
    long evaluations,
    long alerts,
    long errors,
    double averageLatencyMicros
) {
}
