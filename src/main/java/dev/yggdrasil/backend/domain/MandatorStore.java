package dev.yggdrasil.backend.domain;

import dev.yggdrasil.core.model.Mandator;

import java.util.List;
import java.util.Optional;

public interface MandatorStore {

    List<Mandator> findAll();

    Optional<Mandator> findById(String id);

    boolean existsById(String id);

    void upsert(Mandator mandator);

    int deleteById(String id);
}
