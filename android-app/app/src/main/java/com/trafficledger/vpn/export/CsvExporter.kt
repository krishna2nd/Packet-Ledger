package com.trafficledger.vpn.export

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.trafficledger.vpn.data.ReportGranularity
import com.trafficledger.vpn.data.db.TrafficAccessEntity
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object CsvExporter {

    private val ISO_FORMATTER: DateTimeFormatter = DateTimeFormatter.ISO_OFFSET_DATE_TIME
        .withZone(ZoneId.systemDefault())

    const val CSV_HEADER =
        "bucket_start_iso,granularity,source_app_name,source_package,base_domain,sample_url,destination_ip,hit_count,last_seen_iso"

    fun serializeToCsv(
        records: List<TrafficAccessEntity>,
        granularity: ReportGranularity
    ): String {
        val sb = StringBuilder(records.size * 128 + 128)
        sb.appendLine(CSV_HEADER)
        for (record in records) {
            val bucketIso = ISO_FORMATTER.format(Instant.ofEpochMilli(record.hourBucketMillis))
            val lastSeenIso = ISO_FORMATTER.format(Instant.ofEpochMilli(record.lastSeenMillis))
            sb.append(escapeCsv(bucketIso)).append(',')
            sb.append(escapeCsv(granularity.label)).append(',')
            sb.append(escapeCsv(record.sourceAppName)).append(',')
            sb.append(escapeCsv(record.sourcePackage)).append(',')
            sb.append(escapeCsv(record.baseDomain)).append(',')
            sb.append(escapeCsv(record.sampleUrl)).append(',')
            sb.append(escapeCsv(record.destinationIp)).append(',')
            sb.append(record.hitCount).append(',')
            sb.appendLine(escapeCsv(lastSeenIso))
        }
        return sb.toString()
    }

    fun writeCsvToUri(
        context: Context,
        uri: Uri,
        records: List<TrafficAccessEntity>,
        granularity: ReportGranularity
    ) {
        val csvContent = serializeToCsv(records, granularity)
        context.contentResolver.openOutputStream(uri)?.use { stream ->
            stream.write(csvContent.toByteArray(Charsets.UTF_8))
            stream.flush()
        } ?: error("Unable to open output stream for $uri")
    }

    fun createShareableCsvUri(
        context: Context,
        records: List<TrafficAccessEntity>,
        granularity: ReportGranularity
    ): Uri {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val fileName = "traffic_ledger_${granularity.name.lowercase()}_${System.currentTimeMillis()}.csv"
        val outFile = File(exportDir, fileName)
        outFile.writeText(serializeToCsv(records, granularity), Charsets.UTF_8)
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            outFile
        )
    }

    fun escapeCsv(value: String): String {
        val needsQuotes = value.contains(',') || value.contains('"') ||
            value.contains('\n') || value.contains('\r')
        if (!needsQuotes) return value
        return "\"${value.replace("\"", "\"\"")}\""
    }
}
