package com.v2ray.ang.util

import android.content.Context
import android.content.Intent
import com.v2ray.ang.AppConfig
import java.io.Serializable

/**
 * Messages between the UI process and the VPN process. Both receivers are
 * registered with [Utils.receiverFlags] (not exported), so only this app can
 * deliver them.
 */
object MessageUtil {

    fun sendMsg2Service(ctx: Context, what: Int, content: Serializable) {
        sendMsg(ctx, AppConfig.BROADCAST_ACTION_SERVICE, what, content, urgent = false)
    }

    /**
     * Replies to the UI process go out as foreground broadcasts. Since Android 14
     * the system holds back normal broadcasts to a cached process (the UI while
     * the user is in another app) for up to two minutes. The connect and stall
     * checks wait 6-13 s for these replies, so a held-back start, verify or idle
     * answer looked like "engine not started" or a dead transport, and the app
     * reconnected for nothing. Only the once-a-second speed sample may wait.
     */
    fun sendMsg2UI(ctx: Context, what: Int, content: Serializable) {
        sendMsg(ctx, AppConfig.BROADCAST_ACTION_ACTIVITY, what, content, urgent = isUrgentForUi(what))
    }

    /** False only for [AppConfig.MSG_COLITU_TRAFFIC]: it must not wake a background app every second. */
    fun isUrgentForUi(what: Int): Boolean = what != AppConfig.MSG_COLITU_TRAFFIC

    private fun sendMsg(ctx: Context, action: String, what: Int, content: Serializable, urgent: Boolean) {
        try {
            val intent = Intent()
            intent.action = action
            intent.`package` = AppConfig.ANG_PACKAGE
            if (urgent) intent.addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            intent.putExtra("key", what)
            intent.putExtra("content", content)
            ctx.sendBroadcast(intent)
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to send message with action: $action", e)
        }
    }
}
