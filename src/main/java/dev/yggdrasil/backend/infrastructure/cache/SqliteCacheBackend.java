package dev.yggdrasil.backend.infrastructure.cache;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import dev.yggdrasil.backend.infrastructure.configuration.CacheProvider;
import dev.yggdrasil.backend.infrastructure.configuration.YggdrasilProperties;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Embedded SQLite-backed L2 {@link CacheBackend} (default when {@code yggdrasil.storage.cache=SQLITE}).
 * Uses a dedicated WAL-mode SQLite file tuned for fast cache reads/writes so it operates
 * independently regardless of whether the primary database is SQLite or MongoDB.
 */
@Component
@ConditionalOnProperty(prefix = "yggdrasil.storage", name = "cache", havingValue = "SQLITE", matchIfMissing = true)
public class SqliteCacheBackend implements CacheBackend {

    private final HikariDataSource dataSource;
    private final JdbcClient jdbcClient;

    private final AtomicLong hits = new AtomicLong();
    private final AtomicLong misses = new AtomicLong();
    private final AtomicLong puts = new AtomicLong();
    private final AtomicLong evictions = new AtomicLong();

    @Autowired
    public SqliteCacheBackend(YggdrasilProperties properties) {
        this(properties.cache().sqlite().path(), properties.cache().sqlite().busyTimeoutMillis());
    }

    public SqliteCacheBackend(String cacheFilePath, int busyTimeoutMillis) {
        if (!":memory:".equals(cacheFilePath) && !cacheFilePath.startsWith("file:")) {
            ensureParentDirectoryExists(Path.of(cacheFilePath));
        }

        String jdbcUrl;
        if (":memory:".equals(cacheFilePath)) {
            jdbcUrl = "jdbc:sqlite::memory:";
        } else {
            String separator = cacheFilePath.contains("?") ? "&" : "?";
            jdbcUrl = "jdbc:sqlite:" + cacheFilePath
                + separator + "journal_mode=WAL"
                + "&synchronous=OFF"
                + "&busy_timeout=" + busyTimeoutMillis
                + "&temp_store=MEMORY";
        }

        HikariConfig config = new HikariConfig();
        config.setPoolName("yggdrasil-sqlite-cache");
        config.setDriverClassName("org.sqlite.JDBC");
        config.setJdbcUrl(jdbcUrl);
        config.setMaximumPoolSize(4);
        config.setMinimumIdle(1);

        this.dataSource = new HikariDataSource(config);
        this.jdbcClient = JdbcClient.create(this.dataSource);
        initializeSchema();
    }

    private void initializeSchema() {
        jdbcClient.sql("""
                CREATE TABLE IF NOT EXISTS cache_entries (
                    cache_key TEXT PRIMARY KEY,
                    namespace TEXT NOT NULL,
                    value_json TEXT NOT NULL,
                    expires_at_epoch_ms INTEGER,
                    updated_at_epoch_ms INTEGER NOT NULL
                )
                """).update();

        jdbcClient.sql("""
                CREATE INDEX IF NOT EXISTS idx_cache_entries_ns_exp
                    ON cache_entries (namespace, expires_at_epoch_ms)
                """).update();
    }

    @Override
    public CacheProvider provider() {
        return CacheProvider.SQLITE;
    }

    @Override
    public Optional<String> get(String namespace, String key) {
        String fullKey = compositeKey(namespace, key);
        long nowMs = System.currentTimeMillis();

        Optional<SqliteCachedRow> rowOpt = jdbcClient.sql("""
                SELECT value_json, expires_at_epoch_ms
                FROM cache_entries
                WHERE cache_key = :cacheKey
                """)
            .param("cacheKey", fullKey)
            .query((rs, rowNum) -> {
                long exp = rs.getLong("expires_at_epoch_ms");
                Long expiresAt = rs.wasNull() ? null : exp;
                return new SqliteCachedRow(rs.getString("value_json"), expiresAt);
            })
            .optional();

        if (rowOpt.isEmpty()) {
            misses.incrementAndGet();
            return Optional.empty();
        }

        SqliteCachedRow row = rowOpt.get();
        if (row.isExpired(nowMs)) {
            evict(namespace, key);
            misses.incrementAndGet();
            return Optional.empty();
        }

        hits.incrementAndGet();
        return Optional.ofNullable(row.valueJson());
    }

    @Override
    public void put(String namespace, String key, String value, Duration timeToLive) {
        String fullKey = compositeKey(namespace, key);
        long nowMs = System.currentTimeMillis();
        Long expiresAt = (timeToLive != null && !timeToLive.isZero() && !timeToLive.isNegative())
            ? nowMs + timeToLive.toMillis()
            : null;

        jdbcClient.sql("""
                INSERT INTO cache_entries (cache_key, namespace, value_json, expires_at_epoch_ms, updated_at_epoch_ms)
                VALUES (:cacheKey, :namespace, :valueJson, :expiresAt, :nowMs)
                ON CONFLICT(cache_key) DO UPDATE SET
                    value_json = excluded.value_json,
                    expires_at_epoch_ms = excluded.expires_at_epoch_ms,
                    updated_at_epoch_ms = excluded.updated_at_epoch_ms
                """)
            .param("cacheKey", fullKey)
            .param("namespace", namespace)
            .param("valueJson", value)
            .param("expiresAt", expiresAt)
            .param("nowMs", nowMs)
            .update();

        puts.incrementAndGet();
    }

    @Override
    public void evict(String namespace, String key) {
        int removed = jdbcClient.sql("DELETE FROM cache_entries WHERE cache_key = :cacheKey")
            .param("cacheKey", compositeKey(namespace, key))
            .update();
        if (removed > 0) {
            evictions.addAndGet(removed);
        }
    }

    @Override
    public void evictNamespace(String namespace) {
        int removed = jdbcClient.sql("DELETE FROM cache_entries WHERE namespace = :namespace")
            .param("namespace", namespace)
            .update();
        if (removed > 0) {
            evictions.addAndGet(removed);
        }
    }

    @Override
    public int purgeExpired() {
        long nowMs = System.currentTimeMillis();
        int removed = jdbcClient.sql("""
                DELETE FROM cache_entries
                WHERE expires_at_epoch_ms IS NOT NULL AND expires_at_epoch_ms <= :nowMs
                """)
            .param("nowMs", nowMs)
            .update();
        if (removed > 0) {
            evictions.addAndGet(removed);
        }
        return removed;
    }

    @Override
    public CacheStatistics statistics() {
        long nowMs = System.currentTimeMillis();
        Long activeCount = jdbcClient.sql("""
                SELECT COUNT(1) FROM cache_entries
                WHERE expires_at_epoch_ms IS NULL OR expires_at_epoch_ms > :nowMs
                """)
            .param("nowMs", nowMs)
            .query(Long.class)
            .single();
        return CacheStatistics.of(
            CacheProvider.SQLITE,
            hits.get(),
            misses.get(),
            puts.get(),
            evictions.get(),
            activeCount == null ? 0L : activeCount
        );
    }

    @PreDestroy
    public void close() {
        dataSource.close();
    }

    private String compositeKey(String namespace, String key) {
        return namespace + "::" + key;
    }

    private void ensureParentDirectoryExists(Path filePath) {
        Path parent = filePath.toAbsolutePath().getParent();
        if (parent != null && !Files.exists(parent)) {
            try {
                Files.createDirectories(parent);
            } catch (IOException e) {
                throw new IllegalStateException("Failed to create SQLite cache directory: " + parent, e);
            }
        }
    }
}
