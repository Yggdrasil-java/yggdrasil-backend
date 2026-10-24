package dev.yggdrasil.backend.infrastructure.cache;

import dev.yggdrasil.backend.domain.ChampionPromotedEvent;
import dev.yggdrasil.backend.domain.ModelRevisionStore;
import dev.yggdrasil.backend.infrastructure.configuration.YggdrasilProperties;
import dev.yggdrasil.core.engine.CompiledRevision;
import dev.yggdrasil.core.engine.RuleEngine;
import dev.yggdrasil.core.model.ModelRevision;
import dev.yggdrasil.core.serialization.ModelSerializer;
import jakarta.annotation.PostConstruct;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Two-tier (L1 JVM + L2 SQLite/Redis) cache of pre-compiled active {@code CHAMPION} revisions.
 * <ul>
 *   <li>L1 holds {@link CompiledRevision} in a lock-free {@link ConcurrentHashMap} for sub-millisecond evaluation</li>
 *   <li>L2 stores serialized JSON in {@link CacheBackend} (SQLite or Redis) with TTL</li>
 *   <li>On promotion/rollback, updates both tiers and broadcasts a {@link CacheInvalidationEvent}
 *       so peer replicas evict stale L1 compiled revisions immediately</li>
 * </ul>
 */
@Component
public class CompiledRevisionCache {

    public static final String NAMESPACE = "champions";

    private final ModelRevisionStore revisionStore;
    private final RuleEngine ruleEngine;
    private final CacheBackend cacheBackend;
    private final ModelSerializer serializer;
    private final Duration timeToLive;

    private static final int MAX_REVISION_CACHE_ENTRIES = 128;

    private final ConcurrentHashMap<String, CompiledRevision> localL1Cache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<ModelRevision, CompiledRevision> localRevisionCache = new ConcurrentHashMap<>();

    public CompiledRevisionCache(
        ModelRevisionStore revisionStore,
        RuleEngine ruleEngine,
        CacheBackend cacheBackend,
        ModelSerializer serializer,
        YggdrasilProperties properties
    ) {
        this.revisionStore = revisionStore;
        this.ruleEngine = ruleEngine;
        this.cacheBackend = cacheBackend;
        this.serializer = serializer;
        this.timeToLive = Duration.ofSeconds(properties.cache().timeToLiveSeconds());
    }

    @PostConstruct
    public void initialize() {
        cacheBackend.subscribeInvalidations(event -> {
            if (NAMESPACE.equals(event.namespace())) {
                if (event.key() == null || "*".equals(event.key())) {
                    localL1Cache.clear();
                } else {
                    localL1Cache.remove(event.key());
                }
            }
        });
        warmUpChampions();
    }

    public void warmUpChampions() {
        List<ModelRevision> champions = revisionStore.findAllChampions();
        for (ModelRevision champion : champions) {
            putLocalAndL2(champion, false);
        }
    }

    public Optional<CompiledRevision> getChampion(String mandatorId, String modelKey) {
        String key = cacheKey(mandatorId, modelKey);

        // 1. L1 local JVM hit
        CompiledRevision l1 = localL1Cache.get(key);
        if (l1 != null) {
            return Optional.of(l1);
        }

        // 2. L2 cache hit (SQLite or Redis)
        Optional<String> l2Json = cacheBackend.get(NAMESPACE, key);
        if (l2Json.isPresent()) {
            ModelRevision revision = serializer.revisionFromJson(l2Json.get());
            CompiledRevision compiled = ruleEngine.compile(revision);
            localL1Cache.put(key, compiled);
            return Optional.of(compiled);
        }

        // 3. Primary database fallback (SQLite or MongoDB)
        return revisionStore.findChampion(mandatorId, modelKey)
            .map(champion -> putLocalAndL2(champion, false));
    }

    @EventListener
    public void onChampionPromoted(ChampionPromotedEvent event) {
        if (event != null && event.newChampion() != null) {
            putChampion(event.newChampion());
        }
    }

    public CompiledRevision putChampion(ModelRevision champion) {
        return putLocalAndL2(champion, true);
    }

    public void evict(String mandatorId, String modelKey) {
        String key = cacheKey(mandatorId, modelKey);
        localL1Cache.remove(key);
        cacheBackend.evict(NAMESPACE, key);
        cacheBackend.publishInvalidation(NAMESPACE, key);
    }

    public void evictLocalOnly(String mandatorId, String modelKey) {
        localL1Cache.remove(cacheKey(mandatorId, modelKey));
    }

    public CompiledRevision getOrCompileRevision(ModelRevision revision) {
        CompiledRevision existing = localRevisionCache.get(revision);
        if (existing != null) {
            return existing;
        }
        if (localRevisionCache.size() >= MAX_REVISION_CACHE_ENTRIES) {
            localRevisionCache.clear();
        }
        CompiledRevision compiled = ruleEngine.compile(revision);
        localRevisionCache.put(revision, compiled);
        return compiled;
    }

    public int loadedChampionCount() {
        return localL1Cache.size();
    }

    private CompiledRevision putLocalAndL2(ModelRevision champion, boolean broadcastInvalidation) {
        String key = cacheKey(champion.mandatorId(), champion.key());
        CompiledRevision compiled = ruleEngine.compile(champion);
        localL1Cache.put(key, compiled);
        cacheBackend.put(NAMESPACE, key, serializer.toJson(champion), timeToLive);
        if (broadcastInvalidation) {
            cacheBackend.publishInvalidation(NAMESPACE, key);
        }
        return compiled;
    }

    private String cacheKey(String mandatorId, String modelKey) {
        return mandatorId + "::" + modelKey;
    }
}
