package com.trafficledger.vpn.vpn

import java.net.InetAddress

data class ParsedIpPacket(
    val version: Int,
    val headerLength: Int,
    val protocol: Int,
    val totalLength: Int,
    val sourceIp: String,
    val destinationIp: String,
    val sourcePort: Int,
    val destinationPort: Int,
    val payloadOffset: Int,
    val payloadLength: Int,
    val tcpFlags: Int = 0,
    val tcpSequence: Long = 0L,
    val tcpAck: Long = 0L
) {
    val isTcp: Boolean get() = protocol == PROTOCOL_TCP
    val isUdp: Boolean get() = protocol == PROTOCOL_UDP

    val isTcpSyn: Boolean get() = (tcpFlags and TCP_FLAG_SYN) != 0
    val isTcpAck: Boolean get() = (tcpFlags and TCP_FLAG_ACK) != 0
    val isTcpFin: Boolean get() = (tcpFlags and TCP_FLAG_FIN) != 0
    val isTcpRst: Boolean get() = (tcpFlags and TCP_FLAG_RST) != 0

    companion object {
        const val PROTOCOL_TCP = 6
        const val PROTOCOL_UDP = 17

        const val TCP_FLAG_FIN = 0x01
        const val TCP_FLAG_SYN = 0x02
        const val TCP_FLAG_RST = 0x04
        const val TCP_FLAG_PSH = 0x08
        const val TCP_FLAG_ACK = 0x10
    }
}

object PacketParser {

    fun parseIpv4(packet: ByteArray, length: Int = packet.size): ParsedIpPacket? {
        if (length < 20 || packet.size < length) return null

        val versionAndIhl = packet[0].toInt() and 0xFF
        val version = versionAndIhl ushr 4
        if (version != 4) return null

        val ihlBytes = (versionAndIhl and 0x0F) * 4
        if (ihlBytes < 20 || length < ihlBytes) return null

        val totalLength = ((packet[2].toInt() and 0xFF) shl 8) or (packet[3].toInt() and 0xFF)
        val effectiveLength = minOf(length, totalLength)
        if (effectiveLength < ihlBytes) return null

        val protocol = packet[9].toInt() and 0xFF
        val srcIp = formatIpv4(packet, 12)
        val dstIp = formatIpv4(packet, 16)

        return when (protocol) {
            ParsedIpPacket.PROTOCOL_UDP -> {
                if (effectiveLength < ihlBytes + 8) return null
                val srcPort = readUInt16(packet, ihlBytes)
                val dstPort = readUInt16(packet, ihlBytes + 2)
                val udpLen = readUInt16(packet, ihlBytes + 4)
                val payloadOffset = ihlBytes + 8
                val payloadLen = maxOf(0, minOf(effectiveLength - payloadOffset, udpLen - 8))
                ParsedIpPacket(
                    version = 4,
                    headerLength = ihlBytes,
                    protocol = protocol,
                    totalLength = effectiveLength,
                    sourceIp = srcIp,
                    destinationIp = dstIp,
                    sourcePort = srcPort,
                    destinationPort = dstPort,
                    payloadOffset = payloadOffset,
                    payloadLength = payloadLen
                )
            }

            ParsedIpPacket.PROTOCOL_TCP -> {
                if (effectiveLength < ihlBytes + 20) return null
                val srcPort = readUInt16(packet, ihlBytes)
                val dstPort = readUInt16(packet, ihlBytes + 2)
                val seq = readUInt32(packet, ihlBytes + 4)
                val ack = readUInt32(packet, ihlBytes + 8)
                val dataOffsetBytes = ((packet[ihlBytes + 12].toInt() and 0xF0) ushr 4) * 4
                if (dataOffsetBytes < 20 || effectiveLength < ihlBytes + dataOffsetBytes) return null
                val flags = packet[ihlBytes + 13].toInt() and 0x3F
                val payloadOffset = ihlBytes + dataOffsetBytes
                val payloadLen = maxOf(0, effectiveLength - payloadOffset)
                ParsedIpPacket(
                    version = 4,
                    headerLength = ihlBytes,
                    protocol = protocol,
                    totalLength = effectiveLength,
                    sourceIp = srcIp,
                    destinationIp = dstIp,
                    sourcePort = srcPort,
                    destinationPort = dstPort,
                    payloadOffset = payloadOffset,
                    payloadLength = payloadLen,
                    tcpFlags = flags,
                    tcpSequence = seq,
                    tcpAck = ack
                )
            }

            else -> null
        }
    }

    fun buildIpv4UdpPacket(
        sourceIp: String,
        sourcePort: Int,
        destinationIp: String,
        destinationPort: Int,
        payload: ByteArray,
        payloadLength: Int = payload.size
    ): ByteArray {
        val totalLength = 20 + 8 + payloadLength
        val out = ByteArray(totalLength)

        out[0] = 0x45.toByte() // IPv4, IHL=5 (20 bytes)
        out[1] = 0x00
        writeUInt16(out, 2, totalLength)
        writeUInt16(out, 4, 0) // Identification
        writeUInt16(out, 6, 0x4000) // Don't fragment
        out[8] = 64 // TTL
        out[9] = ParsedIpPacket.PROTOCOL_UDP.toByte()

        val srcBytes = InetAddress.getByName(sourceIp).address
        val dstBytes = InetAddress.getByName(destinationIp).address
        System.arraycopy(srcBytes, 0, out, 12, 4)
        System.arraycopy(dstBytes, 0, out, 16, 4)

        val ipChecksum = computeChecksum(out, 0, 20)
        writeUInt16(out, 10, ipChecksum)

        // UDP header
        writeUInt16(out, 20, sourcePort)
        writeUInt16(out, 22, destinationPort)
        val udpLength = 8 + payloadLength
        writeUInt16(out, 24, udpLength)
        writeUInt16(out, 26, 0) // Checksum placeholder

        if (payloadLength > 0) {
            System.arraycopy(payload, 0, out, 28, payloadLength)
        }

        val udpChecksum = computeTransportChecksum(
            srcBytes, dstBytes, ParsedIpPacket.PROTOCOL_UDP, out, 20, udpLength
        )
        writeUInt16(out, 26, if (udpChecksum == 0) 0xFFFF else udpChecksum)
        return out
    }

    fun buildIpv4TcpPacket(
        sourceIp: String,
        sourcePort: Int,
        destinationIp: String,
        destinationPort: Int,
        sequence: Long,
        acknowledgement: Long,
        flags: Int,
        windowSize: Int = 65535,
        payload: ByteArray = ByteArray(0),
        payloadLength: Int = payload.size
    ): ByteArray {
        val tcpHeaderLen = 20
        val totalLength = 20 + tcpHeaderLen + payloadLength
        val out = ByteArray(totalLength)

        out[0] = 0x45.toByte()
        out[1] = 0x00
        writeUInt16(out, 2, totalLength)
        writeUInt16(out, 4, 0)
        writeUInt16(out, 6, 0x4000)
        out[8] = 64
        out[9] = ParsedIpPacket.PROTOCOL_TCP.toByte()

        val srcBytes = InetAddress.getByName(sourceIp).address
        val dstBytes = InetAddress.getByName(destinationIp).address
        System.arraycopy(srcBytes, 0, out, 12, 4)
        System.arraycopy(dstBytes, 0, out, 16, 4)

        val ipChecksum = computeChecksum(out, 0, 20)
        writeUInt16(out, 10, ipChecksum)

        // TCP header
        writeUInt16(out, 20, sourcePort)
        writeUInt16(out, 22, destinationPort)
        writeUInt32(out, 24, sequence)
        writeUInt32(out, 28, acknowledgement)
        out[32] = 0x50.toByte() // Data offset = 5 (20 bytes)
        out[33] = (flags and 0x3F).toByte()
        writeUInt16(out, 34, windowSize)
        writeUInt16(out, 36, 0) // Checksum placeholder
        writeUInt16(out, 38, 0) // Urgent pointer

        if (payloadLength > 0) {
            System.arraycopy(payload, 0, out, 40, payloadLength)
        }

        val tcpChecksum = computeTransportChecksum(
            srcBytes, dstBytes, ParsedIpPacket.PROTOCOL_TCP, out, 20, tcpHeaderLen + payloadLength
        )
        writeUInt16(out, 36, tcpChecksum)
        return out
    }

    fun computeChecksum(buf: ByteArray, offset: Int, length: Int): Int {
        var sum = 0L
        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            val word = ((buf[i].toInt() and 0xFF) shl 8) or (buf[i + 1].toInt() and 0xFF)
            sum += word
            i += 2
        }
        if (i < end) {
            sum += (buf[i].toInt() and 0xFF) shl 8
        }
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFFL) + (sum ushr 16)
        }
        return (sum.inv() and 0xFFFFL).toInt()
    }

    private fun computeTransportChecksum(
        srcIp: ByteArray,
        dstIp: ByteArray,
        protocol: Int,
        segment: ByteArray,
        offset: Int,
        length: Int
    ): Int {
        var sum = 0L
        for (i in 0 until 4 step 2) {
            sum += ((srcIp[i].toInt() and 0xFF) shl 8) or (srcIp[i + 1].toInt() and 0xFF)
            sum += ((dstIp[i].toInt() and 0xFF) shl 8) or (dstIp[i + 1].toInt() and 0xFF)
        }
        sum += protocol.toLong()
        sum += length.toLong()

        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            sum += ((segment[i].toInt() and 0xFF) shl 8) or (segment[i + 1].toInt() and 0xFF)
            i += 2
        }
        if (i < end) {
            sum += (segment[i].toInt() and 0xFF) shl 8
        }
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFFL) + (sum ushr 16)
        }
        return (sum.inv() and 0xFFFFL).toInt()
    }

    private fun formatIpv4(buf: ByteArray, offset: Int): String {
        return "${buf[offset].toInt() and 0xFF}.${buf[offset + 1].toInt() and 0xFF}." +
            "${buf[offset + 2].toInt() and 0xFF}.${buf[offset + 3].toInt() and 0xFF}"
    }

    private fun readUInt16(buf: ByteArray, offset: Int): Int {
        return ((buf[offset].toInt() and 0xFF) shl 8) or (buf[offset + 1].toInt() and 0xFF)
    }

    private fun readUInt32(buf: ByteArray, offset: Int): Long {
        return ((buf[offset].toLong() and 0xFF) shl 24) or
            ((buf[offset + 1].toLong() and 0xFF) shl 16) or
            ((buf[offset + 2].toLong() and 0xFF) shl 8) or
            (buf[offset + 3].toLong() and 0xFF)
    }

    private fun writeUInt16(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 1] = (value and 0xFF).toByte()
    }

    private fun writeUInt32(buf: ByteArray, offset: Int, value: Long) {
        buf[offset] = ((value ushr 24) and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 16) and 0xFF).toByte()
        buf[offset + 2] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 3] = (value and 0xFF).toByte()
    }
}
