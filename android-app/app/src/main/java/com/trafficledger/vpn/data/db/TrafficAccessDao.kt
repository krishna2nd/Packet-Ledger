package com.trafficledger.vpn.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

data class AppTrafficSummary(
    val sourcePackage: String,
    val sourceAppName: String,
    val totalHits: Long,
    val uniqueDomains: Int,
    val uniqueIps: Int,
    val lastSeenMillis: Long
)

data class DomainTrafficSummary(
    val baseDomain: String,
    val totalHits: Long,
    val appCount: Int,
    val sampleUrl: String,
    val lastSeenMillis: Long
)

data class IpTrafficSummary(
    val destinationIp: String,
    val baseDomain: String,
    val totalHits: Long,
    val appCount: Int,
    val lastSeenMillis: Long
)

data class AppTargetDetail(
    val baseDomain: String,
    val destinationIp: String,
    val sampleUrl: String,
    val totalHits: Long,
    val lastSeenMillis: Long
)

data class TimeBucketPoint(
    val bucketLabel: String,
    val totalHits: Long,
    val uniqueDomains: Int,
    val activeApps: Int
)

@Dao
interface TrafficAccessDao {

    @Query(
        """
        INSERT INTO traffic_access (
            hour_bucket_millis,
            source_package,
            source_app_name,
            base_domain,
            sample_url,
            destination_ip,
            hit_count,
            last_seen_millis
        ) VALUES (
            :hourBucketMillis,
            :sourcePackage,
            :sourceAppName,
            :baseDomain,
            :sampleUrl,
            :destinationIp,
            :hitCount,
            :lastSeenMillis
        )
        ON CONFLICT(hour_bucket_millis, source_package, base_domain, destination_ip)
        DO UPDATE SET
            hit_count = hit_count + excluded.hit_count,
            last_seen_millis = MAX(last_seen_millis, excluded.last_seen_millis),
            source_app_name = CASE
                WHEN LENGTH(excluded.source_app_name) > 0 THEN excluded.source_app_name
                ELSE source_app_name
            END,
            sample_url = CASE
                WHEN LENGTH(excluded.sample_url) > LENGTH(sample_url) THEN excluded.sample_url
                ELSE sample_url
            END
        """
    )
    suspend fun upsertRecord(
        hourBucketMillis: Long,
        sourcePackage: String,
        sourceAppName: String,
        baseDomain: String,
        sampleUrl: String,
        destinationIp: String,
        hitCount: Long,
        lastSeenMillis: Long
    )

    @Transaction
    suspend fun upsertBatch(records: List<TrafficAccessEntity>) {
        for (record in records) {
            upsertRecord(
                hourBucketMillis = record.hourBucketMillis,
                sourcePackage = record.sourcePackage,
                sourceAppName = record.sourceAppName,
                baseDomain = record.baseDomain,
                sampleUrl = record.sampleUrl,
                destinationIp = record.destinationIp,
                hitCount = record.hitCount,
                lastSeenMillis = record.lastSeenMillis
            )
        }
    }

    @Query(
        """
        SELECT
            source_package AS sourcePackage,
            MAX(source_app_name) AS sourceAppName,
            SUM(hit_count) AS totalHits,
            COUNT(DISTINCT base_domain) AS uniqueDomains,
            COUNT(DISTINCT destination_ip) AS uniqueIps,
            MAX(last_seen_millis) AS lastSeenMillis
        FROM traffic_access
        WHERE hour_bucket_millis >= :sinceMillis
        GROUP BY source_package
        ORDER BY totalHits DESC
        """
    )
    fun observeAppSummaries(sinceMillis: Long): Flow<List<AppTrafficSummary>>

    @Query(
        """
        SELECT
            base_domain AS baseDomain,
            SUM(hit_count) AS totalHits,
            COUNT(DISTINCT source_package) AS appCount,
            MAX(sample_url) AS sampleUrl,
            MAX(last_seen_millis) AS lastSeenMillis
        FROM traffic_access
        WHERE hour_bucket_millis >= :sinceMillis
        GROUP BY base_domain
        ORDER BY totalHits DESC
        """
    )
    fun observeDomainSummaries(sinceMillis: Long): Flow<List<DomainTrafficSummary>>

    @Query(
        """
        SELECT
            destination_ip AS destinationIp,
            MAX(base_domain) AS baseDomain,
            SUM(hit_count) AS totalHits,
            COUNT(DISTINCT source_package) AS appCount,
            MAX(last_seen_millis) AS lastSeenMillis
        FROM traffic_access
        WHERE hour_bucket_millis >= :sinceMillis
        GROUP BY destination_ip
        ORDER BY totalHits DESC
        """
    )
    fun observeIpSummaries(sinceMillis: Long): Flow<List<IpTrafficSummary>>

    @Query(
        """
        SELECT
            base_domain AS baseDomain,
            destination_ip AS destinationIp,
            MAX(sample_url) AS sampleUrl,
            SUM(hit_count) AS totalHits,
            MAX(last_seen_millis) AS lastSeenMillis
        FROM traffic_access
        WHERE source_package = :sourcePackage AND hour_bucket_millis >= :sinceMillis
        GROUP BY base_domain, destination_ip
        ORDER BY totalHits DESC
        """
    )
    fun observeAppDetails(sourcePackage: String, sinceMillis: Long): Flow<List<AppTargetDetail>>

    @Query(
        """
        SELECT
            strftime(:bucketFormat, hour_bucket_millis / 1000, 'unixepoch', 'localtime') AS bucketLabel,
            SUM(hit_count) AS totalHits,
            COUNT(DISTINCT base_domain) AS uniqueDomains,
            COUNT(DISTINCT source_package) AS activeApps
        FROM traffic_access
        WHERE hour_bucket_millis >= :sinceMillis
        GROUP BY bucketLabel
        ORDER BY MIN(hour_bucket_millis) ASC
        """
    )
    fun observeTimeBuckets(sinceMillis: Long, bucketFormat: String): Flow<List<TimeBucketPoint>>

    @Query("SELECT COUNT(*) FROM traffic_access")
    fun observeRowCount(): Flow<Int>

    @Query("SELECT * FROM traffic_access WHERE hour_bucket_millis >= :sinceMillis ORDER BY hour_bucket_millis DESC, hit_count DESC")
    suspend fun getRecordsSince(sinceMillis: Long): List<TrafficAccessEntity>

    @Query("DELETE FROM traffic_access WHERE hour_bucket_millis < :cutoffMillis")
    suspend fun deleteOlderThan(cutoffMillis: Long): Int

    @Query("DELETE FROM traffic_access")
    suspend fun deleteAll(): Int
}
