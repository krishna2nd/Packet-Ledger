package com.trafficledger.vpn.cache

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainHitCacheTest {

    @Test
    fun `cache defaults to 4056 entries and avoids repeated db writes`() {
        assertEquals(4056, DomainHitCache.MAX_CACHE_ENTRIES)

        val evictedBatches = mutableListOf<List<DomainHitCache.FlushedHitRecord>>()
        val cache = DomainHitCache(onEvictDirty = { evictedBatches.add(it) })

        val ts = 1_700_000_000_000L
        repeat(50) {
            cache.recordHit(
                sourcePackage = "com.example.browser",
                sourceAppName = "Browser",
                rawDomainOrIp = "https://cdn$it.example.com/asset.js",
                sampleUrl = "https://cdn$it.example.com/asset.js",
                destinationIp = "93.184.216.34",
                timestampMillis = ts
            )
        }

        // All 50 subdomains collapse into 1 base domain entry ("example.com") in the cache
        val metrics = cache.getMetrics()
        assertEquals(1, metrics.currentSize)
        assertEquals(49L, metrics.dbWritesAvoided)
        assertEquals(50L, metrics.pendingFlushHits)
        assertTrue(evictedBatches.isEmpty())
    }

    @Test
    fun `cache evicts least recently used entry when exceeding 4056 domains`() {
        val evicted = mutableListOf<DomainHitCache.FlushedHitRecord>()
        val cache = DomainHitCache(
            maxCapacity = DomainHitCache.MAX_CACHE_ENTRIES,
            onEvictDirty = { evicted.addAll(it) }
        )

        val ts = 1_700_000_000_000L
        for (i in 0 until 4057) {
            cache.recordHit(
                sourcePackage = "com.example.app",
                sourceAppName = "Example",
                rawDomainOrIp = "host$i.example$i.com",
                sampleUrl = "https://host$i.example$i.com",
                destinationIp = "1.1.1.1",
                timestampMillis = ts
            )
        }

        val metrics = cache.getMetrics()
        assertEquals(4056, metrics.currentSize)
        assertEquals(1L, metrics.evictions)
        assertEquals(1, evicted.size)
        assertEquals("example0.com", evicted.first().baseDomain)
    }

    @Test
    fun `drainDirtyEntries resets pending counts while keeping warm lookup keys`() {
        val cache = DomainHitCache()
        val ts = 1_700_000_000_000L

        cache.recordHit("com.app", "App", "api.example.com", "https://api.example.com", "1.2.3.4", ts)
        cache.recordHit("com.app", "App", "cdn.example.com", "https://cdn.example.com", "1.2.3.4", ts)

        val firstFlush = cache.drainDirtyEntries()
        assertEquals(1, firstFlush.size)
        assertEquals(2L, firstFlush.first().hitCount)
        assertEquals(0L, cache.getMetrics().pendingFlushHits)
        assertEquals(1, cache.getMetrics().currentSize)

        cache.recordHit("com.app", "App", "api.example.com", "https://api.example.com", "1.2.3.4", ts)
        val secondFlush = cache.drainDirtyEntries()
        assertEquals(1, secondFlush.size)
        assertEquals(1L, secondFlush.first().hitCount)
    }
}
