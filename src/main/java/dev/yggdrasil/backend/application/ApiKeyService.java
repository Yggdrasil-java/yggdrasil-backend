package dev.yggdrasil.backend.application;

import dev.yggdrasil.backend.api.dto.ApiKeySummaryResponse;
import dev.yggdrasil.backend.api.dto.CreatedApiKeyResponse;
import dev.yggdrasil.backend.domain.MandatorApiKey;
import dev.yggdrasil.backend.domain.MandatorApiKeyStore;
import dev.yggdrasil.backend.domain.ResourceNotFoundException;
import dev.yggdrasil.backend.infrastructure.configuration.YggdrasilProperties;
import dev.yggdrasil.backend.infrastructure.security.ApiKeyHasher;
import dev.yggdrasil.backend.infrastructure.security.CachedApiKeyEntry;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages mandator-scoped runtime API keys (creation, listing, revocation, and low-latency
 * L1-cached authentication with asynchronous {@code lastUsedAt} tracking).
 */
@Service
public class ApiKeyService {

    private static final Duration TOUCH_THROTTLE = Duration.ofSeconds(60);

    private final MandatorApiKeyStore apiKeyStore;
    private final MandatorService mandatorService;
    private final Duration cacheTimeToLive;

    private final ConcurrentHashMap<String, CachedApiKeyEntry> activeKeyCache = new ConcurrentHashMap<>();

    public ApiKeyService(
        MandatorApiKeyStore apiKeyStore,
        MandatorService mandatorService,
        YggdrasilProperties properties
    ) {
        this.apiKeyStore = apiKeyStore;
        this.mandatorService = mandatorService;
        this.cacheTimeToLive = Duration.ofSeconds(properties.performance().apiKeyCacheTimeToLiveSeconds());
    }

    public CreatedApiKeyResponse create(String mandatorId, String name, Instant expiresAt, String createdBy) {
        mandatorService.requireExists(mandatorId);
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("API key name must not be blank");
        }
        String rawKey = ApiKeyHasher.generateRawKey();
        String hash = ApiKeyHasher.sha256Hex(rawKey);
        String prefix = ApiKeyHasher.prefixOf(rawKey);
        Instant now = Instant.now();
        String actor = (createdBy == null || createdBy.isBlank()) ? "system" : createdBy;

        MandatorApiKey model = new MandatorApiKey(
            UUID.randomUUID().toString(),
            mandatorId,
            name.trim(),
            prefix,
            hash,
            true,
            actor,
            now,
            expiresAt,
            null
        );
        apiKeyStore.insert(model);
        activeKeyCache.put(hash, new CachedApiKeyEntry(model, now.plus(cacheTimeToLive), now));
        return new CreatedApiKeyResponse(toSummary(model), rawKey);
    }

    public List<ApiKeySummaryResponse> listByMandator(String mandatorId) {
        mandatorService.requireExists(mandatorId);
        return apiKeyStore.findByMandator(mandatorId).stream()
            .map(this::toSummary)
            .toList();
    }

    public void revoke(String mandatorId, String keyId) {
        mandatorService.requireExists(mandatorId);
        if (!apiKeyStore.revoke(mandatorId, keyId)) {
            throw new ResourceNotFoundException("API key not found: " + keyId);
        }
        activeKeyCache.values().removeIf(entry ->
            entry.apiKey() != null
                && mandatorId.equals(entry.apiKey().mandatorId())
                && keyId.equals(entry.apiKey().id())
        );
    }

    public Optional<MandatorApiKey> authenticate(String rawApiKey) {
        if (rawApiKey == null || rawApiKey.isBlank()) {
            return Optional.empty();
        }
        String hash = ApiKeyHasher.sha256Hex(rawApiKey.trim());
        Instant now = Instant.now();

        CachedApiKeyEntry cached = activeKeyCache.get(hash);
        if (cached != null) {
            if (cached.isValidAt(now)) {
                touchLastUsedAsyncIfDue(hash, cached, now);
                return Optional.of(cached.apiKey());
            }
            activeKeyCache.remove(hash, cached);
        }

        Optional<MandatorApiKey> found = apiKeyStore.findActiveByHash(hash)
            .filter(key -> key.isUsableAt(now));
        found.ifPresent(key -> {
            activeKeyCache.put(hash, new CachedApiKeyEntry(key, now.plus(cacheTimeToLive), now));
            Thread.ofVirtual().name("yggdrasil-apikey-touch").start(() -> {
                try {
                    apiKeyStore.touchLastUsed(key.id(), now);
                } catch (Exception ignored) {
                }
            });
        });
        return found;
    }

    public int cachedActiveKeyCount() {
        return activeKeyCache.size();
    }

    private void touchLastUsedAsyncIfDue(String hash, CachedApiKeyEntry cached, Instant now) {
        if (cached.lastTouchedAt() != null && cached.lastTouchedAt().plus(TOUCH_THROTTLE).isAfter(now)) {
            return;
        }
        CachedApiKeyEntry refreshed = new CachedApiKeyEntry(cached.apiKey(), cached.expiresAtInCache(), now);
        if (activeKeyCache.replace(hash, cached, refreshed)) {
            String keyId = cached.apiKey().id();
            Thread.ofVirtual().name("yggdrasil-apikey-touch").start(() -> {
                try {
                    apiKeyStore.touchLastUsed(keyId, now);
                } catch (Exception ignored) {
                }
            });
        }
    }

    private ApiKeySummaryResponse toSummary(MandatorApiKey key) {
        return new ApiKeySummaryResponse(
            key.id(),
            key.mandatorId(),
            key.name(),
            key.keyPrefix(),
            key.active(),
            key.createdBy(),
            key.createdAt(),
            key.expiresAt(),
            key.lastUsedAt()
        );
    }
}
