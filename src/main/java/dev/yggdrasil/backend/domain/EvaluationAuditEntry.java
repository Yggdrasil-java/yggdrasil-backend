package dev.yggdrasil.backend.domain;

import java.time.Instant;
import java.util.List;

/**
 * Immutable audit entry persisted for each real-time decision evaluation.
 */
public record EvaluationAuditEntry(
    long id,
    String eventId,
    String mandatorId,
    String revisionId,
    String revisionKey,
    int revisionVersion,
    String decision,
    double score,
    List<String> reasonCodes,
    long durationMicros,
    Instant evaluatedAt,
    boolean hasTrace
) {
}
