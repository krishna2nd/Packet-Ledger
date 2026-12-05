package com.trafficledger.vpn.cache

import com.trafficledger.vpn.domain.BaseDomainExtractor

/**
 * Fixed-capacity (4,056 entries) thread-safe LRU lookup table for domain/IP hits.
 *
 * Repeated accesses by the same source app to the same base domain & destination IP
 * within the current hour bucket increment [pendingHits] directly in memory, avoiding
 * per-packet SQLite writes. Pending counts are only written to SQLite when:
 *  1. An entry is evicted because capacity (4,056) is exceeded,
 *  2. The periodic background flush drains dirty counters, or
 *  3. The VPN service stops / user triggers a manual flush.
 */
class DomainHitCache(
    private val maxCapacity: Int = MAX_CACHE_ENTRIES,
    private val onEvictDirty: (List<FlushedHitRecord>) -> Unit = {}
) {

    data class CacheKey(
        val hourBucketMillis: Long,
        val sourcePackage: String,
        val baseDomain: String,
        val destinationIp: String
    )

    data class CacheEntry(
        var sourceAppName: String,
        var sampleUrl: String,
        var pendingHits: Long,
        var totalObservedHits: Long,
        var lastSeenMillis: Long
    )

    data class FlushedHitRecord(
        val hourBucketMillis: Long,
        val sourcePackage: String,
        val sourceAppName: String,
        val baseDomain: String,
        val sampleUrl: String,
        val destinationIp: String,
        val hitCount: Long,
        val lastSeenMillis: Long
    )

    data class CacheMetrics(
        val capacity: Int,
        val currentSize: Int,
        val pendingFlushHits: Long,
        val cacheHits: Long,
        val cacheMisses: Long,
        val evictions: Long,
        val dbWritesAvoided: Long
    )

    private val lock = Any()

    // Access-order LinkedHashMap so hot domains stay cached while least-recently-used entries evict.
    private val map = object : LinkedHashMap<CacheKey, CacheEntry>(
        minOf(maxCapacity, 1024),
        0.75f,
        true
    ) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CacheKey, CacheEntry>?): Boolean {
            if (size <= maxCapacity || eldest == null) return false
            evictions++
            if (eldest.value.pendingHits > 0L) {
                pendingEvicted.add(toFlushedRecord(eldest.key, eldest.value))
            }
            return true
        }
    }

    private val pendingEvicted = mutableListOf<FlushedHitRecord>()
    private var cacheHits: Long = 0L
    private var cacheMisses: Long = 0L
    private var evictions: Long = 0L
    private var dbWritesAvoided: Long = 0L

    fun recordHit(
        sourcePackage: String,
        sourceAppName: String,
        rawDomainOrIp: String,
        sampleUrl: String,
        destinationIp: String,
        timestampMillis: Long = System.currentTimeMillis()
    ) {
        val baseDomain = BaseDomainExtractor.extractFromUrlOrHost(rawDomainOrIp)
            .ifEmpty { destinationIp }
        val hourBucket = BaseDomainExtractor.floorToHourMillis(timestampMillis)
        val normalizedUrl = sampleUrl.ifBlank { baseDomain }
        val key = CacheKey(
            hourBucketMillis = hourBucket,
            sourcePackage = sourcePackage,
            baseDomain = baseDomain,
            destinationIp = destinationIp
        )

        var evictedBatch: List<FlushedHitRecord> = emptyList()

        synchronized(lock) {
            val existing = map[key]
            if (existing != null) {
                cacheHits++
                dbWritesAvoided++
                existing.pendingHits += 1L
                existing.totalObservedHits += 1L
                existing.lastSeenMillis = maxOf(existing.lastSeenMillis, timestampMillis)
                if (normalizedUrl.length > existing.sampleUrl.length && normalizedUrl.contains("://")) {
                    existing.sampleUrl = normalizedUrl
                }
                if (existing.sourceAppName.isBlank() && sourceAppName.isNotBlank()) {
                    existing.sourceAppName = sourceAppName
                }
            } else {
                cacheMisses++
                map[key] = CacheEntry(
                    sourceAppName = sourceAppName.ifBlank { sourcePackage },
                    sampleUrl = normalizedUrl,
                    pendingHits = 1L,
                    totalObservedHits = 1L,
                    lastSeenMillis = timestampMillis
                )
                if (pendingEvicted.isNotEmpty()) {
                    evictedBatch = pendingEvicted.toList()
                    pendingEvicted.clear()
                }
            }
        }

        if (evictedBatch.isNotEmpty()) {
            onEvictDirty(evictedBatch)
        }
    }

    /**
     * Drains all pending hit counters for SQLite batch persistence while keeping
     * the warm 4,056-entry lookup keys in memory so subsequent hits stay cached.
     */
    fun drainDirtyEntries(): List<FlushedHitRecord> {
        synchronized(lock) {
            if (map.isEmpty()) return emptyList()
            val flushed = ArrayList<FlushedHitRecord>()
            for ((key, entry) in map) {
                if (entry.pendingHits > 0L) {
                    flushed.add(toFlushedRecord(key, entry))
                    entry.pendingHits = 0L
                }
            }
            return flushed
        }
    }

    /**
     * Non-destructive read of currently cached entries (useful for live cache inspector).
     */
    fun snapshotEntries(limit: Int = 200): List<FlushedHitRecord> {
        synchronized(lock) {
            return map.entries
                .asSequence()
                .map { (key, entry) ->
                    FlushedHitRecord(
                        hourBucketMillis = key.hourBucketMillis,
                        sourcePackage = key.sourcePackage,
                        sourceAppName = entry.sourceAppName,
                        baseDomain = key.baseDomain,
                        sampleUrl = entry.sampleUrl,
                        destinationIp = key.destinationIp,
                        hitCount = entry.totalObservedHits,
                        lastSeenMillis = entry.lastSeenMillis
                    )
                }
                .sortedByDescending { it.hitCount }
                .take(limit)
                .toList()
        }
    }

    fun getMetrics(): CacheMetrics {
        synchronized(lock) {
            var pendingSum = 0L
            for (entry in map.values) {
                pendingSum += entry.pendingHits
            }
            return CacheMetrics(
                capacity = maxCapacity,
                currentSize = map.size,
                pendingFlushHits = pendingSum,
                cacheHits = cacheHits,
                cacheMisses = cacheMisses,
                evictions = evictions,
                dbWritesAvoided = dbWritesAvoided
            )
        }
    }

    fun clear() {
        synchronized(lock) {
            map.clear()
            pendingEvicted.clear()
            cacheHits = 0L
            cacheMisses = 0L
            evictions = 0L
            dbWritesAvoided = 0L
        }
    }

    private fun toFlushedRecord(key: CacheKey, entry: CacheEntry): FlushedHitRecord {
        return FlushedHitRecord(
            hourBucketMillis = key.hourBucketMillis,
            sourcePackage = key.sourcePackage,
            sourceAppName = entry.sourceAppName,
            baseDomain = key.baseDomain,
            sampleUrl = entry.sampleUrl,
            destinationIp = key.destinationIp,
            hitCount = entry.pendingHits,
            lastSeenMillis = entry.lastSeenMillis
        )
    }

    companion object {
        const val MAX_CACHE_ENTRIES = 4056
    }
}
