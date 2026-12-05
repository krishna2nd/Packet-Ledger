package com.trafficledger.vpn.vpn

import java.nio.charset.StandardCharsets

/**
 * Extracts Server Name Indication (SNI) hostname from an unencrypted TLS ClientHello packet
 * without terminating TLS or installing any root certificates.
 */
object TlsSniParser {

    fun extractSni(payload: ByteArray, offset: Int = 0, length: Int = payload.size - offset): String? {
        if (length < 43 || offset + length > payload.size) return null
        val end = offset + length

        // TLS Record Header: ContentType=0x16 (Handshake)
        if ((payload[offset].toInt() and 0xFF) != 0x16) return null
        // Handshake Type=0x01 (ClientHello) at offset + 5
        if ((payload[offset + 5].toInt() and 0xFF) != 0x01) return null

        var pos = offset + 5 + 4 // Skip handshake type(1) + length(3)
        if (pos + 34 > end) return null
        pos += 2 + 32 // ClientVersion(2) + Random(32)

        // Session ID
        if (pos + 1 > end) return null
        val sessionIdLen = payload[pos].toInt() and 0xFF
        pos += 1 + sessionIdLen
        if (pos + 2 > end) return null

        // Cipher Suites
        val cipherSuitesLen = ((payload[pos].toInt() and 0xFF) shl 8) or (payload[pos + 1].toInt() and 0xFF)
        pos += 2 + cipherSuitesLen
        if (pos + 1 > end) return null

        // Compression Methods
        val compressionLen = payload[pos].toInt() and 0xFF
        pos += 1 + compressionLen
        if (pos + 2 > end) return null

        // Extensions total length
        val extensionsLen = ((payload[pos].toInt() and 0xFF) shl 8) or (payload[pos + 1].toInt() and 0xFF)
        pos += 2
        val extensionsEnd = minOf(end, pos + extensionsLen)

        while (pos + 4 <= extensionsEnd) {
            val extType = ((payload[pos].toInt() and 0xFF) shl 8) or (payload[pos + 1].toInt() and 0xFF)
            val extLen = ((payload[pos + 2].toInt() and 0xFF) shl 8) or (payload[pos + 3].toInt() and 0xFF)
            pos += 4
            if (pos + extLen > extensionsEnd) break

            if (extType == 0x0000 && extLen >= 5) {
                // Server Name List length(2) + NameType(1) + HostName length(2)
                val nameType = payload[pos + 2].toInt() and 0xFF
                val hostLen = ((payload[pos + 3].toInt() and 0xFF) shl 8) or (payload[pos + 4].toInt() and 0xFF)
                if (nameType == 0x00 && pos + 5 + hostLen <= pos + extLen) {
                    return String(payload, pos + 5, hostLen, StandardCharsets.US_ASCII)
                        .trim()
                        .lowercase()
                }
            }
            pos += extLen
        }

        return null
    }
}
