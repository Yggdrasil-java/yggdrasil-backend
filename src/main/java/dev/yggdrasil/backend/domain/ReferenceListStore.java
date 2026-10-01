package dev.yggdrasil.backend.domain;

import dev.yggdrasil.core.masterdata.ReferenceList;

import java.util.List;
import java.util.Optional;

public interface ReferenceListStore {

    List<ReferenceList> findAll();

    List<ReferenceList> findByMandator(String mandatorId);

    Optional<ReferenceList> findByScopeAndName(String mandatorId, String listName);

    ReferenceList upsert(ReferenceList list);

    boolean delete(String mandatorId, String listName);
}
