package dev.yggdrasil.backend.infrastructure.cache;


import dev.yggdrasil.backend.infrastructure.configuration.YggdrasilProperties;
import dev.yggdrasil.backend.domain.ReferenceListStore;
import dev.yggdrasil.core.masterdata.InMemoryListProvider;
import dev.yggdrasil.core.masterdata.ListProvider;
import dev.yggdrasil.core.masterdata.ReferenceList;
import dev.yggdrasil.core.serialization.ModelSerializer;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * Two-tier (L1 O(1) JVM + L2 SQLite/Redis) {@link ListProvider} backed by {@link ReferenceListStore}
 * (SQLite or MongoDB) with cross-replica invalidation via {@link CacheBackend}.
 */
@Component
public class CachedListProvider implements ListProvider {

    public static final String NAMESPACE = "reference_lists";
    private static final String GLOBAL_SCOPE = "__GLOBAL__";

    private final ReferenceListStore listStore;
    private final CacheBackend cacheBackend;
    private final ModelSerializer serializer;
    private final Duration timeToLive;
    private final InMemoryListProvider localL1 = new InMemoryListProvider();

    public CachedListProvider(
        ReferenceListStore listStore,
        CacheBackend cacheBackend,
        ModelSerializer serializer,
        YggdrasilProperties properties
    ) {
        this.listStore = listStore;
        this.cacheBackend = cacheBackend;
        this.serializer = serializer;
        this.timeToLive = Duration.ofSeconds(properties.cache().timeToLiveSeconds());
    }

    @PostConstruct
    public void initialize() {
        cacheBackend.subscribeInvalidations(event -> {
            if (NAMESPACE.equals(event.namespace()) && event.key() != null) {
                reloadFromL2OrStore(event.key());
            }
        });
        warmUp();
    }

    public void warmUp() {
        for (ReferenceList list : listStore.findAll()) {
            registerInL1AndL2(list, false);
        }
    }

    @Override
    public boolean contains(String mandatorId, String listName, Object value) {
        return findList(mandatorId, listName)
            .map(list -> list.containsValue(value))
            .orElse(false);
    }

    @Override
    public boolean matchesAnyPrefix(String mandatorId, String listName, Object value) {
        return findList(mandatorId, listName)
            .map(list -> list.matchesAnyPrefix(value))
            .orElse(false);
    }

    @Override
    public Optional<ReferenceList> findList(String mandatorId, String listName) {
        if (listName == null || listName.isBlank()) {
            return Optional.empty();
        }
        Optional<ReferenceList> l1 = localL1.findList(mandatorId, listName);
        if (l1.isPresent()) {
            return l1;
        }
        if (mandatorId != null && !mandatorId.isBlank()) {
            Optional<ReferenceList> scoped = loadSingle(mandatorId, listName);
            if (scoped.isPresent()) {
                return scoped;
            }
        }
        return loadSingle(null, listName);
    }

    public List<ReferenceList> findByMandator(String mandatorId) {
        return listStore.findByMandator(mandatorId);
    }

    public ReferenceList upsert(ReferenceList list) {
        ReferenceList saved = listStore.upsert(list);
        registerInL1AndL2(saved, true);
        return saved;
    }

    public boolean delete(String mandatorId, String listName) {
        boolean deleted = listStore.delete(mandatorId, listName);
        String key = cacheKey(mandatorId, listName);
        localL1.remove(mandatorId, listName);
        cacheBackend.evict(NAMESPACE, key);
        cacheBackend.publishInvalidation(NAMESPACE, key);
        return deleted;
    }

    private Optional<ReferenceList> loadSingle(String mandatorId, String listName) {
        String key = cacheKey(mandatorId, listName);
        Optional<String> l2Json = cacheBackend.get(NAMESPACE, key);
        if (l2Json.isPresent()) {
            ReferenceList list = serializer.jsonMapper().readValue(l2Json.get(), ReferenceList.class);
            localL1.register(list);
            return Optional.of(list);
        }
        Optional<ReferenceList> fromDb = listStore.findByScopeAndName(mandatorId, listName);
        fromDb.ifPresent(list -> registerInL1AndL2(list, false));
        return fromDb;
    }

    private void reloadFromL2OrStore(String compositeKey) {
        int sep = compositeKey.indexOf("::");
        if (sep <= 0) {
            return;
        }
        String rawScope = compositeKey.substring(0, sep);
        String listName = compositeKey.substring(sep + 2);
        String mandatorId = GLOBAL_SCOPE.equals(rawScope) ? null : rawScope;
        localL1.remove(mandatorId, listName);
        loadSingle(mandatorId, listName);
    }

    private void registerInL1AndL2(ReferenceList list, boolean broadcast) {
        String key = cacheKey(list.mandatorId(), list.name());
        localL1.register(list);
        cacheBackend.put(NAMESPACE, key, serializer.toJson(list), timeToLive);
        if (broadcast) {
            cacheBackend.publishInvalidation(NAMESPACE, key);
        }
    }

    private String cacheKey(String mandatorId, String listName) {
        String scope = (mandatorId == null || mandatorId.isBlank()) ? GLOBAL_SCOPE : mandatorId;
        return scope + "::" + listName;
    }
}
