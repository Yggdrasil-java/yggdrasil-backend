package dev.yggdrasil.backend.domain;

import dev.yggdrasil.core.engine.EvaluationResult;

import java.util.List;
import java.util.Optional;

public interface EvaluationAuditStore {

    default void record(EvaluationResult result) {
        record(result, false);
    }

    void record(EvaluationResult result, boolean includeTrace);

    default void recordBatch(List<EvaluationAuditWriteItem> items) {
        if (items == null || items.isEmpty()) {
            return;
        }
        for (EvaluationAuditWriteItem item : items) {
            if (item != null) {
                record(item.result(), item.includeTrace());
            }
        }
    }

    List<EvaluationAuditEntry> findRecent(String mandatorId, int limit);

    Optional<EvaluationAuditDetail> findDetailById(String mandatorId, long auditId);

    MandatorDecisionSummary summarizeByMandator(String mandatorId);
}
