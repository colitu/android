package com.v2ray.ang.colitu.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ColituAdBlockHealthTest {
    @Test
    fun threeSilentChecksInARowPause() {
        val health = ColituAdBlockHealth()
        assertTrue(health.due(0))
        assertEquals(ColituAdBlockChange.None, health.record(false, 0))
        assertEquals(ColituAdBlockChange.None, health.record(false, 10_000))
        assertEquals(ColituAdBlockChange.Paused, health.record(false, 20_000))
        assertTrue(health.paused)
    }

    @Test
    fun anAnswerInBetweenStartsTheCountOver() {
        val health = ColituAdBlockHealth()
        health.record(false, 0)
        health.record(false, 10_000)
        assertEquals(ColituAdBlockChange.None, health.record(true, 20_000))
        assertEquals(0, health.missCount)
        health.record(false, 50_000)
        health.record(false, 60_000)
        assertFalse(health.paused)
    }

    @Test
    fun pacesChecksByState() {
        val health = ColituAdBlockHealth()
        health.record(true, 0)
        assertFalse(health.due(29_999))
        assertTrue(health.due(30_000))
        health.record(false, 30_000)
        // After a miss the next check comes sooner.
        assertTrue(health.due(40_000))
        health.record(false, 40_000)
        health.record(false, 50_000)
        assertTrue(health.paused)
        assertFalse(health.due(50_000 + 9 * 60_000))
        assertTrue(health.due(50_000 + 10 * 60_000))
    }

    @Test
    fun firstAnswerWhilePausedResumes() {
        val health = ColituAdBlockHealth()
        repeat(3) { health.record(false, it * 10_000L) }
        assertEquals(ColituAdBlockChange.None, health.record(false, 700_000))
        assertEquals(ColituAdBlockChange.Resumed, health.record(true, 1_400_000))
        assertFalse(health.paused)
    }

    @Test
    fun resetUnpausesAndMakesACheckDue() {
        val health = ColituAdBlockHealth()
        repeat(3) { health.record(false, it * 10_000L) }
        health.reset()
        assertFalse(health.paused)
        assertTrue(health.due(20_001))
        assertEquals(0, health.missCount)
    }

    @Test
    fun probeUrlCarriesTheQuestionAsBase64Url() {
        val url = ColituAdBlock.probeUrl("https://dns-a.example.test:3443/dns-query")
        assertTrue(url.startsWith("https://dns-a.example.test:3443/dns-query?dns="))
        val dns = url.substringAfter("dns=")
        assertFalse(dns.contains("=") || dns.contains("+") || dns.contains("/"))
        assertEquals(
            ColituAdBlock.PROBE_QUERY.toList(),
            java.util.Base64.getUrlDecoder().decode(dns).toList(),
        )
        assertTrue(ColituAdBlock.probeUrl("https://d.example.test/q?x=1").startsWith("https://d.example.test/q?x=1&dns="))
    }

    @Test
    fun onlyAReplyToTheProbeCounts() {
        val reply = ColituAdBlock.PROBE_QUERY.copyOf().also { it[2] = (it[2].toInt() or 0x80).toByte() }
        assertTrue(ColituAdBlock.isProbeAnswer(reply))
        // The question itself (no response bit), another id or an HTML page are not answers.
        assertFalse(ColituAdBlock.isProbeAnswer(ColituAdBlock.PROBE_QUERY))
        assertFalse(ColituAdBlock.isProbeAnswer(reply.copyOf().also { it[0] = 0x00 }))
        assertFalse(ColituAdBlock.isProbeAnswer("<html><body>login</body></html>".toByteArray()))
        assertFalse(ColituAdBlock.isProbeAnswer(ByteArray(4)))
    }
}
