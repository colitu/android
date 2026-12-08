package com.v2ray.ang.colitu.data

/**
 * Paces whitelist (relay) connects: after a failed attempt the next one waits 30 s, then 60 s, then
 * 120 s (counted from the previous attempt), so a phone never sends the entry a burst of new
 * connections; on whitelist networks the operator holds them for minutes after a burst (2026-12-06).
 */
class ColituWhitelistPacer(private val gapsMs: LongArray = GAPS_MS) {
    private var failedAttempts = 0
    private var lastAttemptAt = Long.MIN_VALUE / 2

    /** How long to wait at [nowMs] before the next attempt (0 = now). */
    @Synchronized
    fun waitMs(nowMs: Long): Long {
        val gap = gapsMs[failedAttempts.coerceAtMost(gapsMs.size - 1)]
        return (lastAttemptAt + gap - nowMs).coerceIn(0, gap)
    }

    /** An attempt starts at [nowMs]; until [connected] it counts as failed for the next one. */
    @Synchronized
    fun attempted(nowMs: Long) {
        if (nowMs - lastAttemptAt < gapsMs.last() * 2) failedAttempts++ else failedAttempts = 1
        lastAttemptAt = nowMs
    }

    @Synchronized
    fun connected() {
        failedAttempts = 0
    }

    companion object {
        val GAPS_MS = longArrayOf(0L, 30_000L, 60_000L, 120_000L)
    }
}
