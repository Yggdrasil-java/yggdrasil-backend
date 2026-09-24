package dev.yggdrasil.backend.infrastructure.configuration;

/**
 * Controls when full execution traces ({@code EvaluationResult} JSON) are persisted
 * alongside evaluation audit records for BPMN flow inspection.
 */
public enum AuditTracePolicy {
    ALWAYS,
    ALERTS_ONLY,
    NEVER
}
