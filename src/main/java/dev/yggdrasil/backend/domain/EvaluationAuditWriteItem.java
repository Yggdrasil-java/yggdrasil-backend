package dev.yggdrasil.backend.domain;

import dev.yggdrasil.core.engine.EvaluationResult;

import java.util.Objects;

/**
 * Single evaluation audit payload queued for synchronous or asynchronous batch persistence.
 */
public record EvaluationAuditWriteItem(
    EvaluationResult result,
    boolean includeTrace
) {
    public EvaluationAuditWriteItem {
        Objects.requireNonNull(result, "result must not be null");
    }
}
