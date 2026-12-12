package com.v2ray.ang.colitu.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-11 (ticket 4c6a15d7): a late broadcast must not hide a start the service made. */
class ColituStartAckTest {
    private val since = 10_000L

    @Test
    fun answersOfEarlierStartsAreIgnored() {
        val seen = ColituStartAck.read(aliveAt = 9_000, okAt = 9_500, failedAt = 0, failedCode = null, since = since)
        assertFalse(seen.alive)
        assertNull(seen.result)
    }

    @Test
    fun aliveWithoutResultIsStillWaiting() {
        val seen = ColituStartAck.read(aliveAt = 10_100, okAt = 9_500, failedAt = 0, failedCode = null, since = since)
        assertTrue(seen.alive)
        assertNull(seen.result)
    }

    @Test
    fun startedIsAnEmptyResult() {
        val seen = ColituStartAck.read(aliveAt = 10_100, okAt = 10_600, failedAt = 0, failedCode = null, since = since)
        assertTrue(seen.alive)
        assertEquals("", seen.result)
    }

    @Test
    fun failureCarriesItsCode() {
        val seen = ColituStartAck.read(aliveAt = 10_100, okAt = 0, failedAt = 10_400, failedCode = "TUN_FAILED", since = since)
        assertEquals("TUN_FAILED", seen.result)
        assertEquals("ENGINE_FAILED", ColituStartAck.read(0, 0, 10_400, "", since).result)
    }

    @Test
    fun theLaterAnswerWins() {
        assertEquals("", ColituStartAck.read(10_100, 10_900, 10_400, "X", since).result)
        assertEquals("X", ColituStartAck.read(10_100, 10_400, 10_900, "X", since).result)
    }

    @Test
    fun aResultMeansTheServiceAnswered() {
        assertTrue(ColituStartAck.read(aliveAt = 0, okAt = 10_600, failedAt = 0, failedCode = null, since = since).alive)
    }
}
