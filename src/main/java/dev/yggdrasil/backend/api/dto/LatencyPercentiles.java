package dev.yggdrasil.backend.api.dto;

/**
 * Latency distribution percentiles measured in microseconds over the active telemetry window.
 */
public record LatencyPercentiles(
    long sampleCount,
    double averageMicros,
    double p50Micros,
    double p95Micros,
    double p99Micros,
    double maximumMicros
) {
    public static LatencyPercentiles empty() {
        return new LatencyPercentiles(0L, 0.0, 0.0, 0.0, 0.0, 0.0);
    }
}
