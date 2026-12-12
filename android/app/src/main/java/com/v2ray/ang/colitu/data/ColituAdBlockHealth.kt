package com.v2ray.ang.colitu.data

/** What one check changed: nothing, ad blocking paused, or ad blocking back. */
enum class ColituAdBlockChange { None, Paused, Resumed }

/**
 * Whether Colitu's ad-blocking DNS servers answer (Y20, same rules as the
 * Windows app). While ad blocking is on, a check every [CHECK_EVERY_MS];
 * [MISSES_TO_PAUSE] silent checks in a row pause it, so the next tunnel uses
 * normal DNS instead of a dead resolver that takes every name lookup down.
 * While paused, a recheck every [RECHECK_EVERY_MS]; the first answer brings
 * ad blocking back. Pure: the caller asks the servers and rebuilds the tunnel
 * on a change. Lives in the app's process only; a new process starts unpaused.
 */
class ColituAdBlockHealth {
    companion object {
        const val MISSES_TO_PAUSE = 3
        const val CHECK_EVERY_MS = 30_000L
        const val RECHECK_EVERY_MS = 10 * 60_000L

        /** After a silent check the next one comes sooner, so a dead resolver is paused within about half a minute. */
        const val RETRY_EVERY_MS = 10_000L
    }

    private var misses = 0
    private var lastCheckMs: Long? = null

    /** Ad blocking is paused: the tunnel gets normal DNS. */
    @Volatile
    var paused = false
        private set

    /** Silent checks in a row (while not paused). */
    val missCount: Int @Synchronized get() = misses

    /** Whether a check is due at [nowMs] (elapsedRealtime). */
    @Synchronized
    fun due(nowMs: Long): Boolean {
        val last = lastCheckMs ?: return true
        val wait = if (paused) RECHECK_EVERY_MS else if (misses > 0) RETRY_EVERY_MS else CHECK_EVERY_MS
        // A clock that went back counts as due.
        return nowMs < last || nowMs - last >= wait
    }

    /** Records one check: whether any server answered. */
    @Synchronized
    fun record(answered: Boolean, nowMs: Long): ColituAdBlockChange {
        lastCheckMs = nowMs
        if (answered) {
            misses = 0
            if (!paused) return ColituAdBlockChange.None
            paused = false
            return ColituAdBlockChange.Resumed
        }
        if (paused || ++misses < MISSES_TO_PAUSE) return ColituAdBlockChange.None
        misses = 0
        paused = true
        return ColituAdBlockChange.Paused
    }

    /** A new server list or the user's switch: start over, not paused. */
    @Synchronized
    fun reset() {
        misses = 0
        lastCheckMs = null
        paused = false
    }
}
