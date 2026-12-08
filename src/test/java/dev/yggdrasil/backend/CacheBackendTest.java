package dev.yggdrasil.backend;

import dev.yggdrasil.backend.infrastructure.cache.CacheInvalidationEvent;
import dev.yggdrasil.backend.infrastructure.cache.CacheStatistics;
import dev.yggdrasil.backend.infrastructure.cache.MemoryCacheBackend;
import dev.yggdrasil.backend.infrastructure.cache.SqliteCacheBackend;
import dev.yggdrasil.backend.infrastructure.configuration.CacheProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CacheBackendTest {

    @Test
    void sqliteCachePersistsAcrossReopenEnforcesTtlAndTracksStatistics(@TempDir Path tempDir) throws Exception {
        String cachePath = tempDir.resolve("test-cache.db").toString();

        SqliteCacheBackend firstInstance = new SqliteCacheBackend(cachePath, 3000);
        try {
            assertEquals(CacheProvider.SQLITE, firstInstance.provider());
            assertTrue(firstInstance.get("champions", "missing").isEmpty());

            firstInstance.put("champions", "pix::v1", "{\"id\":\"v1\"}", Duration.ofMinutes(5));
            firstInstance.put("champions", "short-lived", "{\"temp\":true}", Duration.ofMillis(40));
            firstInstance.put("reference_lists", "pix::bins", "[\"411111\"]", Duration.ofMinutes(5));

            assertEquals("{\"id\":\"v1\"}", firstInstance.get("champions", "pix::v1").orElseThrow());

            // Wait for short-lived entry TTL to expire
            Thread.sleep(70);
            assertTrue(firstInstance.get("champions", "short-lived").isEmpty());

            CacheStatistics stats = firstInstance.statistics();
            assertEquals(1L, stats.hits());
            assertEquals(2L, stats.misses());
            assertEquals(3L, stats.puts());
            assertEquals(2L, stats.entryCount());
        } finally {
            firstInstance.close();
        }

        // Reopen the same SQLite cache file -> persisted entries survive restart!
        SqliteCacheBackend reopened = new SqliteCacheBackend(cachePath, 3000);
        try {
            assertEquals("{\"id\":\"v1\"}", reopened.get("champions", "pix::v1").orElseThrow());
            assertEquals("[\"411111\"]", reopened.get("reference_lists", "pix::bins").orElseThrow());

            reopened.evictNamespace("champions");
            assertTrue(reopened.get("champions", "pix::v1").isEmpty());
            assertTrue(reopened.get("reference_lists", "pix::bins").isPresent());
        } finally {
            reopened.close();
        }
    }

    @Test
    void memoryCacheSupportsTtlEvictionAndInvalidationBroadcasts() throws Exception {
        MemoryCacheBackend cache = new MemoryCacheBackend();
        List<CacheInvalidationEvent> received = new ArrayList<>();
        cache.subscribeInvalidations(received::add);

        cache.put("champions", "cards::fraud", "{\"v\":1}", Duration.ofMillis(40));
        assertTrue(cache.get("champions", "cards::fraud").isPresent());

        cache.publishInvalidation("champions", "cards::fraud");
        assertEquals(1, received.size());
        assertEquals("champions", received.get(0).namespace());
        assertEquals("cards::fraud", received.get(0).key());

        Thread.sleep(70);
        assertEquals(1, cache.purgeExpired());
        assertTrue(cache.get("champions", "cards::fraud").isEmpty());
    }
}
