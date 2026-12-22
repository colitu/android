package com.v2ray.ang.colitu.app

/**
 * Asked every second while the app runs: whether the VPN interface is gone
 * although the app says connected. Android is asked every [EVERY] seconds and
 * every second after [lost]; only two misses in a row count, since a new
 * interface replaces the old one when the tunnel is rebuilt.
 */
internal class ColituTunnelAlive {
    private var ticks = 0
    private var misses = 0
    @Volatile private var hint = false

    /** Android reported that a VPN interface went away: do not wait for the next turn. */
    fun lost() {
        hint = true
    }

    fun gone(connected: Boolean, vpnUp: () -> Boolean): Boolean {
        if (!connected) {
            ticks = 0
            misses = 0
            hint = false
            return false
        }
        if (++ticks % EVERY != 0 && !hint) return false
        misses = if (vpnUp()) 0 else misses + 1
        if (misses == 0) hint = false
        if (misses < MISSES) return false
        misses = 0
        hint = false
        return true
    }

    companion object {
        const val EVERY = 3
        const val MISSES = 2
    }
}
