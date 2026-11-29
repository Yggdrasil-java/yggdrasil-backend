package dev.yggdrasil.backend.api.dto;

/**
 * Live JVM, memory, thread, garbage collection, and CPU telemetry for the backend runtime.
 */
public record JvmRuntimeMetrics(
    String javaVersion,
    long uptimeSeconds,
    int availableProcessors,
    double heapUsedMegabytes,
    double heapCommittedMegabytes,
    double heapMaximumMegabytes,
    double heapUsagePercent,
    double nonHeapUsedMegabytes,
    int liveThreadCount,
    int daemonThreadCount,
    boolean virtualThreadsEnabled,
    long garbageCollectionCount,
    long garbageCollectionTimeMillis,
    double processCpuLoadPercent,
    double systemCpuLoadPercent
) {
}
