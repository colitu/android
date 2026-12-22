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
import com.v2ray.ang.colitu.app.ColituController.Companion.KEY_CONNECTED_SERVER
import com.v2ray.ang.colitu.app.ColituController.Companion.KEY_FP_POLICY
import com.v2ray.ang.colitu.app.ColituController.Companion.KEY_MEASURE_RUN_PREFIX
import com.v2ray.ang.colitu.app.ColituController.Companion.KEY_MEASURE_TARGETS
import com.v2ray.ang.colitu.app.ColituController.Companion.KEY_SELECTION_KEY
import com.v2ray.ang.colitu.app.ColituController.Companion.KEY_SERVERS_CACHE
import com.v2ray.ang.colitu.app.ColituController.Companion.KEY_SYNCED_SERVER
import com.v2ray.ang.colitu.app.ColituController.Companion.STOP_TIMEOUT_MS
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

// ColituController: selection, rotation and the end of a session.
// Split out of ColituController.kt as extension functions; the state stays in the class.

/**
 * Stops the tunnel. [hold] (switching servers or transports) keeps the VPN
 * interface established while the core is down, so traffic is blocked
 * instead of leaving outside the tunnel; only a running or held service
 * can be held, anything else is stopped.
 */
internal suspend fun ColituController.stopService(force: Boolean = false, hold: Boolean = false) {
    if (!serviceUp && !serviceHeld && !force) {
        clearSession()
        return
    }
    val holding = hold && (serviceUp || serviceHeld)
    val stopped = CompletableDeferred<Unit>().also { pendingStop = it }
    if (holding) {
        CoreServiceManager.holdVService(getApplication())
    } else {
        CoreServiceManager.stopVService(getApplication())
    }
    withTimeoutOrNull(STOP_TIMEOUT_MS) { stopped.await() }
    pendingStop = null
    serviceUp = false
    serviceHeld = holding
    clearSession()
}

internal fun ColituController.clearSession() {
    connectedServerId = null
    store.removeValueForKey(KEY_CONNECTED_SERVER)
    connectedAt = 0L
    connectedSeconds = 0
    uploadBps = 0.0
    downloadBps = 0.0
}

// ── Selection ──────────────────────────────────────────────────────────

internal fun ColituController.setWhitelistRow(nodeId: String?) {
    whitelistRowId = nodeId
    store.encode(KEY_SELECTION_KEY, nodeId?.let { ColituWhitelistRow.selectionKey(it) }.orEmpty())
}

/** The transport a connect to [server] is forced to (the whitelist row, or whitelist mode on its node), else null. */
internal fun ColituController.forcedProtocol(server: ColituServer): String? = ColituWhitelistRow.forcedProtocol(
    server,
    rowSelected = !autoSelection && whitelistRowId == server.id,
    whitelistMode = whitelistMode,
    automatic = autoSelection,
)

internal fun ColituController.applySelection(server: ColituServer) {
    viewModelScope.launch {
        // A route is not a node: nothing to store as the preferred node.
        if (!server.isMultihop) {
            safeCall { ColituServerRepository.selectServer(server.id) }.onSuccess { store.encode(KEY_SYNCED_SERVER, server.id) }
        }
        if (connected || status == VpnStatus.Connecting) {
            showToast(ColituLoc.format("locations.switching", "server" to titleOf(server)), error = false)
            startConnectFlow()
        }
    }
}

// ── Settings ───────────────────────────────────────────────────────────

/** The node whose rotation is shown: connected to a node (not a route) while rotation is on. */
private fun ColituController.rotationNode(): String? =
    if (connected && rotationActive && connectedServer?.isMultihop == false) connectedServerId else null

/**
 * While the app is visible and the tunnel runs on a rotating node: asks for
 * the status at the panel's next_change_at, never more often than every
 * 60 seconds. Stops with [onBackground].
 */
internal fun ColituController.startRotationPoll() {
    rotationPollJob?.cancel()
    rotationPollJob = viewModelScope.launch {
        var shown: String? = null
        while (true) {
            val node = rotationNode()
            if (node == null) {
                rotationStatus = null
                shown = null
                delay(2_000)
                continue
            }
            if (node != shown) {
                rotationStatus = null
                shown = node
            }
            val answer = ColituRotationRepository.status(node)
            if (rotationNode() == node) answer.onSuccess { rotationStatus = it }
            val wait = ColituRotation.nextPollDelay(answer.getOrNull()?.nextChangeAt, ColituClock.now()).toMillis()
            // Wakes early when the connection or the rotation setting changes.
            var waited = 0L
            while (waited < wait && rotationNode() == node) {
                delay(1_000)
                waited += 1_000
            }
        }
    }
}

internal fun ColituController.endSession(message: String?) = finishSession(message, notifyServer = false)

/**
 * Stops the tunnel, drops the tokens and everything tied to the account
 * (ColituTokenManager.clear) and resets this controller, so the next
 * sign-in starts from a clean state.
 */
internal fun ColituController.finishSession(message: String?, notifyServer: Boolean) {
    viewModelScope.launch {
        connectJob?.cancel()
        verifyJob?.cancel()
        userStopped = true
        stopService(force = serviceUp || status != VpnStatus.Disconnected)
        status = VpnStatus.Disconnected
        phase = ConnectPhase.Idle
        if (notifyServer) runCatching { ColituAuthRepository.logout() }
        ColituTokenManager.clear()
        resetAccountState()
        _sessionEnded.tryEmit(message)
    }
}

private fun ColituController.resetAccountState() {
    // Another account must not send this one's connection history.
    com.v2ray.ang.colitu.data.ColituAcEvents.clearJournal()
    servers = emptyList()
    store.removeValueForKey(KEY_SERVERS_CACHE)
    routes = emptyList()
    rotation = null
    rotationStatus = null
    user = null
    subscription = null
    denial = null
    error = null
    transport = null
    autoSelection = true
    autoConnect = false
    selectedServerId = null
    whitelistRowId = null
    measureTargets = null
    store.removeValueForKey(KEY_MEASURE_TARGETS)
    fpPolicy = null
    store.removeValueForKey(KEY_FP_POLICY)
    runCatching { store.allKeys()?.filter { it.startsWith(KEY_MEASURE_RUN_PREFIX) }?.forEach { store.removeValueForKey(it) } }
    store.encode(KEY_SELECTION_KEY, "")
    supportUnread = 0
    supportChecked = false
    supportAvailable = true
    loading = true
    updateHintShown = false
    devicePause = null
    outlook = null
    ColituNoticeCenter.reset()
    ColituDiagnosticsCenter.reset()
    com.v2ray.ang.colitu.data.PassportSync.clearAccount()
}

// ── Service messages ───────────────────────────────────────────────────

internal fun ColituController.cachedUser(): ColituUser? {
    if (!ColituTokenManager.isLoggedIn()) return null
    return ColituUser(
        id = ColituTokenManager.getUserId().orEmpty(),
        email = ColituTokenManager.getUserEmail().orEmpty(),
        name = ColituTokenManager.getUserName() ?: "Colitu",
        plan = ColituTokenManager.getPlan(),
        entitlementStatus = ColituTokenManager.getEntitlementStatus(),
    )
}
