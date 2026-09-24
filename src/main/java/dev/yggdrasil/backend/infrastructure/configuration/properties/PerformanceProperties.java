package dev.yggdrasil.backend.infrastructure.configuration.properties;

/**
 * Low-latency runtime tuning, SLA budget, and asynchronous write-behind configuration
 * under {@code yggdrasil.performance}.
 */
public record PerformanceProperties(
    boolean asyncWriteBehind,
    int writeBehindQueueCapacity,
    int writeBehindBatchSize,
    long writeBehindFlushIntervalMillis,
    long slaMaxEvaluationMillis,
    long apiKeyCacheTimeToLiveSeconds
) {
    public PerformanceProperties {
        writeBehindQueueCapacity = writeBehindQueueCapacity <= 0 ? 10_000 : writeBehindQueueCapacity;
        writeBehindBatchSize = writeBehindBatchSize <= 0 ? 100 : writeBehindBatchSize;
        writeBehindFlushIntervalMillis = writeBehindFlushIntervalMillis <= 0 ? 25L : writeBehindFlushIntervalMillis;
        slaMaxEvaluationMillis = slaMaxEvaluationMillis <= 0 ? 1_000L : slaMaxEvaluationMillis;
        apiKeyCacheTimeToLiveSeconds = apiKeyCacheTimeToLiveSeconds <= 0 ? 60L : apiKeyCacheTimeToLiveSeconds;
    }

    public static PerformanceProperties defaults() {
        return new PerformanceProperties(true, 10_000, 100, 25L, 1_000L, 60L);
    }
}
