package com.v2ray.ang.colitu.app

import com.v2ray.ang.colitu.api.ColituPassiveCall
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The VPN process dying unnoticed, its restart by Android, and its calls to the panel. */
class ColituTunnelLossTest {
    @Test
    fun aDeadTunnelIsNoticedWithinSixSeconds() {
        val alive = ColituTunnelAlive()
        assertEquals(6, (1..20).first { alive.gone(connected = true) { false } })
    }

    @Test
    fun androidsReportShortensItToTwoSeconds() {
        val alive = ColituTunnelAlive()
        assertFalse(alive.gone(connected = true) { true })
        alive.lost()
        assertEquals(2, (1..20).first { alive.gone(connected = true) { false } })
        // The interface was only replaced: back to asking rarely.
        alive.lost()
        assertFalse(alive.gone(connected = true) { true })
        assertFalse(alive.gone(connected = true) { error("not asked") })
    }

    @Test
    fun aRebuiltInterfaceIsNoLoss_andAndroidIsAskedOnlyWhileConnected() {
        val alive = ColituTunnelAlive()
        val answers = ArrayDeque(listOf(true, false, true, false, true))
        assertFalse((1..15).any { alive.gone(connected = true) { answers.removeFirst() } })
        assertTrue(answers.isEmpty())
        repeat(10) { assertFalse(alive.gone(connected = false) { error("not asked") }) }
        // One miss before a disconnect says nothing about the next connection.
        repeat(3) { alive.gone(connected = true) { false } }
        alive.gone(connected = false) { false }
        assertFalse((1..3).any { alive.gone(connected = true) { false } })
    }

    @Test
    fun aRestartTakesTheProfileBeingStarted_theTileOnlyAVerifiedOne() {
        val stored = setOf("new")
        fun choose(starting: String?, until: Long = 100) = ColituQuickStart.choose(until, now = 50, verified = "old", starting = starting) { it in stored }
        assertEquals("new", choose("new"))
        assertNull("the import deleted the verified one; the tile opens the app", choose(null))
        assertNull("the panel's grace is over", choose("new", until = 50))
        assertEquals("old", ColituQuickStart.choose(100, 50, "old", "gone") { it == "old" })
    }

    @Test
    fun aRefusedTokenIsNotSentAgain_aNewOneIs() {
        val refused = ColituPassiveCall.RefusedToken()
        assertTrue(refused.mayUse("a"))
        refused.answered("a", 500)
        assertTrue(refused.mayUse("a"))
        refused.answered("a", 401)
        assertFalse(refused.mayUse("a"))
        assertTrue(refused.mayUse("b"))
        refused.answered("b", 200)
        assertTrue(refused.mayUse("b"))
    }
}
