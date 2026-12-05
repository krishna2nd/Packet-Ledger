package com.trafficledger.vpn.domain

import java.net.URI
import java.util.Locale

object BaseDomainExtractor {

    private val IPV4_REGEX = Regex("^(\\d{1,3}\\.){3}\\d{1,3}$")

    // Common multi-label public suffixes so e.g. static.bbc.co.uk collapses to bbc.co.uk
    private val MULTI_PART_PUBLIC_SUFFIXES = setOf(
        "co.uk", "org.uk", "ac.uk", "gov.uk", "net.uk",
        "com.au", "net.au", "org.au", "edu.au",
        "co.in", "net.in", "org.in", "firm.in", "gen.in", "ind.in",
        "co.jp", "ne.jp", "or.jp", "ac.jp",
        "com.br", "net.br", "org.br",
        "com.cn", "net.cn", "org.cn",
        "co.nz", "co.za", "com.mx", "com.sg", "com.tr", "com.hk"
    )

    fun extractFromUrlOrHost(rawInput: String): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return ""

        val host = extractHost(trimmed)
        if (host.isEmpty()) return ""
        return extractBaseDomain(host)
    }

    fun extractHost(rawInput: String): String {
        val candidate = rawInput.trim().lowercase(Locale.US)
        if (candidate.isEmpty()) return ""

        val parsedHost = if (candidate.contains("://")) {
            runCatching { URI(candidate).host }.getOrNull().orEmpty()
        } else {
            candidate
                .substringBefore('/')
                .substringBefore('?')
                .substringBefore('#')
                .substringBefore(':')
        }

        return parsedHost.trimEnd('.')
    }

    fun extractBaseDomain(hostname: String): String {
        val clean = extractHost(hostname)
        if (clean.isEmpty()) return ""
        if (IPV4_REGEX.matches(clean) || clean.contains(':')) {
            return clean
        }

        val labels = clean.split('.').filter { it.isNotEmpty() }
        if (labels.size <= 2) return labels.joinToString(".")

        val lastTwo = "${labels[labels.size - 2]}.${labels[labels.size - 1]}"
        return if (lastTwo in MULTI_PART_PUBLIC_SUFFIXES && labels.size >= 3) {
            "${labels[labels.size - 3]}.$lastTwo"
        } else {
            lastTwo
        }
    }

    fun floorToHourMillis(timestampMillis: Long): Long {
        val hourMillis = 3_600_000L
        return (timestampMillis / hourMillis) * hourMillis
    }
}
