package dev.yggdrasil.backend.api.dto;

import dev.yggdrasil.backend.infrastructure.cache.CacheStatistics;
import dev.yggdrasil.backend.infrastructure.configuration.AuditTracePolicy;
import dev.yggdrasil.backend.infrastructure.configuration.CacheProvider;
import dev.yggdrasil.backend.infrastructure.configuration.DatabaseProvider;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Single-call consolidated backend observability snapshot powering the operational monitoring dashboard.
 */
public record BackendObservabilitySnapshot(
    Instant capturedAt,
    String status,
    DatabaseProvider databaseProvider,
    CacheProvider cacheProvider,
    AuditTracePolicy auditTracePolicy,
    int loadedChampionsInL1,
    CacheStatistics cacheStatistics,
    JvmRuntimeMetrics jvm,
    ScaleRuntimeMetrics scale,
    long totalEvaluations,
    long totalAlerts,
    long totalErrors,
    double evaluationsPerMinute,
    double errorRatePercent,
    LatencyPercentiles globalLatency,
    Map<String, Long> decisionCounts,
    List<ThroughputBucketMetrics> timeline,
    List<RulePerformanceMetrics> topRules,
    List<MandatorRuntimeMetrics> mandators
) {
}
