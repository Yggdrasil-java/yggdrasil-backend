package dev.yggdrasil.backend.api.dto;

/**
 * Operational metrics for Onda 3 scale & low-latency subsystems:
 * SLA budget compliance, async write-behind queues, Redis Streams event replication,
 * Live Shadow Challenger divergence, and Webhook Outbox health.
 */
public record ScaleRuntimeMetrics(
    boolean asyncWriteBehindEnabled,
    long slaMaxEvaluationMillis,
    long slaBreachCount,
    int pendingEventArchiveWrites,
    int pendingAuditWrites,
    long writeBehindBackpressureFallbacks,
    boolean redisEventReplicationActive,
    long replicatedEventsPublished,
    long replicatedEventsReceived,
    long shadowEvaluationsTotal,
    long shadowDivergencesTotal,
    double shadowDivergenceRatePercent,
    long webhookDeliveriesTotal,
    long webhookPendingOutboxCount,
    long webhookDeadLetterCount
) {
}
