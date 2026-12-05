package com.trafficledger.vpn.vpn

import java.nio.charset.StandardCharsets

data class HttpRequestMetadata(
    val method: String,
    val host: String,
    val path: String,
    val fullUrl: String
)

object HttpHeaderParser {

    private val HTTP_METHODS = setOf("GET", "POST", "PUT", "DELETE", "HEAD", "OPTIONS", "PATCH")

    fun parseRequest(payload: ByteArray, offset: Int = 0, length: Int = payload.size - offset): HttpRequestMetadata? {
        if (length < 12 || offset + length > payload.size) return null

        val previewLen = minOf(length, 2048)
        val raw = String(payload, offset, previewLen, StandardCharsets.US_ASCII)
        val lines = raw.split("\r\n", "\n")
        if (lines.isEmpty()) return null

        val requestLineParts = lines[0].trim().split(' ')
        if (requestLineParts.size < 2) return null

        val method = requestLineParts[0].uppercase()
        if (method !in HTTP_METHODS) return null

        val rawPath = requestLineParts[1]
        var host = ""
        for (i in 1 until lines.size) {
            val line = lines[i]
            if (line.isBlank()) break
            if (line.startsWith("Host:", ignoreCase = true)) {
                host = line.substringAfter(':').trim().substringBefore(':')
                break
            }
        }

        if (host.isBlank() && rawPath.startsWith("http://", ignoreCase = true)) {
            host = rawPath.removePrefix("http://").substringBefore('/').substringBefore(':')
        }
        if (host.isBlank()) return null

        val fullUrl = if (rawPath.startsWith("http://", ignoreCase = true) ||
            rawPath.startsWith("https://", ignoreCase = true)
        ) {
            rawPath
        } else {
            val cleanPath = if (rawPath.startsWith("/")) rawPath else "/$rawPath"
            "http://$host$cleanPath"
        }

        return HttpRequestMetadata(
            method = method,
            host = host.lowercase(),
            path = rawPath,
            fullUrl = fullUrl
        )
    }
}
