package dev.yggdrasil.backend.application;

import dev.yggdrasil.backend.domain.ResourceNotFoundException;

import dev.yggdrasil.backend.infrastructure.cache.CachedListProvider;
import dev.yggdrasil.core.masterdata.ReferenceList;
import org.springframework.stereotype.Service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Service
public class ReferenceListService {

    private final CachedListProvider listProvider;
    private final MandatorService mandatorService;

    public ReferenceListService(CachedListProvider listProvider, MandatorService mandatorService) {
        this.listProvider = listProvider;
        this.mandatorService = mandatorService;
    }

    public List<ReferenceList> listByMandator(String mandatorId) {
        if (mandatorId != null && !mandatorId.isBlank()) {
            mandatorService.requireExists(mandatorId);
        }
        return listProvider.findByMandator(mandatorId);
    }

    public ReferenceList get(String mandatorId, String listName) {
        return listProvider.findList(mandatorId, listName)
            .orElseThrow(() -> new ResourceNotFoundException("ReferenceList not found: " + listName));
    }

    public ReferenceList upsert(String mandatorId, String listName, String description, boolean caseInsensitive, Set<String> entries) {
        if (mandatorId != null && !mandatorId.isBlank()) {
            mandatorService.requireExists(mandatorId);
        }
        if (listName == null || listName.isBlank()) {
            throw new IllegalArgumentException("ReferenceList name must not be blank");
        }
        ReferenceList list = new ReferenceList(listName, description, mandatorId, caseInsensitive, entries);
        return listProvider.upsert(list);
    }

    public ReferenceList addEntries(String mandatorId, String listName, Set<String> entriesToAdd) {
        ReferenceList existing = get(mandatorId, listName);
        Set<String> merged = new LinkedHashSet<>(existing.entries());
        if (entriesToAdd != null) {
            merged.addAll(entriesToAdd);
        }
        return listProvider.upsert(new ReferenceList(
            existing.name(),
            existing.description(),
            mandatorId,
            existing.caseInsensitive(),
            merged
        ));
    }

    public ReferenceList removeEntries(String mandatorId, String listName, Set<String> entriesToRemove) {
        ReferenceList existing = get(mandatorId, listName);
        Set<String> remaining = new LinkedHashSet<>(existing.entries());
        if (entriesToRemove != null) {
            remaining.removeAll(entriesToRemove);
        }
        return listProvider.upsert(new ReferenceList(
            existing.name(),
            existing.description(),
            mandatorId,
            existing.caseInsensitive(),
            remaining
        ));
    }

    public void delete(String mandatorId, String listName) {
        if (!listProvider.delete(mandatorId, listName)) {
            throw new ResourceNotFoundException("ReferenceList not found: " + listName);
        }
    }
}
