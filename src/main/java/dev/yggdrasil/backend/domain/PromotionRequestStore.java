package dev.yggdrasil.backend.domain;

import java.util.List;
import java.util.Optional;

public interface PromotionRequestStore {

    void insert(PromotionRequest request);

    void update(PromotionRequest request);

    Optional<PromotionRequest> findPendingByRevision(String mandatorId, String revisionId);

    List<PromotionRequest> findByMandator(String mandatorId, int limit);
}
