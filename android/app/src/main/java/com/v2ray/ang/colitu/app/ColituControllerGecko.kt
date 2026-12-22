package com.v2ray.ang.colitu.app

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.PowerManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tencent.mmkv.MMKV
import com.v2ray.ang.AppConfig
import com.v2ray.ang.colitu.api.ColituAuthEvents
import com.v2ray.ang.colitu.api.ColituClock
import com.v2ray.ang.colitu.api.ColituLocalProxy
import com.v2ray.ang.colitu.api.ColituTokenManager
import com.v2ray.ang.colitu.app.ColituController.Companion.GECKO_FAILED
import com.v2ray.ang.colitu.app.ColituController.Companion.GECKO_WATCH_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.KEY_CONNECTED_SERVER
import com.v2ray.ang.colitu.app.ColituController.Companion.KEY_LAST_TRANSPORT
import com.v2ray.ang.colitu.app.ColituController.Companion.TEARDOWN_SETTLE_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.VERIFY_TIMEOUT_MS
import com.v2ray.ang.colitu.app.ColituController.VerifyPath
import com.v2ray.ang.colitu.data.ClientBootstrapPolicy
import com.v2ray.ang.colitu.data.ColituAcEvents
import com.v2ray.ang.colitu.data.ColituAcModel
import com.v2ray.ang.colitu.data.ColituAdBlock
import com.v2ray.ang.colitu.data.ColituAdBlockChange
import com.v2ray.ang.colitu.data.ColituAdBlockHealth
import com.v2ray.ang.colitu.data.ColituConnectMemory
import com.v2ray.ang.colitu.data.ColituDeviceOutlook
import com.v2ray.ang.colitu.data.ColituDevicePause
import com.v2ray.ang.colitu.data.ColituEngine
import com.v2ray.ang.colitu.data.ColituEngineJournal
import com.v2ray.ang.colitu.data.ColituEngineJournalStore
import com.v2ray.ang.colitu.data.ColituFeatures
import com.v2ray.ang.colitu.data.ColituFingerprint
import com.v2ray.ang.colitu.data.ColituFlapGuard
import com.v2ray.ang.colitu.data.ColituGeckoOffer
import com.v2ray.ang.colitu.data.ColituGeckoRules
import com.v2ray.ang.colitu.data.ColituGeckoRuntime
import com.v2ray.ang.colitu.data.ColituGeckoStore
import com.v2ray.ang.colitu.data.ColituIpBlock
import com.v2ray.ang.colitu.data.ColituLm
import com.v2ray.ang.colitu.data.ColituMetrics
import com.v2ray.ang.colitu.data.ColituMetricsRules
import com.v2ray.ang.colitu.data.ColituMultihop
import com.v2ray.ang.colitu.data.ColituNetworkHintsPolicy
import com.v2ray.ang.colitu.data.ColituNetworkRecord
import com.v2ray.ang.colitu.data.ColituObservation
import com.v2ray.ang.colitu.data.ColituPing
import com.v2ray.ang.colitu.data.ColituReachability
import com.v2ray.ang.colitu.data.ColituRecoverySet
import com.v2ray.ang.colitu.data.ColituRecoveryTestMode
import com.v2ray.ang.colitu.data.ColituRotation
import com.v2ray.ang.colitu.data.ColituRotationPreference
import com.v2ray.ang.colitu.data.ColituRotationStatus
import com.v2ray.ang.colitu.data.ColituRuBypass
import com.v2ray.ang.colitu.data.ColituRussianServers
import com.v2ray.ang.colitu.data.ColituServer
import com.v2ray.ang.colitu.data.ColituServerRanking
import com.v2ray.ang.colitu.data.ColituSplitTunnel
import com.v2ray.ang.colitu.data.ColituSubscription
import com.v2ray.ang.colitu.data.ColituTlsProbe
import com.v2ray.ang.colitu.data.ColituTransportChoice
import com.v2ray.ang.colitu.data.ColituUiMode
import com.v2ray.ang.colitu.data.ColituUser
import com.v2ray.ang.colitu.data.ColituVpnConfig
import com.v2ray.ang.colitu.data.ColituWarmSpare
import com.v2ray.ang.colitu.data.ColituWhitelist
import com.v2ray.ang.colitu.data.ColituWhitelistRow
import com.v2ray.ang.colitu.data.XrayMobileAdapter
import com.v2ray.ang.colitu.l10n.ColituLoc
import com.v2ray.ang.colitu.l10n.ColituServerNames
import com.v2ray.ang.colitu.l10n.colituErrorMessage
import com.v2ray.ang.colitu.repository.ColituAuthRepository
import com.v2ray.ang.colitu.repository.ColituBillingRepository
import com.v2ray.ang.colitu.repository.ColituRotationRepository
import com.v2ray.ang.colitu.repository.ColituServerRepository
import com.v2ray.ang.colitu.repository.ColituSupportRepository
import com.v2ray.ang.colitu.repository.ColituVpnRepository
import com.v2ray.ang.core.CoreNativeManager
import com.v2ray.ang.core.CoreServiceManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.MessageUtil
import com.v2ray.ang.util.Utils
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// ColituController: ColituGecko as a protocol.
// Split out of ColituController.kt as extension functions; the state stays in the class.

private fun ColituController.geckoCoolingDown(): Boolean = ColituGeckoRules.coolingDown(ColituGeckoStore.failedAt, System.currentTimeMillis())

/** Gecko would be tried now (the configuration is fetched by the step itself, within 6 s). */
internal fun ColituController.geckoUsable(manual: Boolean = false): Boolean =
    ColituGeckoRules.stepSkip(ColituGeckoProtocol.offer, hasConfig = true, coolingDown = geckoCoolingDown(), manual = manual, triedThisConnect = geckoTried) == null

/** In an automatic connect, after [after] failed: the Gecko step when it is next; true once connected over Gecko. */
internal suspend fun ColituController.geckoAfter(context: Application, begin: Long, after: String): Boolean {
    if (!ColituGeckoRules.autoStepAllowed(whitelistRowSelected = whitelistRowId != null)) return false
    if (ColituGeckoRules.nextStep(after, geckoUsable()) != ColituGeckoRules.STEP_GECKO || !deviceOnline()) return false
    return connectGecko(context, begin, manual = false) == null
}

/**
 * One Gecko-only attempt: the panel's configuration (cached, or fetched
 * within 6 s), the Gecko-only profile started, gecko-client's session
 * awaited ([ColituGeckoRules.READY_DEADLINE_MS]) and real traffic checked
 * through it. Null once connected, else the error code; a failure is
 * stored (the cool-down Adaptive Connect respects and a [manual] pick
 * ignores) and the interface stays held for whatever comes next.
 */
internal suspend fun ColituController.connectGecko(context: Application, begin: Long, manual: Boolean): String? {
    val stepBegin = android.os.SystemClock.elapsedRealtime()
    val config = if (ColituGeckoProtocol.offer != ColituGeckoOffer.NotOffered) ColituGeckoProtocol.ensureConfig() else null
    val skip = ColituGeckoRules.stepSkip(ColituGeckoProtocol.offer, config != null, geckoCoolingDown(), manual, geckoTried)
    geckoTried = true
    if (skip != null) {
        LogUtil.w(AppConfig.TAG, "Colitu: Gecko step skipped ($skip, manual $manual)")
        ColituEngineJournalStore.add(ColituGeckoRules.STEP_GECKO) {
            addProperty("result", "skipped")
            addProperty("reason", skip)
            addProperty("manual", manual)
        }
        return ColituGeckoRuntime.UNAVAILABLE
    }
    LogUtil.w(AppConfig.TAG, "Colitu: Gecko step (manual $manual, ${android.os.SystemClock.elapsedRealtime() - begin} ms into the connect)")
    if (!manual) {
        phase = ConnectPhase.Switching
        showToast(ColituLoc["gecko.trying"], error = false)
    }
    if (serviceUp) {
        stopService(force = true, hold = true)
        delay(TEARDOWN_SETTLE_MS)
    }
    phase = ConnectPhase.Starting
    acNode = null
    acProtocol = ColituGeckoRules.PROTOCOL
    val attemptAt = System.currentTimeMillis()
    val guid = startCore(context, ColituGeckoProtocol.profile(), null)
    val code: String = when {
        guid == null -> if (engineNotStarted) ColituEngineStart.ENGINE_NOT_STARTED else GECKO_FAILED
        else -> {
            phase = ConnectPhase.Verifying
            val ready = awaitGeckoSession(attemptAt)
            val delayMs = if (ready) verifyTunnel(VERIFY_TIMEOUT_MS, VerifyPath.Primary) else -1L
            if (delayMs >= 0) {
                ColituEngineJournalStore.add(ColituGeckoRules.STEP_GECKO) {
                    addProperty("result", "connected")
                    addProperty("manual", manual)
                    addProperty("ms", android.os.SystemClock.elapsedRealtime() - stepBegin)
                }
                geckoConnected(delayMs, begin)
                return null
            }
            if (ready) ColituGeckoStore.markFailed("session up, no traffic through it")
            stopService(force = true, hold = true)
            GECKO_FAILED
        }
    }
    LogUtil.w(AppConfig.TAG, "Colitu: Gecko step failed (${ColituGeckoStore.failure ?: code})")
    ColituEngineJournalStore.add(ColituGeckoRules.STEP_GECKO) {
        addProperty("result", "failed")
        addProperty("manual", manual)
        addProperty("ms", android.os.SystemClock.elapsedRealtime() - stepBegin)
        ColituGeckoStore.failure?.let { addProperty("reason", it) }
    }
    return code
}

/** Until gecko-client has a non-bootstrap session (true) or failed after [since] (false), within its deadline. */
private suspend fun ColituController.awaitGeckoSession(since: Long): Boolean {
    val deadline = android.os.SystemClock.elapsedRealtime() + ColituGeckoRules.READY_DEADLINE_MS + 2_000L
    while (android.os.SystemClock.elapsedRealtime() < deadline) {
        if (ColituGeckoStore.active) return true
        if (ColituGeckoStore.failedAt >= since) return false
        delay(250)
    }
    return false
}

/** Real traffic flowed over Gecko: connected; no server (the panel's anchors pick the exit). */
private fun ColituController.geckoConnected(delayMs: Long, begin: Long) {
    ColituGeckoStore.clearFailure()
    transport = ColituGeckoRules.PROTOCOL
    store.encode(KEY_LAST_TRANSPORT, ColituGeckoRules.PROTOCOL)
    connectedServerId = null
    store.removeValueForKey(KEY_CONNECTED_SERVER)
    connectedAt = store.decodeLong(AppConfig.PREF_COLITU_CONNECTED_AT, 0L).takeIf { it > 0 } ?: System.currentTimeMillis()
    connectedSeconds = ((System.currentTimeMillis() - connectedAt) / 1000).toInt().coerceAtLeast(0)
    profileCountry = ""
    status = VpnStatus.Connected
    phase = ConnectPhase.Idle
    error = null
    reconnecting = false
    reconnectAttempt = 0
    resumeOnNetwork = false
    failuresInRow = 0
    whitelistLedger.reset()
    stalledThisConnect.clear()
    freshFailedThisConnect.clear()
    attachedSpare = null
    connectedConfig = null
    connectedCandidates = emptyList()
    offeredTransports = emptySet()
    endMetricAttempt(ok = true, protocol = ColituGeckoRules.PROTOCOL)
    endMetricRecovery(ok = true, newProtocol = ColituGeckoRules.PROTOCOL)
    acConnected = null
    LogUtil.w(AppConfig.TAG, "Colitu: connected via ColituGecko in ${android.os.SystemClock.elapsedRealtime() - begin} ms (check $delayMs ms)")
    showToast(ColituLoc["gecko.connected"], error = false)
    verifyJob?.cancel()
    verifyJob = viewModelScope.launch { watchGecko() }
}

/**
 * While connected over Gecko: gecko-client losing its session (it
 * exited or was stopped, [ColituGeckoStore.active]) is a drop, repaired
 * like any other (the reconnects; Gecko again for a manual pick).
 */
private suspend fun ColituController.watchGecko() {
    while (connected && transport == ColituGeckoRules.PROTOCOL) {
        delay(GECKO_WATCH_MS)
        if (!connected || transport != ColituGeckoRules.PROTOCOL || connectJob?.isActive == true) return
        if (!ColituGeckoStore.active) {
            LogUtil.w(AppConfig.TAG, "Colitu: ColituGecko lost its session (${ColituGeckoStore.failure ?: "?"})")
            status = VpnStatus.Disconnected
            clearSession()
            onUnexpectedDrop()
            return
        }
    }
}
