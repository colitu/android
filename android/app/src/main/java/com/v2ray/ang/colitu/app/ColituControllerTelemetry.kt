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

// ColituController: usage statistics and connect metrics.
// Split out of ColituController.kt as extension functions; the state stays in the class.

internal fun ColituController.beginMetricAttempt() {
    metricFirst = ColituMetrics.isFirstConnect()
    metricAttemptAt = android.os.SystemClock.elapsedRealtime()
    ColituMetrics.count("connect_attempts")
    if (metricFirst) ColituMetrics.count("first_connect_attempts")
}

internal fun ColituController.endMetricAttempt(ok: Boolean, nodeId: String? = null, protocol: String? = null, code: String? = null) {
    if (metricAttemptAt == 0L) return
    val ms = android.os.SystemClock.elapsedRealtime() - metricAttemptAt
    metricAttemptAt = 0L
    // Internet verified through the tunnel: once per connect (not per transport tried, which
    // counted blocked transports and showed ~60 %); an offline phone is not a failed check.
    if (ok || code != "network_error") {
        ColituMetrics.count("functional_checks")
        if (ok) ColituMetrics.count("functional_ok")
    }
    if (ok) {
        ColituMetrics.count("connect_successes")
        ColituMetrics.count("sessions")
        ColituMetrics.observe("connect_ms", ms)
        if (metricFirst) ColituMetrics.count("first_connect_successes")
    }
    // Adaptive Connect event: a failure names the transport that was tried last.
    acRecord(
        ColituAcEvents.connect(
            nodeId ?: acNode, protocol ?: acProtocol, ok, code, ms,
            // First try: the first round on the first server (its primary or its spare), as on Windows.
            firstTry = acFallbacks == 0 && !acTransportFallback, auto = acAuto, engine = acEngine,
            fingerprint = fpUsed[fpKey(nodeId ?: acNode, protocol ?: acProtocol)],
        ),
    )
    if (metricFirst) ColituMetrics.markFirstDone()
    metricFirst = false
}

/**
 * A recovery starts: [failedAt] is when the failure began; [protocol] is the transport being left
 * (null: not a switch); [nodeId] / [failedProtocol] name what failed for the Adaptive Connect event.
 */
internal fun ColituController.beginMetricRecovery(failedAt: Long, protocol: String?, detected: Boolean, nodeId: String? = null, failedProtocol: String? = protocol) {
    val now = android.os.SystemClock.elapsedRealtime()
    // One recovery until it ends: a drop followed by a failed transport inside the same
    // reconnect is not a second recovery (it was counted twice and never ended).
    if (metricRecoveryAt != 0L) return
    if (detected && failedAt > 0L) ColituMetrics.observe("detection_ms", now - failedAt)
    metricRecoveryAt = if (failedAt > 0L) failedAt else now
    metricRecoveryFrom = protocol
    acRecoveryNode = nodeId
    acRecoveryProtocol = failedProtocol
    acRecoveryDetectMs = if (detected && failedAt > 0L) now - failedAt else null
    acRecoverySpare = attachedSpare != null
}

internal fun ColituController.endMetricRecovery(ok: Boolean, newProtocol: String?, code: String? = null) {
    if (metricRecoveryAt == 0L) return
    val now = android.os.SystemClock.elapsedRealtime()
    val from = metricRecoveryFrom
    val ms = now - metricRecoveryAt
    metricRecoveryAt = 0L
    metricRecoveryFrom = null
    var flap = false
    if (ok && from != null && newProtocol != null && newProtocol != from) {
        flap = ColituMetricsRules.isFlap(metricLastSwitch, from, newProtocol, now)
        metricLastSwitch = Triple(from, newProtocol, now)
    }
    // Counted when the recovery ends, so attempts and successes stay in step (a recovery the
    // process did not live to finish used to count as a failure that never happened).
    ColituMetrics.count("recoveries")
    // A recovery that came back on the transport it left is no switch (it was told as a failed one);
    // the recovery event alone tells it, with its time and detect_ms.
    val switched = from != null && !(ok && newProtocol == from)
    if (switched) ColituMetrics.count("protocol_switches")
    acRecord(ColituAcEvents.recovery(acRecoveryNode, acRecoveryProtocol, newProtocol.takeIf { ok }, ok, code, ms, acRecoveryDetectMs, acRecoverySpare))
    if (switched) acRecord(ColituAcEvents.switch(from, newProtocol.takeIf { ok }, ok, flap))
    if (!ok) return
    ColituMetrics.count("recovery_successes")
    ColituMetrics.observe("recovery_ms", ms)
    if (from != null && newProtocol != null && newProtocol != from) {
        ColituMetrics.count("protocol_switch_successes")
        if (flap) ColituMetrics.count("flaps")
    }
}

/** The user cancelled (or the device was paused): neither a success nor a failure of the connection. */
internal fun ColituController.abandonMetrics() {
    if (metricAttemptAt != 0L) {
        ColituMetrics.count("connect_attempts", -1)
        if (metricFirst) ColituMetrics.count("first_connect_attempts", -1)
    }
    metricAttemptAt = 0L
    metricFirst = false
    metricRecoveryAt = 0L
    metricRecoveryFrom = null
}

/** The features in use while a connection is up (names fixed by the statistics, no values). */
internal fun ColituController.recordMetricFeatures(actual: ColituServer) {
    if (!ColituMetrics.enabled) return
    val used = mutableListOf<String>()
    if (splitTunnel.active) used += "split_tunnel"
    if (privacyMode) used += "shield"
    if (adBlock) used += "ad_block"
    if (advancedMode) used += "advanced_mode"
    if (actual.isMultihop) used += "multihop"
    if (autoConnect) used += "auto_connect"
    if (!autoSelection) used += "manual_server"
    ColituMetrics.features(used)
}

internal fun ColituController.sendMetrics() {
    viewModelScope.launch {
        ColituAcEvents.maybeSend(com.v2ray.ang.BuildConfig.VERSION_NAME)
        ColituMetrics.maybeSend(com.v2ray.ang.BuildConfig.VERSION_NAME) {
            com.v2ray.ang.colitu.screens.lockdownState()?.let { it.alwaysOn && it.lockdown } == true
        }
    }
}
