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
import com.v2ray.ang.colitu.app.ColituController.Companion.DIRECT_CHECK_HOSTS
import com.v2ray.ang.colitu.app.ColituController.Companion.DIRECT_CHECK_TIMEOUT_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.KEY_CLIENT_NETWORK
import com.v2ray.ang.colitu.app.ColituController.Companion.KEY_CONNECT_MEMORY
import com.v2ray.ang.colitu.app.ColituController.Companion.KEY_GOOD_PREFIX
import com.v2ray.ang.colitu.app.ColituController.Companion.KEY_STALLED_TRANSPORT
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

// ColituController: network state, per-network memory and policy refresh.
// Split out of ColituController.kt as extension functions; the state stays in the class.

/** The physical network the app reaches the internet on (its default, the VPN excludes it), else a validated one. */
internal fun ColituController.outsideNetwork(): Network? = runCatching {
    val networks = underlyingCaps()
    val active = connectivity()?.activeNetwork
    networks.firstOrNull { it.first == active }?.first
        ?: networks.firstOrNull { it.second.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) }?.first
        ?: networks.firstOrNull()?.first
}.getOrNull()

// ── Network and per-network memory ─────────────────────────────────────

internal fun ColituController.loadMemory(): ColituConnectMemory {
    val raw = store.decodeString(KEY_CONNECT_MEMORY)
    if (raw == null) {
        // v1 kept one stalled transport for every network and the last
        // good transport per server, both without expiry: not carried over.
        store.removeValueForKey(KEY_STALLED_TRANSPORT)
        runCatching { store.allKeys()?.filter { it.startsWith(KEY_GOOD_PREFIX) }?.forEach { store.removeValueForKey(it) } }
    }
    return ColituConnectMemory.fromJson(raw, System.currentTimeMillis())
}

internal fun ColituController.saveMemory() {
    store.encode(KEY_CONNECT_MEMORY, memory.toJson())
    memoryVersion++
}

internal fun ColituController.connectivity(): ConnectivityManager? =
    getApplication<Application>().getSystemService(ConnectivityManager::class.java)

/** Capabilities of the non-VPN networks with internet. */
internal fun ColituController.underlyingCaps(): List<Pair<Network, NetworkCapabilities>> = runCatching {
    val cm = connectivity() ?: return@runCatching emptyList()
    @Suppress("DEPRECATION")
    cm.allNetworks.mapNotNull { network -> cm.getNetworkCapabilities(network)?.let { network to it } }
        .filter { (_, caps) -> !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) }
}.getOrDefault(emptyList())

/** The link part of the network key; Wi-Fi wins over cellular like the system default. */
internal fun ColituController.currentLink(): String {
    val caps = underlyingCaps().map { it.second }
    return when {
        caps.isEmpty() -> "none"
        caps.any { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) } -> "wifi"
        caps.any { it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) } -> "ethernet"
        caps.any { it.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) } -> "cellular"
        else -> "other"
    }
}

/**
 * The phone itself reaches the internet outside the tunnel: the system
 * validated a non-VPN network, or (validation is blocked in some
 * countries) a direct connection over one of them works. When it does
 * not, a silent tunnel says nothing about the transport or server.
 */
internal suspend fun ColituController.deviceOnline(): Boolean = withContext(Dispatchers.IO) {
    val networks = underlyingCaps()
    if (networks.isEmpty()) return@withContext false
    if (networks.any { (_, caps) -> caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) }) return@withContext true
    networks.any { (network, _) -> DIRECT_CHECK_HOSTS.any { (host, port) -> reachableOutside(network, host, port) } }
}

private fun ColituController.reachableOutside(network: Network, host: String, port: Int): Boolean = runCatching {
    network.socketFactory.createSocket().use { socket ->
        socket.connect(java.net.InetSocketAddress(network.getByName(host), port), DIRECT_CHECK_TIMEOUT_MS)
        true
    }
}.getOrDefault(false)

internal fun ColituController.registerNetworkCallback() {
    if (networkCallbackRegistered) return
    runCatching {
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        connectivity()?.registerNetworkCallback(request, networkCallback)
        networkCallbackRegistered = true
    }
}

/**
 * Runs on a binder thread: moves to the main thread, updates the network
 * key and, after a drop that could not be repaired, reconnects once the
 * phone is back online.
 */
internal fun ColituController.onNetworkChanged() {
    viewModelScope.launch {
        val link = currentLink()
        val changed = link != networkLink
        networkLink = link
        forgetClientNetworkIfReplaced()
        if (link == "none") return@launch
        // A new network: the API path is chosen again from the start (GET /health, 2 s each).
        if (changed) com.v2ray.ang.colitu.api.ColituEndpoints.onNetworkChanged()
        if (changed && status == VpnStatus.Disconnected) measurePings()
        if (!resumeAllowed()) return@launch
        if (!deviceOnline() || !resumeAllowed()) return@launch
        resumeOnNetwork = false
        LogUtil.w(AppConfig.TAG, "Colitu: network is back, reconnecting")
        reconnectAttempt = 0
        scheduleReconnect()
    }
}

/**
 * The access network (country + ASN) is learned from the panel only while
 * the VPN is off. When every underlying network was replaced (another
 * Wi-Fi, Wi-Fi to mobile), the old ASN would hand this network the last
 * one's memory (stalls, last good transport): forget it, so the network
 * counts as unknown until the next answer names it.
 */
private fun ColituController.forgetClientNetworkIfReplaced() {
    val ids = underlyingCaps().map { it.first.toString() }.toSet()
    val previous = lastUnderlyingIds
    if (ids.isEmpty()) return
    lastUnderlyingIds = ids
    if (ColituServerRanking.networkReplaced(previous, ids) && clientNetwork != null) {
        LogUtil.w(AppConfig.TAG, "Colitu: access network replaced, client network ${clientNetwork} unknown until the next server list")
        clientNetwork = null
        store.removeValueForKey(KEY_CLIENT_NETWORK)
    }
}

internal fun ColituController.resumeAllowed() =
    resumeOnNetwork && status == VpnStatus.Disconnected && !userStopped && denial == null && !planRequired && devicePause == null

internal suspend fun ColituController.refreshPolicy() {
    // The poll keeps running on the sign-in screen; without a session the
    // 401 would end up in clear() and could wipe a sign-in in progress.
    if (!ColituTokenManager.isLoggedIn()) return
    val answer = runCatching { ColituVpnRepository.fetchBootstrap() }.getOrNull() ?: return
    if (answer is ColituVpnRepository.Bootstrap.Paused) {
        pauseDevice(answer.pause)
        return
    }
    val bootstrap = (answer as? ColituVpnRepository.Bootstrap.Ok)?.json ?: return
    devicePause = null
    ColituDeviceOutlook.fromJson(bootstrap)?.let { outlook = it }
    val policy = runCatching { ClientBootstrapPolicy.fromJson(bootstrap) }.getOrNull() ?: return
    ColituTokenManager.saveEntitlementStatus(policy.entitlementStatus)
    val entitlement = bootstrap.get("entitlement")?.takeIf { it.isJsonObject }?.asJsonObject
    val expires = entitlement?.get("expires_at")?.takeIf { it.isJsonPrimitive }?.asString
    user = user?.copy(entitlementStatus = policy.entitlementStatus, expiresAt = expires ?: user?.expiresAt)
    if (policy.recommendedVersion != null && !updateHintShown) {
        updateHintShown = true
        showToast("${ColituLoc["update.title"]}: ${policy.recommendedVersion} · colitu.com", error = false)
    }
    val previous = denial
    denial = policy.denial
    if (denial == null) {
        if (previous != null) error = null
        return
    }
    // The tile, widget and shortcuts may no longer start the tunnel.
    ColituQuickStart.revoke()
    if (connected || status == VpnStatus.Connecting) {
        connectJob?.cancel()
        stopService()
        status = VpnStatus.Disconnected
    }
    if (previous != denial) error = colituErrorMessage(denial)
}

/**
 * This device is over the plan's device limit: nothing may start the
 * tunnel (the app, the tile, Always-on, auto-connect) until the user makes
 * it the active device or upgrades; a running tunnel stops.
 */
private suspend fun ColituController.pauseDevice(pause: ColituDevicePause) {
    devicePause = pause
    denial = ColituDevicePause.CODE
    ColituQuickStart.revoke()
    if (connected || status == VpnStatus.Connecting) {
        connectJob?.cancel()
        verifyJob?.cancel()
        stopService(force = true)
        status = VpnStatus.Disconnected
        phase = ConnectPhase.Idle
    }
}

/** Ids of the non-VPN networks with internet, or null when there is none. */
internal fun ColituController.underlyingNetworks(): Set<String>? = runCatching {
    val cm = getApplication<Application>().getSystemService(ConnectivityManager::class.java)
        ?: return@runCatching null
    @Suppress("DEPRECATION")
    cm.allNetworks.filter { network ->
        val caps = cm.getNetworkCapabilities(network) ?: return@filter false
        !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.map { it.toString() }.toSet().takeIf { it.isNotEmpty() }
}.getOrNull()

internal fun ColituController.deviceIdle(): Boolean = runCatching {
    getApplication<Application>().getSystemService(PowerManager::class.java)?.isDeviceIdleMode == true
}.getOrDefault(false)

internal fun ColituController.registerReceiver() {
    if (receiverRegistered) return
    ContextCompat.registerReceiver(
        getApplication(),
        receiver,
        IntentFilter(AppConfig.BROADCAST_ACTION_ACTIVITY),
        Utils.receiverFlags(),
    )
    receiverRegistered = true
    MessageUtil.sendMsg2Service(getApplication(), AppConfig.MSG_REGISTER_CLIENT, "")
}
