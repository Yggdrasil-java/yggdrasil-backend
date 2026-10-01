package dev.yggdrasil.backend.domain;

import dev.yggdrasil.core.engine.EvaluationResult;

/**
 * Detailed evaluation audit record pairing summary metadata with its optional persisted
 * {@link EvaluationResult} trace for BPMN execution flow inspection.
 */
public record EvaluationAuditDetail(
    EvaluationAuditEntry entry,
    EvaluationResult evaluationResult
) {
}
