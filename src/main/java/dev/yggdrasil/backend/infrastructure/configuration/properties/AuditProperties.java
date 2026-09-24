package dev.yggdrasil.backend.infrastructure.configuration.properties;

import dev.yggdrasil.backend.infrastructure.configuration.AuditTracePolicy;
import dev.yggdrasil.core.engine.EvaluationResult;

import java.util.Set;

/**
 * Evaluation audit recording settings under {@code yggdrasil.audit}.
 */
public record AuditProperties(
    boolean recordEvaluations,
    AuditTracePolicy tracePolicy,
    Set<String> alertDecisions
) {
    private static final Set<String> DEFAULT_ALERT_DECISIONS = Set.of("DECLINE", "REVIEW", "CHALLENGE");

    public AuditProperties {
        tracePolicy = tracePolicy == null ? AuditTracePolicy.ALERTS_ONLY : tracePolicy;
        alertDecisions = (alertDecisions == null || alertDecisions.isEmpty())
            ? DEFAULT_ALERT_DECISIONS
            : Set.copyOf(alertDecisions);
    }

    public boolean shouldPersistTrace(EvaluationResult result) {
        if (result == null) {
            return false;
        }
        return switch (tracePolicy) {
            case ALWAYS -> true;
            case NEVER -> false;
            case ALERTS_ONLY -> result.decision() != null && alertDecisions.contains(result.decision());
        };
    }

    public static AuditProperties defaults() {
        return new AuditProperties(true, AuditTracePolicy.ALERTS_ONLY, DEFAULT_ALERT_DECISIONS);
    }
}
