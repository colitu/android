package com.v2ray.ang

import com.v2ray.ang.util.MessageUtil
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2026-11-13 (RU user, Android 17): with the UI in the background, the start and
 * check replies were held back as normal broadcasts to a cached process, so the
 * app saw "engine not started" and dead transports while the tunnel worked.
 */
class MessageUtilTest {
    @Test
    fun startAndCheckRepliesAreUrgent() {
        listOf(
            AppConfig.MSG_COLITU_SERVICE_ALIVE,
            AppConfig.MSG_STATE_START_SUCCESS,
            AppConfig.MSG_STATE_START_FAILURE,
            AppConfig.MSG_STATE_STOP_SUCCESS,
            AppConfig.MSG_COLITU_VERIFY_RESULT,
            AppConfig.MSG_COLITU_IDLE_RESULT,
        ).forEach { assertTrue("message $it", MessageUtil.isUrgentForUi(it)) }
    }

    @Test
    fun speedSampleMayWait() {
        assertFalse(MessageUtil.isUrgentForUi(AppConfig.MSG_COLITU_TRAFFIC))
    }
}
