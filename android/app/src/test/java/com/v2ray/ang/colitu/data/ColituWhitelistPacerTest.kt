package com.v2ray.ang.colitu.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ColituWhitelistPacerTest {
    @Test
    fun firstAttemptIsImmediateThenGapsGrowUntilConnected() {
        val p = ColituWhitelistPacer()
        assertEquals(0L, p.waitMs(1_000_000))
        p.attempted(1_000_000)
        assertEquals(30_000L, p.waitMs(1_000_000))
        assertEquals(10_000L, p.waitMs(1_020_000))
        p.attempted(1_030_000)
        assertEquals(60_000L, p.waitMs(1_030_000))
        p.attempted(1_090_000)
        assertEquals(120_000L, p.waitMs(1_090_000))
        p.connected()
        assertEquals(0L, p.waitMs(1_100_000))
    }

    @Test
    fun aLongQuietTimeStartsOver() {
        val p = ColituWhitelistPacer()
        p.attempted(0)
        p.attempted(30_000)
        p.attempted(1_000_000)
        assertEquals(30_000L, p.waitMs(1_000_000))
    }
}
