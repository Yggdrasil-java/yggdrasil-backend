package dev.yggdrasil.backend.api;

import dev.yggdrasil.backend.infrastructure.cache.CacheBackend;
import dev.yggdrasil.backend.infrastructure.configuration.YggdrasilProperties;
import dev.yggdrasil.backend.api.dto.PurgeExpiredResponse;
import dev.yggdrasil.backend.api.dto.StorageStatusResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/system")
public class SystemStorageController {

    private final YggdrasilProperties properties;
    private final CacheBackend cacheBackend;

    public SystemStorageController(YggdrasilProperties properties, CacheBackend cacheBackend) {
        this.properties = properties;
        this.cacheBackend = cacheBackend;
    }

    @GetMapping("/storage")
    public StorageStatusResponse storageStatus() {
        return new StorageStatusResponse(
            properties.storage().database(),
            properties.storage().cache(),
            cacheBackend.statistics()
        );
    }

    @PostMapping("/cache/purge-expired")
    public PurgeExpiredResponse purgeExpired() {
        int removed = cacheBackend.purgeExpired();
        return new PurgeExpiredResponse(cacheBackend.provider(), removed);
    }
}
