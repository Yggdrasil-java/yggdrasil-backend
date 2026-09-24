package dev.yggdrasil.backend.infrastructure.configuration;

import dev.yggdrasil.backend.infrastructure.configuration.properties.AuditProperties;
import dev.yggdrasil.backend.infrastructure.configuration.properties.CacheProperties;
import dev.yggdrasil.backend.infrastructure.configuration.properties.DatabaseProperties;
import dev.yggdrasil.backend.infrastructure.configuration.properties.PerformanceProperties;
import dev.yggdrasil.backend.infrastructure.configuration.properties.ProfilingProperties;
import dev.yggdrasil.backend.infrastructure.configuration.properties.SecurityProperties;
import dev.yggdrasil.backend.infrastructure.configuration.properties.StorageProperties;
import dev.yggdrasil.backend.infrastructure.configuration.properties.WebProperties;
import dev.yggdrasil.backend.infrastructure.configuration.properties.WebhookProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Root externalized configuration properties for the Yggdrasil sidecar backend ({@code yggdrasil.*}),
 * delegating each configuration section to its own dedicated record under {@code configuration.properties}.
 */
@ConfigurationProperties(prefix = "yggdrasil")
public record YggdrasilProperties(
    StorageProperties storage,
    DatabaseProperties database,
    CacheProperties cache,
    ProfilingProperties profiling,
    AuditProperties audit,
    PerformanceProperties performance,
    WebhookProperties webhooks,
    SecurityProperties security,
    WebProperties web
) {
    public YggdrasilProperties {
        storage = storage == null ? StorageProperties.defaults() : storage;
        database = database == null ? DatabaseProperties.defaults() : database;
        cache = cache == null ? CacheProperties.defaults() : cache;
        profiling = profiling == null ? ProfilingProperties.defaults() : profiling;
        audit = audit == null ? AuditProperties.defaults() : audit;
        performance = performance == null ? PerformanceProperties.defaults() : performance;
        webhooks = webhooks == null ? WebhookProperties.defaults() : webhooks;
        security = security == null ? SecurityProperties.defaults() : security;
        web = web == null ? WebProperties.defaults() : web;
    }
}
