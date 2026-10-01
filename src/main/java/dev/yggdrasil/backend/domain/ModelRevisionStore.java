package dev.yggdrasil.backend.domain;

import dev.yggdrasil.core.model.ModelRevision;

import java.util.List;
import java.util.Optional;

public interface ModelRevisionStore {

    Optional<ModelRevision> findById(String revisionId);

    List<ModelRevision> findByMandator(String mandatorId);

    List<ModelRevision> findByMandatorAndKey(String mandatorId, String modelKey);

    Optional<ModelRevision> findChampion(String mandatorId, String modelKey);

    List<ModelRevision> findAllChampions();

    int nextVersion(String mandatorId, String modelKey);

    void insert(ModelRevision revision);

    void update(ModelRevision revision);

    void recordGovernanceAudit(
        String mandatorId,
        String action,
        String revisionId,
        String previousChampionId,
        String details
    );

    List<GovernanceAuditEntry> findGovernanceAudit(String mandatorId, int limit);
}
