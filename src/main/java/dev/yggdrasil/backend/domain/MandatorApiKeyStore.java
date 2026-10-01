package dev.yggdrasil.backend.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface MandatorApiKeyStore {

    void insert(MandatorApiKey apiKey);

    List<MandatorApiKey> findByMandator(String mandatorId);

    Optional<MandatorApiKey> findActiveByHash(String keyHash);

    boolean revoke(String mandatorId, String keyId);

    void touchLastUsed(String keyId, Instant usedAt);
}
