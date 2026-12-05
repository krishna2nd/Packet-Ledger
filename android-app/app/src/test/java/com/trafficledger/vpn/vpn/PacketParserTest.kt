package com.trafficledger.vpn.vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class PacketParserTest {

    @Test
    fun `builds and parses IPv4 UDP packet round-trip`() {
        val payload = byteArrayOf(0x01, 0x02, 0x03, 0x04)
        val raw = PacketParser.buildIpv4UdpPacket(
            sourceIp = "10.10.0.2",
            sourcePort = 51234,
            destinationIp = "1.1.1.1",
            destinationPort = 53,
            payload = payload
        )
        val parsed = PacketParser.parseIpv4(raw)
        assertNotNull(parsed)
        assertEquals("10.10.0.2", parsed!!.sourceIp)
        assertEquals("1.1.1.1", parsed.destinationIp)
        assertEquals(51234, parsed.sourcePort)
        assertEquals(53, parsed.destinationPort)
        assertEquals(4, parsed.payloadLength)
    }

    @Test
    fun `extracts HTTP host and full URL from plaintext request`() {
        val req = "GET /v2/feed?page=1 HTTP/1.1\r\nHost: news.example.org\r\nUser-Agent: Test\r\n\r\n"
            .toByteArray(Charsets.US_ASCII)
        val meta = HttpHeaderParser.parseRequest(req)
        assertNotNull(meta)
        assertEquals("news.example.org", meta!!.host)
        assertEquals("http://news.example.org/v2/feed?page=1", meta.fullUrl)
    }
}
