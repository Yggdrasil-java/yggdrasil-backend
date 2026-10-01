package dev.yggdrasil.backend.domain;

import java.util.List;
import java.util.Optional;

public interface ShadowDeploymentStore {

    void upsert(ShadowDeployment deployment);

    Optional<ShadowDeployment> find(String mandatorId, String modelKey);

    List<ShadowDeployment> findByMandator(String mandatorId);

    List<ShadowDeployment> findAllEnabled();

    boolean delete(String mandatorId, String modelKey);
}
