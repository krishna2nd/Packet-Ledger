package com.trafficledger.vpn.data

import android.content.Context
import com.trafficledger.vpn.cache.DomainHitCache
import com.trafficledger.vpn.data.db.AppTargetDetail
import com.trafficledger.vpn.data.db.AppTrafficSummary
import com.trafficledger.vpn.data.db.DomainTrafficSummary
import com.trafficledger.vpn.data.db.IpTrafficSummary
import com.trafficledger.vpn.data.db.TimeBucketPoint
import com.trafficledger.vpn.data.db.TrafficAccessEntity
import com.trafficledger.vpn.data.db.TrafficDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class ReportGranularity(
    val label: String,
    val windowMillis: Long,
    val sqliteBucketFormat: String
) {
    HOURLY("Hourly", 24L * 60L * 60L * 1000L, "%Y-%m-%d %H:00"),
    DAILY("Daily", 30L * 24L * 60L * 60L * 1000L, "%Y-%m-%d"),
    WEEKLY("Weekly", 12L * 7L * 24L * 60L * 60L * 1000L, "%Y-W%W"),
    MONTHLY("Monthly", 365L * 24L * 60L * 60L * 1000L, "%Y-%m")
}

enum class RetentionPolicy(val label: String, val retentionMillis: Long) {
    HOURS_24("Older than 24 hours", 24L * 60L * 60L * 1000L),
    DAYS_7("Older than 7 days", 7L * 24L * 60L * 60L * 1000L),
    DAYS_30("Older than 30 days", 30L * 24L * 60L * 60L * 1000L),
    DAYS_90("Older than 90 days", 90L * 24L * 60L * 60L * 1000L)
}

data class CleanupResult(
    val deletedRows: Int,
    val sizeBeforeBytes: Long,
    val sizeAfterBytes: Long
)

class TrafficRepository(
    private val context: Context,
    private val database: TrafficDatabase,
    val hitCache: DomainHitCache
) {
    private val dao = database.trafficAccessDao()
    private val flushMutex = Mutex()

    suspend fun flushCacheNow(): Int = withContext(Dispatchers.IO) {
        flushMutex.withLock {
            val dirty = hitCache.drainDirtyEntries()
            if (dirty.isEmpty()) return@withLock 0
            persistFlushedRecords(dirty)
            dirty.size
        }
    }

    suspend fun persistEvictedBatch(records: List<DomainHitCache.FlushedHitRecord>) {
        if (records.isEmpty()) return
        withContext(Dispatchers.IO) {
            flushMutex.withLock {
                persistFlushedRecords(records)
            }
        }
    }

    private suspend fun persistFlushedRecords(records: List<DomainHitCache.FlushedHitRecord>) {
        val entities = records.map { item ->
            TrafficAccessEntity(
                hourBucketMillis = item.hourBucketMillis,
                sourcePackage = item.sourcePackage,
                sourceAppName = item.sourceAppName,
                baseDomain = item.baseDomain,
                sampleUrl = item.sampleUrl,
                destinationIp = item.destinationIp,
                hitCount = item.hitCount,
                lastSeenMillis = item.lastSeenMillis
            )
        }
        dao.upsertBatch(entities)
    }

    fun observeAppSummaries(granularity: ReportGranularity): Flow<List<AppTrafficSummary>> {
        val since = System.currentTimeMillis() - granularity.windowMillis
        return dao.observeAppSummaries(since)
    }

    fun observeDomainSummaries(granularity: ReportGranularity): Flow<List<DomainTrafficSummary>> {
        val since = System.currentTimeMillis() - granularity.windowMillis
        return dao.observeDomainSummaries(since)
    }

    fun observeIpSummaries(granularity: ReportGranularity): Flow<List<IpTrafficSummary>> {
        val since = System.currentTimeMillis() - granularity.windowMillis
        return dao.observeIpSummaries(since)
    }

    fun observeAppDetails(
        sourcePackage: String,
        granularity: ReportGranularity
    ): Flow<List<AppTargetDetail>> {
        val since = System.currentTimeMillis() - granularity.windowMillis
        return dao.observeAppDetails(sourcePackage, since)
    }

    fun observeTimeBuckets(granularity: ReportGranularity): Flow<List<TimeBucketPoint>> {
        val since = System.currentTimeMillis() - granularity.windowMillis
        return dao.observeTimeBuckets(since, granularity.sqliteBucketFormat)
    }

    fun observeDatabaseRowCount(): Flow<Int> = dao.observeRowCount()

    suspend fun getRecordsForExport(granularity: ReportGranularity): List<TrafficAccessEntity> =
        withContext(Dispatchers.IO) {
            flushCacheNow()
            val since = System.currentTimeMillis() - granularity.windowMillis
            dao.getRecordsSince(since)
        }

    suspend fun cleanupOlderThan(policy: RetentionPolicy): CleanupResult =
        withContext(Dispatchers.IO) {
            flushMutex.withLock {
                val before = getDatabaseFileSizeBytes()
                val cutoff = System.currentTimeMillis() - policy.retentionMillis
                val deleted = dao.deleteOlderThan(cutoff)
                database.reclaimSpace()
                val after = getDatabaseFileSizeBytes()
                CleanupResult(deletedRows = deleted, sizeBeforeBytes = before, sizeAfterBytes = after)
            }
        }

    suspend fun purgeAllData(): CleanupResult = withContext(Dispatchers.IO) {
        flushMutex.withLock {
            val before = getDatabaseFileSizeBytes()
            hitCache.clear()
            val deleted = dao.deleteAll()
            database.reclaimSpace()
            val after = getDatabaseFileSizeBytes()
            CleanupResult(deletedRows = deleted, sizeBeforeBytes = before, sizeAfterBytes = after)
        }
    }

    fun getDatabaseFileSizeBytes(): Long {
        val dbFile = context.getDatabasePath(TrafficDatabase.DATABASE_NAME)
        val walFile = context.getDatabasePath("${TrafficDatabase.DATABASE_NAME}-wal")
        val shmFile = context.getDatabasePath("${TrafficDatabase.DATABASE_NAME}-shm")
        return listOf(dbFile, walFile, shmFile)
            .filter { it.exists() }
            .sumOf { it.length() }
    }
}
