package com.trafficledger.vpn.vpn

import java.nio.charset.StandardCharsets

data class DnsAnswerMapping(
    val queriedDomain: String,
    val resolvedIps: List<String>
)

object DnsPacketParser {

    fun extractQueryDomain(payload: ByteArray, offset: Int = 0, length: Int = payload.size - offset): String? {
        if (length < 12 || offset + length > payload.size) return null
        val qdCount = ((payload[offset + 4].toInt() and 0xFF) shl 8) or
            (payload[offset + 5].toInt() and 0xFF)
        if (qdCount < 1) return null

        val nameResult = readDnsName(payload, offset, offset + length, offset + 12) ?: return null
        return nameResult.first.takeIf { it.isNotBlank() }
    }

    fun extractResponseMapping(
        payload: ByteArray,
        offset: Int = 0,
        length: Int = payload.size - offset
    ): DnsAnswerMapping? {
        if (length < 12 || offset + length > payload.size) return null
        val end = offset + length
        val flags = ((payload[offset + 2].toInt() and 0xFF) shl 8) or
            (payload[offset + 3].toInt() and 0xFF)
        val isResponse = (flags and 0x8000) != 0
        if (!isResponse) return null

        val qdCount = ((payload[offset + 4].toInt() and 0xFF) shl 8) or
            (payload[offset + 5].toInt() and 0xFF)
        val anCount = ((payload[offset + 6].toInt() and 0xFF) shl 8) or
            (payload[offset + 7].toInt() and 0xFF)
        if (qdCount < 1 || anCount < 1) return null

        var cursor = offset + 12
        var primaryDomain = ""

        for (i in 0 until qdCount) {
            val (name, nextOffset) = readDnsName(payload, offset, end, cursor) ?: return null
            if (i == 0) primaryDomain = name
            if (nextOffset + 4 > end) return null
            cursor = nextOffset + 4 // QTYPE (2) + QCLASS (2)
        }

        if (primaryDomain.isBlank()) return null

        val ips = mutableListOf<String>()
        for (i in 0 until anCount) {
            if (cursor >= end) break
            val (_, afterName) = readDnsName(payload, offset, end, cursor) ?: break
            if (afterName + 10 > end) break

            val rrType = ((payload[afterName].toInt() and 0xFF) shl 8) or
                (payload[afterName + 1].toInt() and 0xFF)
            val rdLength = ((payload[afterName + 8].toInt() and 0xFF) shl 8) or
                (payload[afterName + 9].toInt() and 0xFF)
            val rdataOffset = afterName + 10
            if (rdataOffset + rdLength > end) break

            if (rrType == 1 && rdLength == 4) {
                val ip = "${payload[rdataOffset].toInt() and 0xFF}." +
                    "${payload[rdataOffset + 1].toInt() and 0xFF}." +
                    "${payload[rdataOffset + 2].toInt() and 0xFF}." +
                    "${payload[rdataOffset + 3].toInt() and 0xFF}"
                ips.add(ip)
            }
            cursor = rdataOffset + rdLength
        }

        return if (ips.isEmpty()) null else DnsAnswerMapping(primaryDomain, ips)
    }

    private fun readDnsName(
        buf: ByteArray,
        dnsStart: Int,
        dnsEnd: Int,
        startPos: Int
    ): Pair<String, Int>? {
        val parts = mutableListOf<String>()
        var pos = startPos
        var jumped = false
        var nextCursor = startPos
        var guard = 0

        while (pos < dnsEnd && guard++ < 64) {
            val len = buf[pos].toInt() and 0xFF
            if (len == 0) {
                if (!jumped) nextCursor = pos + 1
                break
            }
            if ((len and 0xC0) == 0xC0) {
                if (pos + 1 >= dnsEnd) return null
                val ptr = ((len and 0x3F) shl 8) or (buf[pos + 1].toInt() and 0xFF)
                if (!jumped) nextCursor = pos + 2
                jumped = true
                pos = dnsStart + ptr
                if (pos < dnsStart || pos >= dnsEnd) return null
            } else {
                pos += 1
                if (pos + len > dnsEnd) return null
                val label = String(buf, pos, len, StandardCharsets.US_ASCII)
                parts.add(label)
                pos += len
                if (!jumped) nextCursor = pos
            }
        }

        return parts.joinToString(".") to nextCursor
    }
}
