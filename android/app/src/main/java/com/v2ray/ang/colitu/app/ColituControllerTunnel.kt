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
import com.v2ray.ang.colitu.app.ColituController.Companion.KEY_LAST_TRANSPORT
import com.v2ray.ang.colitu.app.ColituController.Companion.PARALLEL_GRACE_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.PROBE_TIMEOUT_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.RECONNECT_RETRY_CODES
import com.v2ray.ang.colitu.app.ColituController.Companion.START_ACK_POLL_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.START_TIMEOUT_MS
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

// ColituController: starting the core, verifying the tunnel, connected and failed.
// Split out of ColituController.kt as extension functions; the state stays in the class.

/**
 * The service's answer to the start that began at [since]: "" started, a failure code, or a
 * timeout code after [START_TIMEOUT_MS]. The broadcast answer is the fast path; the shared
 * store ([ColituStartAck]) is read every [START_ACK_POLL_MS] too, because Android 14+ may hold
 * a broadcast back while the app is in the background (a started core looked like
 * ENGINE_NOT_STARTED and the reconnect gave up, ticket 4c6a15d7).
 */
internal suspend fun ColituController.awaitStart(started: CompletableDeferred<String?>, since: Long): String {
    val deadline = since + START_TIMEOUT_MS
    while (true) {
        val left = deadline - android.os.SystemClock.elapsedRealtime()
        if (left > 0) {
            withTimeoutOrNull(minOf(left, START_ACK_POLL_MS)) { started.await() }?.let { return it }
        }
        val seen = ColituStartAck.read(store, since)
        if (seen.alive) serviceCommandSeen = true
        seen.result?.let {
            LogUtil.w(AppConfig.TAG, "Colitu: start answer read from the shared store (broadcast late): ${it.ifEmpty { "started" }}")
            return it
        }
        if (left <= 0) return ColituEngineStart.timeoutCode(serviceCommandSeen)
    }
}

/** Imports [config] (with [spare]) and starts the core; the profile's guid, or null when it did not start. */
internal suspend fun ColituController.startCore(context: Application, plainConfig: ColituVpnConfig, plainSpare: ColituVpnConfig?): String? {
    // The fingerprint chosen for this network goes into the TLS transports (primary and spare alike).
    val config = withFingerprint(plainConfig)
    val spare = plainSpare?.let { withFingerprint(it) }
    val guid = ColituVpnRepository.importRuntimeConfig(context, config, spare).getOrElse {
        LogUtil.e(AppConfig.TAG, "Colitu: import failed for ${config.protocolType}")
        return null
    }
    MmkvManager.setSelectServer(guid)
    ColituQuickStart.starting(guid)
    val started = CompletableDeferred<String?>().also { pendingStart = it }
    serviceCommandSeen = false
    val startAt = android.os.SystemClock.elapsedRealtime()
    CoreServiceManager.startVService(context, guid)
    val startError = awaitStart(started, startAt)
    pendingStart = null
    if (startError == ColituEngineStart.ENGINE_NOT_STARTED) {
        // Android never started the VPN service process (seen: "Pending, app=null"): every
        // transport and server would time out the same way, and none of them is to blame.
        engineNotStarted = true
        LogUtil.e(AppConfig.TAG, "Colitu: the VPN service process did not answer within $START_TIMEOUT_MS ms (${config.protocolType}): engine not started")
        ColituEngineJournalStore.add("engine_not_started") {
            config.protocolType?.let { addProperty("protocol", it) }
            addProperty("ms", android.os.SystemClock.elapsedRealtime() - startAt)
        }
        stopService(force = true)
        return null
    }
    if (startError.isNotEmpty()) {
        LogUtil.w(AppConfig.TAG, "Colitu: ${config.protocolType} did not start: $startError")
        // The next transport follows; fail() ends the hold if none does.
        stopService(force = true, hold = true)
        return null
    }
    return guid
}

/**
 * Checks the primary and (with [withSpare]) the spare at the same time,
 * each through its own check inbound. The primary passing ends the
 * round; when the spare passes first, the primary still gets
 * [primaryGraceMs] (a slightly slower primary keeps its role).
 * Delays in ms, -1 failed, null not known (no spare, or not needed).
 */
internal suspend fun ColituController.verifyPair(timeoutMs: Long, withSpare: Boolean, primaryGraceMs: Long = PARALLEL_GRACE_MS): Pair<Long, Long?> = coroutineScope {
    val primary = async { verifyTunnel(timeoutMs, VerifyPath.Primary) }
    if (!withSpare) return@coroutineScope primary.await() to null
    val spare = async { verifyTunnel(timeoutMs, VerifyPath.Spare) }
    val primaryFirst = select<Boolean> {
        primary.onAwait { true }
        spare.onAwait { false }
    }
    if (primaryFirst) {
        val primaryMs = primary.await()
        if (primaryMs >= 0) {
            val spareMs = if (spare.isCompleted) spare.await() else null
            spare.cancel()
            primaryMs to spareMs
        } else {
            primaryMs to spare.await()
        }
    } else {
        val spareMs = spare.await()
        if (spareMs < 0) {
            primary.await() to spareMs
        } else {
            (withTimeoutOrNull(primaryGraceMs) { primary.await() } ?: -1L).also { primary.cancel() } to spareMs
        }
    }
}

/** The primary [config] on [actual] carried nothing in this round (the phone is online). */
internal fun ColituController.primaryFailed(actual: ColituServer, config: ColituVpnConfig, fromCache: Boolean) {
    config.protocolType?.let { protocol ->
        stalledThisConnect += protocol
        // A cached profile may just be stale: only a fresh one's silence is remembered (and reported).
        if (!fromCache) {
            observe(actual, protocol, reachable = false, latencyMs = null)
            // A server outage is not this transport's fault.
            if (!serverOutageThisRound) {
                freshFailedThisConnect += protocol
                memory.markStalled(networkKey, actual.id, protocol, System.currentTimeMillis(), confirmed = false)
                saveMemory()
            }
        }
    }
}

/**
 * The spare after a role swap: from the old primary's server (another
 * server than the new primary, or the same one, then the other family),
 * never the transport that just failed nor the new primary's own.
 */
internal fun ColituController.spareAfterSwap(newPrimary: ColituVpnConfig, oldServerConfigs: List<ColituVpnConfig>, failed: ColituVpnConfig): ColituVpnConfig? {
    if (oldServerConfigs.isEmpty()) return null
    val sameServer = oldServerConfigs.first().serverId == newPrimary.serverId
    val now = System.currentTimeMillis()
    val stalled = stalledThisConnect + setOfNotNull(failed.protocolType) + memory.stalled(networkKey, failed.serverId, now) +
        deadSpares.filter { it.first == failed.serverId }.map { it.second } +
        if (sameServer) setOfNotNull(newPrimary.protocolType) else emptySet()
    val network = networkKey
    val offered = oldServerConfigs.mapNotNull { it.protocolType }
    val worked = offered.filterTo(mutableSetOf()) { memory.workedOnNetwork(network, it, now) }
    val (protocol, _) = ColituWarmSpare.spareChoice(newPrimary.protocolType, offered, stalled, sameServer, hintedBlocked(now), worked) ?: return null
    return oldServerConfigs.firstOrNull { it.protocolType == protocol }
}

/** Real traffic flowed through [config]: connected, remembered, watched. */
internal fun ColituController.connected(
    actual: ColituServer,
    config: ColituVpnConfig,
    spareConfig: ColituVpnConfig?,
    guid: String,
    delayMs: Long,
    begin: Long,
    fromCache: Boolean,
    candidates: List<ColituVpnConfig>,
    quiet: Boolean,
) {
    // The transports of the server now carrying traffic: after a connect from the cache (or a
    // spare on another server) the set was still the previous server's, and the watcher's
    // "nothing else to switch to" was wrong. Empty (unknown) never counts as "nothing else".
    offeredTransports = candidates.mapNotNull { it.protocolType }.toSet()
    onConnected(actual, config, guid, quiet)
    endMetricAttempt(ok = true, nodeId = actual.id.takeIf { isNode(it) }, protocol = config.protocolType)
    endMetricRecovery(ok = true, newProtocol = config.protocolType)
    acConnected = actual.id.takeIf { isNode(it) }?.let { id -> config.protocolType?.let { Triple(id, it, android.os.SystemClock.elapsedRealtime()) } }
    recordMetricFeatures(actual)
    LogUtil.w(
        AppConfig.TAG,
        "Colitu: connected via ${config.protocolType} in ${android.os.SystemClock.elapsedRealtime() - begin} ms (cached profile: $fromCache)",
    )
    observe(actual, config.protocolType, reachable = true, latencyMs = delayMs)
    // The last good server is remembered from automatic connections only: a manual pick says nothing about the best server.
    memory.recordSuccess(networkKey, actual.id, config.protocolType, System.currentTimeMillis(), goodServer = acAuto && !actual.isMultihop)
    lmServerConnected(actual.id, config.protocolType)
    failuresInRow = 0
    whitelistLedger.reset()
    // The device was online and this transport worked: what failed before it in this round really stalled.
    memory.confirm(networkKey, actual.id, stalledThisConnect - config.protocolType.orEmpty(), System.currentTimeMillis())
    // Only fresh profiles outside a server outage say TCP fails here: a stale cached one does not.
    val failedTcp = freshFailedThisConnect.filterNot { it in ColituNetworkHintsPolicy.UDP_TRANSPORTS }
    if (config.protocolType in ColituNetworkHintsPolicy.UDP_TRANSPORTS && failedTcp.isNotEmpty()) {
        tcpFailedToo("only ${config.protocolType} carried traffic after $failedTcp failed")
    }
    // This connect is over: hours later its stalls must not reorder (or "confirm") the next one.
    stalledThisConnect.clear()
    freshFailedThisConnect.clear()
    fingerprintWorked(config)
    fpRetriesThisConnect = 0
    attachedSpare = spareConfig?.let { spare -> (servers.firstOrNull { it.id == spare.serverId } ?: actual) to spare.protocolType.orEmpty() }
    connectedConfig = config
    connectedCandidates = candidates.ifEmpty { listOf(config) }
    saveMemory()
    config.protocolType?.let { store.removeValueForKey(ColituTransportOrder.midSessionStallKey(actual.id, it)) }
    verifyJob?.cancel()
    verifyJob = viewModelScope.launch {
        // Keep the cached profile current for the next instant connect.
        if (fromCache) safeCall { fetchCandidates(actual) }
        // Ends with this session; cancelled with verifyJob on a reconnect.
        launch { watchAdBlockDns(actual.id) }
        config.protocolType?.let { watchTransport(actual, it) }
    }
}

private fun ColituController.onConnected(server: ColituServer, config: ColituVpnConfig, guid: String, quiet: Boolean = false) {
    if (config.protocolType == "vless-reality-relay") whitelistPacer.connected()
    val protocol = config.protocolType
    transport = protocol
    store.encode(KEY_LAST_TRANSPORT, protocol)
    // The tile, widget and Always-on may restart exactly this profile
    // until the panel's offline grace for it ends.
    config.offlineGraceUntil?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
        ?.let { ColituQuickStart.allow(guid, it, ColituClock.skewMs) }
    connectedServerId = server.id
    store.encode(KEY_CONNECTED_SERVER, server.id)
    connectedAt = store.decodeLong(AppConfig.PREF_COLITU_CONNECTED_AT, 0L).takeIf { it > 0 } ?: System.currentTimeMillis()
    connectedSeconds = ((System.currentTimeMillis() - connectedAt) / 1000).toInt().coerceAtLeast(0)
    profileCountry = config.serverCountry.orEmpty()
    status = VpnStatus.Connected
    phase = ConnectPhase.Idle
    error = null
    reconnecting = false
    reconnectAttempt = 0
    resumeOnNetwork = false
    if (!quiet) showToast(ColituLoc.format("locations.switched", "server" to titleOf(server)), error = false)
}

internal fun ColituController.fail(code: String?) {
    if (reconnecting) {
        if (code?.uppercase() in RECONNECT_RETRY_CODES) {
            if (scheduleReconnect()) return
            // Used up: the error below; a network that comes back tries once more.
            resumeOnNetwork = true
        }
        reconnecting = false
    }
    if (code == ColituDevicePause.CODE) {
        abandonMetrics()
        // The bootstrap carries the details (limit, active devices).
        status = VpnStatus.Disconnected
        phase = ConnectPhase.Idle
        viewModelScope.launch {
            stopService(force = true)
            refreshPolicy()
        }
        return
    }
    if (!ColituEngineStart.blamesServer(code)) {
        // Not the server's fault: the Adaptive Connect events name no node for it.
        acNode = null
        acProtocol = null
        acRecoveryNode = null
    }
    endMetricAttempt(ok = false, code = code)
    endMetricRecovery(ok = false, newProtocol = null, code = code)
    status = VpnStatus.Disconnected
    phase = ConnectPhase.Idle
    error = failureMessage(code)
    LogUtil.w(AppConfig.TAG, "Colitu: connect failed: $code (clock skew ${ColituClock.skewMs} ms)")
    showToast(error!!, error = true)
    viewModelScope.launch {
        stopService(force = true)
        noteConnectFailure(code)
    }
}

// ── Adaptive Connect 4: device history and whitelist mode ─────────────────

/**
 * A wrong device clock breaks the config check, TLS and Reality alike and
 * is common on TV sticks, so it is named as the cause. Otherwise the
 * sentence for [code]; the code itself follows when the sentence is a
 * general one, so a screenshot tells support what happened.
 */
internal fun ColituController.failureMessage(code: String?): String {
    if (ColituClock.deviceClockWrong && code !in setOf("NO_SERVERS", "NO_SERVER_SELECTED", "VPN_PERMISSION_DENIED")) return ColituLoc["err.clock"]
    val message = colituErrorMessage(code)
    val general = message == ColituLoc["err.engine"] || message == ColituLoc["err.generic"] || message == ColituLoc["err.unreachable"]
    return if (general && !code.isNullOrBlank()) "$message (${code.uppercase()})" else message
}

/**
 * Probes every transport at the same time outside the tunnel and orders
 * them: reachable before unreachable, then by preference (Hysteria2
 * first), then by delay. A transport that stalled last time goes last.
 */
internal suspend fun ColituController.rank(configs: List<ColituVpnConfig>, excluded: Set<String>): List<ColituVpnConfig> {
    val byPreference = configs.sortedBy { rankOf(it.protocolType, excluded) }
    if (configs.size == 1) return configs
    val context = getApplication<Application>()
    // Copying the geo files and loading the core are disk work.
    withContext(Dispatchers.IO) {
        runCatching {
            SettingsManager.initAssets(context, context.assets)
            CoreNativeManager.initCoreEnv(context)
        }
    }
    val url = SettingsManager.getDelayTestUrl()
    // Walk the transports in preference order and stop at the first that answers. The probes
    // run in their own scope: the native call cannot be cancelled, and a child scope kept the
    // round waiting for every straggler (~55 s of silence in a recovery).
    val probed = mutableMapOf<String, Long>()
    val winner = ColituTransportOrder.firstInOrder(byPreference.size, PROBE_TIMEOUT_MS, probe = { i ->
        CoreNativeManager.measureOutboundDelay(byPreference[i].rawConfig.orEmpty(), url)
    }) { i, delayMs ->
        byPreference[i].protocolType?.let { probed[it] = delayMs }
        roundProbe = probed.toMap()
    }
    LogUtil.w(AppConfig.TAG, "Colitu probe: first answer ${if (winner >= 0) byPreference[winner].protocolType else "none"}")
    return if (winner <= 0) byPreference else listOf(byPreference[winner]) + byPreference.filterIndexed { i, _ -> i != winner }
}

/**
 * Real request through the running tunnel; the delay in ms or -1.
 * [VerifyPath.Primary]: through the check inbound to the primary outbound
 * only (connect time; a warm spare must not pass a dead primary).
 * [VerifyPath.Spare]: the spare alone, one small request.
 * [VerifyPath.Normal]: the way apps go, spare included (only both dead matters).
 * Several checks may run at once (parallel connect).
 */
internal suspend fun ColituController.verifyTunnel(timeoutMs: Long = VERIFY_TIMEOUT_MS, path: VerifyPath = VerifyPath.Normal): Long {
    val result = CompletableDeferred<Long>()
    val id = synchronized(pendingVerifies) { ++verifyId }
    pendingVerifies[id] = result
    val content = when (path) {
        VerifyPath.Primary -> "$id,primary"
        VerifyPath.Spare -> "$id,spare"
        VerifyPath.Normal -> id.toString()
    }
    return try {
        MessageUtil.sendMsg2Service(getApplication(), AppConfig.MSG_COLITU_VERIFY, content)
        withTimeoutOrNull(timeoutMs) { result.await() } ?: -1L
    } finally {
        pendingVerifies.remove(id)
    }
}

/** Bytes the tunnel carried in the last 10 s (from the VPN process), null when unknown. */
internal suspend fun ColituController.recentTunnelBytes(): Long? {
    val result = CompletableDeferred<Long>()
    val id = synchronized(pendingVerifies) { ++verifyId }
    pendingIdle[id] = result
    return try {
        MessageUtil.sendMsg2Service(getApplication(), AppConfig.MSG_COLITU_IDLE, id.toString())
        withTimeoutOrNull(13_000L) { result.await() }?.takeIf { it >= 0 }
    } finally {
        pendingIdle.remove(id)
    }
}
