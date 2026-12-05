package com.trafficledger.vpn.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class BaseDomainExtractorTest {

    @Test
    fun `extracts base domain from deep subdomains and URLs`() {
        assertEquals("github.com", BaseDomainExtractor.extractFromUrlOrHost("https://api.telemetry.github.com/v1/events"))
        assertEquals("googleapis.com", BaseDomainExtractor.extractFromUrlOrHost("play.googleapis.com"))
        assertEquals("bbc.co.uk", BaseDomainExtractor.extractFromUrlOrHost("static.live.bbc.co.uk"))
        assertEquals("142.250.190.46", BaseDomainExtractor.extractFromUrlOrHost("142.250.190.46"))
    }
}
