package com.v2ray.ang.colitu.app

import com.tencent.mmkv.MMKV

/**
 * The VPN service's answer to a start, written to the multi-process store next to
 * the broadcasts. Since Android 14 a broadcast to the UI process can be held back
 * while the user is in another app; the connect flow then saw no answer within
 * its 7 s and stopped with ENGINE_NOT_STARTED although the service had started
 * the core in half a second (2026-12-11, ticket 4c6a15d7, Xiaomi Android 17).
 * Times are SystemClock.elapsedRealtime(), the same clock in every process.
 */
object ColituStartAck {
    const val STORE_ID = "COLITU_SETTINGS"
    const val KEY_ALIVE_AT = "colitu_start_alive_at"
    const val KEY_OK_AT = "colitu_start_ok_at"
    const val KEY_FAILED_AT = "colitu_start_failed_at"
    const val KEY_FAILED_CODE = "colitu_start_failed_code"

    /** [alive]: the service took the command; [result]: "" started, a code when it failed, null no answer yet. */
    data class Seen(val alive: Boolean, val result: String?)

    /** What the stored answers say about the start that began at [since]; older answers belong to earlier starts. */
    fun read(aliveAt: Long, okAt: Long, failedAt: Long, failedCode: String?, since: Long): Seen {
        val ok = okAt >= since
        val failed = failedAt >= since
        val result = when {
            // Both after the start: the later one is the answer to this start.
            ok && failed -> if (okAt >= failedAt) "" else failedCode.orEmpty().ifBlank { "ENGINE_FAILED" }
            ok -> ""
            failed -> failedCode.orEmpty().ifBlank { "ENGINE_FAILED" }
            else -> null
        }
        return Seen(alive = aliveAt >= since || result != null, result = result)
    }

    fun read(store: MMKV, since: Long): Seen = read(
        store.decodeLong(KEY_ALIVE_AT, 0L),
        store.decodeLong(KEY_OK_AT, 0L),
        store.decodeLong(KEY_FAILED_AT, 0L),
        store.decodeString(KEY_FAILED_CODE),
        since,
    )

    private fun store(): MMKV? = runCatching { MMKV.mmkvWithID(STORE_ID, MMKV.MULTI_PROCESS_MODE) }.getOrNull()

    /** Service process: the start command arrived. */
    fun markAlive(now: Long) {
        store()?.encode(KEY_ALIVE_AT, now)
    }

    /** Service process: the core runs. */
    fun markStarted(now: Long) {
        store()?.encode(KEY_OK_AT, now)
    }

    /** Service process: the core did not start ([code] as in MSG_STATE_START_FAILURE). */
    fun markFailed(now: Long, code: String) {
        store()?.apply {
            encode(KEY_FAILED_CODE, code)
            encode(KEY_FAILED_AT, now)
        }
    }
}
