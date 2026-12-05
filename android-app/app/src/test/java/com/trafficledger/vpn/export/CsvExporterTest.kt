package com.trafficledger.vpn.export

import com.trafficledger.vpn.data.ReportGranularity
import com.trafficledger.vpn.data.db.TrafficAccessEntity
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvExporterTest {

    @Test
    fun `escapes commas and quotes cleanly in RFC-4180 CSV`() {
        val records = listOf(
            TrafficAccessEntity(
                id = 1L,
                hourBucketMillis = 1_700_000_000_000L,
                sourcePackage = "com.example.app",
                sourceAppName = "Example, \"Pro\" App",
                baseDomain = "example.com",
                sampleUrl = "https://api.example.com/v1?a=1,2",
                destinationIp = "93.184.216.34",
                hitCount = 42L,
                lastSeenMillis = 1_700_000_120_000L
            )
        )
        val csv = CsvExporter.serializeToCsv(records, ReportGranularity.HOURLY)
        assertTrue(csv.startsWith(CsvExporter.CSV_HEADER))
        assertTrue(csv.contains("\"Example, \"\"Pro\"\" App\""))
        assertTrue(csv.contains("\"https://api.example.com/v1?a=1,2\""))
        assertTrue(csv.contains(",42,"))
    }
}
