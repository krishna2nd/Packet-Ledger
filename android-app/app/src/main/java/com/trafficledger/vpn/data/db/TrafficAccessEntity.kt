package com.trafficledger.vpn.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "traffic_access",
    indices = [
        Index(
            value = ["hour_bucket_millis", "source_package", "base_domain", "destination_ip"],
            unique = true
        ),
        Index(value = ["hour_bucket_millis"]),
        Index(value = ["source_package"]),
        Index(value = ["base_domain"])
    ]
)
data class TrafficAccessEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,

    @ColumnInfo(name = "hour_bucket_millis")
    val hourBucketMillis: Long,

    @ColumnInfo(name = "source_package")
    val sourcePackage: String,

    @ColumnInfo(name = "source_app_name")
    val sourceAppName: String,

    @ColumnInfo(name = "base_domain")
    val baseDomain: String,

    @ColumnInfo(name = "sample_url")
    val sampleUrl: String,

    @ColumnInfo(name = "destination_ip")
    val destinationIp: String,

    @ColumnInfo(name = "hit_count")
    val hitCount: Long,

    @ColumnInfo(name = "last_seen_millis")
    val lastSeenMillis: Long
)
