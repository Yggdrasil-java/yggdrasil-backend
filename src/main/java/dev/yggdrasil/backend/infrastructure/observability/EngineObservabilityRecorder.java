package dev.yggdrasil.backend.infrastructure.observability;

import dev.yggdrasil.backend.api.dto.BackendObservabilitySnapshot;
import dev.yggdrasil.backend.api.dto.JvmRuntimeMetrics;
import dev.yggdrasil.backend.api.dto.MandatorRuntimeMetrics;
import dev.yggdrasil.backend.api.dto.RulePerformanceMetrics;
import dev.yggdrasil.backend.api.dto.ScaleRuntimeMetrics;
import dev.yggdrasil.backend.api.dto.ThroughputBucketMetrics;
import dev.yggdrasil.backend.domain.WebhookDeliveryStatus;
import dev.yggdrasil.backend.domain.WebhookOutboxStore;
import dev.yggdrasil.backend.infrastructure.cache.CacheBackend;
import dev.yggdrasil.backend.infrastructure.cache.CacheStatistics;
import dev.yggdrasil.backend.infrastructure.cache.CompiledRevisionCache;
import dev.yggdrasil.backend.infrastructure.configuration.YggdrasilProperties;
import dev.yggdrasil.backend.infrastructure.persistence.AsyncWriteBehindPersistencePipeline;
import dev.yggdrasil.backend.infrastructure.persistence.EventReplicationBridge;
import dev.yggdrasil.core.engine.EvaluationResult;
import dev.yggdrasil.core.engine.MatchedRule;
import dev.yggdrasil.core.engine.RuleTrace;
import dev.yggdrasil.core.model.RuleMode;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Component;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryUsage;
import java.lang.management.OperatingSystemMXBean;
import java.lang.management.RuntimeMXBean;
import java.lang.management.ThreadMXBean;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAdder;

/**
 * Central lock-free backend observability recorder combining Micrometer/Prometheus exposition
 * with an in-memory rolling window for the live Angular monitoring console.
 */
@Component
public class EngineObservabilityRecorder {

    private static final int TIMELINE_WINDOW_MINUTES = 30;
    private static final double BYTES_PER_MEGABYTE = 1024.0 * 1024.0;

    private final MeterRegistry meterRegistry;
    private final YggdrasilProperties properties;
    private final CacheBackend cacheBackend;
    private final CompiledRevisionCache revisionCache;
    private final AsyncWriteBehindPersistencePipeline writeBehindPipeline;
    private final EventReplicationBridge replicationBridge;
    private final WebhookOutboxStore webhookOutboxStore;

    private final LongAdder totalEvaluations = new LongAdder();
    private final LongAdder totalAlerts = new LongAdder();
    private final LongAdder totalErrors = new LongAdder();
    private final LongAdder slaBreaches = new LongAdder();
    private final LongAdder shadowEvaluations = new LongAdder();
    private final LongAdder shadowDivergences = new LongAdder();
    private final LongAdder webhookDeliveries = new LongAdder();
    private final LatencyWindowBuffer globalLatency = new LatencyWindowBuffer(4096);
    private final ConcurrentHashMap<String, LongAdder> globalDecisions = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, TimelineBucketCounter> timelineBuckets = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, RulePerformanceTracker> ruleTrackers = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, MandatorMetricsTracker> mandatorTrackers = new ConcurrentHashMap<>();

    public EngineObservabilityRecorder(
        MeterRegistry meterRegistry,
        YggdrasilProperties properties,
        CacheBackend cacheBackend,
        CompiledRevisionCache revisionCache,
        AsyncWriteBehindPersistencePipeline writeBehindPipeline,
        EventReplicationBridge replicationBridge,
        WebhookOutboxStore webhookOutboxStore
    ) {
        this.meterRegistry = meterRegistry;
        this.properties = properties;
        this.cacheBackend = cacheBackend;
        this.revisionCache = revisionCache;
        this.writeBehindPipeline = writeBehindPipeline;
        this.replicationBridge = replicationBridge;
        this.webhookOutboxStore = webhookOutboxStore;
    }

    @PostConstruct
    public void registerGauges() {
        Gauge.builder("yggdrasil.cache.hits", cacheBackend, backend -> backend.statistics().hits())
            .description("Total L2 cache hits")
            .register(meterRegistry);
        Gauge.builder("yggdrasil.cache.misses", cacheBackend, backend -> backend.statistics().misses())
            .description("Total L2 cache misses")
            .register(meterRegistry);
        Gauge.builder("yggdrasil.cache.entries", cacheBackend, backend -> backend.statistics().entryCount())
            .description("Active entries stored in the L2 cache backend")
            .register(meterRegistry);
        Gauge.builder("yggdrasil.champions.loaded", revisionCache, CompiledRevisionCache::loadedChampionCount)
            .description("Pre-compiled Champion revisions currently resident in L1 JVM cache")
            .register(meterRegistry);
        Gauge.builder("yggdrasil.writebehind.events.pending", writeBehindPipeline, AsyncWriteBehindPersistencePipeline::pendingEventWrites)
            .description("Queued event archive writes awaiting async batch flush")
            .register(meterRegistry);
        Gauge.builder("yggdrasil.writebehind.audits.pending", writeBehindPipeline, AsyncWriteBehindPersistencePipeline::pendingAuditWrites)
            .description("Queued evaluation audit writes awaiting async batch flush")
            .register(meterRegistry);
        Gauge.builder("yggdrasil.replication.events.published", replicationBridge, EventReplicationBridge::publishedCount)
            .description("Total real-time events published to Redis Streams cluster replication")
            .register(meterRegistry);
        Gauge.builder("yggdrasil.replication.events.received", replicationBridge, EventReplicationBridge::receivedCount)
            .description("Total real-time events ingested from peer replicas via Redis Streams")
            .register(meterRegistry);
        Gauge.builder("yggdrasil.webhooks.outbox.pending", webhookOutboxStore, store -> store.countByStatus(WebhookDeliveryStatus.PENDING))
            .description("Pending webhook messages awaiting delivery in the outbox")
            .register(meterRegistry);
        Gauge.builder("yggdrasil.webhooks.outbox.dead_letter", webhookOutboxStore, store -> store.countByStatus(WebhookDeliveryStatus.DEAD_LETTER))
            .description("Webhook messages moved to Dead Letter after exhausting retries")
            .register(meterRegistry);
    }

    public void recordEvaluation(EvaluationResult result) {
        if (result == null) {
            return;
        }
        recordEvaluation(result, Math.max(0L, result.totalDurationMicros()));
    }

    public void recordEvaluation(EvaluationResult result, long endToEndDurationMicros) {
        if (result == null) {
            return;
        }
        Instant now = Instant.now();
        String mandatorId = normalizeTag(result.mandatorId());
        String modelKey = normalizeTag(result.revisionKey());
        String decisionKey = (result.decision() == null || result.decision().isBlank()) ? "<NONE>" : result.decision();
        boolean isAlert = isAlertDecision(decisionKey);
        long durationMicros = Math.max(0L, endToEndDurationMicros);

        totalEvaluations.increment();
        if (isAlert) {
            totalAlerts.increment();
        }
        long slaLimitMicros = properties.performance().slaMaxEvaluationMillis() * 1_000L;
        if (durationMicros > slaLimitMicros) {
            slaBreaches.increment();
            meterRegistry.counter(
                "yggdrasil.evaluations.sla.breaches.total",
                "mandator", mandatorId,
                "modelKey", modelKey
            ).increment();
        }
        globalLatency.record(durationMicros);
        globalDecisions.computeIfAbsent(decisionKey, k -> new LongAdder()).increment();

        long epochMinute = now.getEpochSecond() / 60L;
        timelineBuckets.computeIfAbsent(epochMinute, TimelineBucketCounter::new)
            .recordEvaluation(isAlert, durationMicros);
        pruneOldBuckets(epochMinute);

        mandatorTrackers.computeIfAbsent(mandatorId, MandatorMetricsTracker::new)
            .recordEvaluation(decisionKey, isAlert, durationMicros, now);

        recordRuleMetrics(mandatorId, result);

        // Micrometer / Prometheus exposition
        meterRegistry.counter(
            "yggdrasil.evaluations.total",
            "mandator", mandatorId,
            "modelKey", modelKey,
            "decision", decisionKey
        ).increment();

        Timer.builder("yggdrasil.evaluations.duration")
            .description("Rule engine end-to-end evaluation duration")
            .tag("mandator", mandatorId)
            .tag("modelKey", modelKey)
            .publishPercentileHistogram()
            .publishPercentiles(0.50, 0.95, 0.99)
            .register(meterRegistry)
            .record(durationMicros, TimeUnit.MICROSECONDS);
    }

    public void recordError(String mandatorId, String modelKey) {
        String safeMandator = normalizeTag(mandatorId);
        String safeModel = normalizeTag(modelKey);
        totalErrors.increment();

        long epochMinute = Instant.now().getEpochSecond() / 60L;
        timelineBuckets.computeIfAbsent(epochMinute, TimelineBucketCounter::new).recordError();
        pruneOldBuckets(epochMinute);

        mandatorTrackers.computeIfAbsent(safeMandator, MandatorMetricsTracker::new).recordError();

        meterRegistry.counter(
            "yggdrasil.evaluations.errors.total",
            "mandator", safeMandator,
            "modelKey", safeModel
        ).increment();
    }

    public void recordShadowEvaluation(
        String mandatorId,
        String modelKey,
        String championDecision,
        String shadowDecision,
        boolean diverged,
        long durationMicros
    ) {
        String safeMandator = normalizeTag(mandatorId);
        String safeModel = normalizeTag(modelKey);
        shadowEvaluations.increment();
        if (diverged) {
            shadowDivergences.increment();
        }
        meterRegistry.counter(
            "yggdrasil.shadow.evaluations.total",
            "mandator", safeMandator,
            "modelKey", safeModel,
            "diverged", String.valueOf(diverged)
        ).increment();
        Timer.builder("yggdrasil.shadow.duration")
            .description("Asynchronous Live Shadow Challenger evaluation duration")
            .tag("mandator", safeMandator)
            .tag("modelKey", safeModel)
            .register(meterRegistry)
            .record(Math.max(0L, durationMicros), TimeUnit.MICROSECONDS);
    }

    public void recordWebhookDelivery(String mandatorId, String outcome) {
        String safeMandator = normalizeTag(mandatorId);
        String safeOutcome = normalizeTag(outcome);
        if ("DELIVERED".equals(safeOutcome)) {
            webhookDeliveries.increment();
        }
        meterRegistry.counter(
            "yggdrasil.webhooks.deliveries.total",
            "mandator", safeMandator,
            "outcome", safeOutcome
        ).increment();
    }

    public void reset() {
        totalEvaluations.reset();
        totalAlerts.reset();
        totalErrors.reset();
        slaBreaches.reset();
        shadowEvaluations.reset();
        shadowDivergences.reset();
        webhookDeliveries.reset();
        globalLatency.reset();
        globalDecisions.clear();
        timelineBuckets.clear();
        ruleTrackers.clear();
        mandatorTrackers.clear();
    }

    public BackendObservabilitySnapshot snapshot(String mandatorFilter) {
        Instant now = Instant.now();
        long currentMinute = now.getEpochSecond() / 60L;
        pruneOldBuckets(currentMinute);

        List<ThroughputBucketMetrics> timeline = new ArrayList<>(TIMELINE_WINDOW_MINUTES);
        long lastFiveMinutesCount = 0L;
        for (long minute = currentMinute - TIMELINE_WINDOW_MINUTES + 1; minute <= currentMinute; minute++) {
            TimelineBucketCounter counter = timelineBuckets.get(minute);
            ThroughputBucketMetrics bucket = counter != null
                ? counter.snapshot()
                : new ThroughputBucketMetrics(Instant.ofEpochSecond(minute * 60L), 0L, 0L, 0L, 0.0);
            timeline.add(bucket);
            if (minute > currentMinute - 5) {
                lastFiveMinutesCount += bucket.evaluations();
            }
        }

        long evals = totalEvaluations.sum();
        long errors = totalErrors.sum();
        double errorRate = (evals + errors) == 0L ? 0.0 : ((double) errors / (evals + errors)) * 100.0;
        double evaluationsPerMinute = lastFiveMinutesCount / 5.0;

        Map<String, Long> decisionCounts = new LinkedHashMap<>();
        globalDecisions.entrySet().stream()
            .sorted((a, b) -> Long.compare(b.getValue().sum(), a.getValue().sum()))
            .forEach(e -> decisionCounts.put(e.getKey(), e.getValue().sum()));

        List<RulePerformanceMetrics> topRules = ruleTrackers.values().stream()
            .map(RulePerformanceTracker::snapshot)
            .filter(r -> mandatorFilter == null || mandatorFilter.isBlank() || mandatorFilter.equals(r.mandatorId()))
            .sorted(Comparator.comparingLong((RulePerformanceMetrics r) -> r.matchedCount() + r.shadowMatchedCount())
                .reversed()
                .thenComparing(Comparator.comparingDouble(RulePerformanceMetrics::averageDurationMicros).reversed()))
            .limit(15)
            .toList();

        List<MandatorRuntimeMetrics> mandators = mandatorTrackers.values().stream()
            .map(MandatorMetricsTracker::snapshot)
            .sorted(Comparator.comparingLong(MandatorRuntimeMetrics::totalEvaluations).reversed())
            .toList();

        CacheStatistics cacheStats = cacheBackend.statistics();
        long shadowTotal = shadowEvaluations.sum();
        long shadowDiv = shadowDivergences.sum();
        double shadowDivRate = shadowTotal == 0L ? 0.0 : ((double) shadowDiv / shadowTotal) * 100.0;
        ScaleRuntimeMetrics scaleMetrics = new ScaleRuntimeMetrics(
            writeBehindPipeline.isAsyncEnabled(),
            properties.performance().slaMaxEvaluationMillis(),
            slaBreaches.sum(),
            writeBehindPipeline.pendingEventWrites(),
            writeBehindPipeline.pendingAuditWrites(),
            writeBehindPipeline.backpressureFallbackCount(),
            replicationBridge.isActive(),
            replicationBridge.publishedCount(),
            replicationBridge.receivedCount(),
            shadowTotal,
            shadowDiv,
            shadowDivRate,
            webhookDeliveries.sum(),
            webhookOutboxStore.countByStatus(WebhookDeliveryStatus.PENDING),
            webhookOutboxStore.countByStatus(WebhookDeliveryStatus.DEAD_LETTER)
        );

        return new BackendObservabilitySnapshot(
            now,
            "UP",
            properties.storage().database(),
            properties.storage().cache(),
            properties.audit().tracePolicy(),
            revisionCache.loadedChampionCount(),
            cacheStats,
            collectJvmMetrics(),
            scaleMetrics,
            evals,
            totalAlerts.sum(),
            errors,
            evaluationsPerMinute,
            errorRate,
            globalLatency.snapshot(),
            decisionCounts,
            timeline,
            topRules,
            mandators
        );
    }

    private void recordRuleMetrics(String mandatorId, EvaluationResult result) {
        if (result.ruleTraces() != null && !result.ruleTraces().isEmpty()) {
            for (RuleTrace trace : result.ruleTraces()) {
                if (trace.skipped()) {
                    continue;
                }
                boolean isShadow = trace.mode() == RuleMode.SHADOW;
                String key = mandatorId + "::" + trace.ruleId();
                ruleTrackers.computeIfAbsent(key, k -> new RulePerformanceTracker(mandatorId, trace.ruleId(), trace.ruleName()))
                    .recordTrace(trace.ruleName(), trace.matched(), isShadow, trace.durationMicros());
                if (trace.matched()) {
                    meterRegistry.counter(
                        "yggdrasil.rules.matched.total",
                        "mandator", mandatorId,
                        "ruleId", trace.ruleId(),
                        "mode", isShadow ? "SHADOW" : "ACTIVE"
                    ).increment();
                }
            }
            return;
        }

        // Fallback when TraceLevel.NONE is enabled in high-throughput production
        for (MatchedRule matched : result.matchedRules()) {
            String key = mandatorId + "::" + matched.ruleId();
            ruleTrackers.computeIfAbsent(key, k -> new RulePerformanceTracker(mandatorId, matched.ruleId(), matched.ruleName()))
                .recordMatchedWithoutTrace(matched.ruleName(), false);
            meterRegistry.counter(
                "yggdrasil.rules.matched.total",
                "mandator", mandatorId,
                "ruleId", matched.ruleId(),
                "mode", "ACTIVE"
            ).increment();
        }
        for (MatchedRule shadow : result.shadowMatchedRules()) {
            String key = mandatorId + "::" + shadow.ruleId();
            ruleTrackers.computeIfAbsent(key, k -> new RulePerformanceTracker(mandatorId, shadow.ruleId(), shadow.ruleName()))
                .recordMatchedWithoutTrace(shadow.ruleName(), true);
            meterRegistry.counter(
                "yggdrasil.rules.matched.total",
                "mandator", mandatorId,
                "ruleId", shadow.ruleId(),
                "mode", "SHADOW"
            ).increment();
        }
    }

    private JvmRuntimeMetrics collectJvmMetrics() {
        RuntimeMXBean runtimeBean = ManagementFactory.getRuntimeMXBean();
        MemoryMXBean memoryBean = ManagementFactory.getMemoryMXBean();
        ThreadMXBean threadBean = ManagementFactory.getThreadMXBean();
        OperatingSystemMXBean osBean = ManagementFactory.getOperatingSystemMXBean();

        MemoryUsage heap = memoryBean.getHeapMemoryUsage();
        MemoryUsage nonHeap = memoryBean.getNonHeapMemoryUsage();

        double heapUsedMb = heap.getUsed() / BYTES_PER_MEGABYTE;
        double heapCommittedMb = heap.getCommitted() / BYTES_PER_MEGABYTE;
        double heapMaxMb = heap.getMax() > 0 ? heap.getMax() / BYTES_PER_MEGABYTE : heapCommittedMb;
        double heapPct = heapMaxMb > 0.0 ? (heapUsedMb / heapMaxMb) * 100.0 : 0.0;
        double nonHeapUsedMb = Math.max(0L, nonHeap.getUsed()) / BYTES_PER_MEGABYTE;

        long gcCount = 0L;
        long gcTimeMs = 0L;
        for (GarbageCollectorMXBean gcBean : ManagementFactory.getGarbageCollectorMXBeans()) {
            long c = gcBean.getCollectionCount();
            long t = gcBean.getCollectionTime();
            if (c > 0) gcCount += c;
            if (t > 0) gcTimeMs += t;
        }

        double processCpuPct = -1.0;
        double systemCpuPct = -1.0;
        if (osBean instanceof com.sun.management.OperatingSystemMXBean sunOs) {
            double procLoad = sunOs.getProcessCpuLoad();
            double sysLoad = sunOs.getCpuLoad();
            if (procLoad >= 0.0) processCpuPct = procLoad * 100.0;
            if (sysLoad >= 0.0) systemCpuPct = sysLoad * 100.0;
        }

        return new JvmRuntimeMetrics(
            System.getProperty("java.version", "unknown"),
            runtimeBean.getUptime() / 1000L,
            Runtime.getRuntime().availableProcessors(),
            heapUsedMb,
            heapCommittedMb,
            heapMaxMb,
            heapPct,
            nonHeapUsedMb,
            threadBean.getThreadCount(),
            threadBean.getDaemonThreadCount(),
            true,
            gcCount,
            gcTimeMs,
            processCpuPct,
            systemCpuPct
        );
    }

    private boolean isAlertDecision(String decisionKey) {
        Set<String> alerts = properties.audit().alertDecisions();
        return alerts != null && alerts.contains(decisionKey);
    }

    private void pruneOldBuckets(long currentMinute) {
        long minRetained = currentMinute - TIMELINE_WINDOW_MINUTES - 5;
        timelineBuckets.keySet().removeIf(minute -> minute < minRetained);
    }

    private String normalizeTag(String value) {
        return (value == null || value.isBlank()) ? "unknown" : value;
    }
}
