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
import com.v2ray.ang.colitu.app.ColituController.Companion.MID_SESSION_STALL_PENALTY_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.SPARE_WAIT_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.TEARDOWN_SETTLE_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.TRANSPORT_BUDGET_MS
import com.v2ray.ang.colitu.app.ColituController.SparePlan
import com.v2ray.ang.colitu.app.ColituController.StartOutcome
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

// ColituController: warm spare planning and swapping.
// Split out of ColituController.kt as extension functions; the state stays in the class.

/**
 * Automatic mode: the next server of the ranking that is not penalized
 * here; a manual choice keeps its location (spare on the same server).
 * No spare over a multihop route, while the exit IP rotates (VLESS only,
 * one node) or with the setting off.
 */
internal fun ColituController.planSpare(server: ColituServer, recovery: Boolean = false, recoveryNext: Pair<ColituServer, List<ColituVpnConfig>>? = null): SparePlan? {
    val off = when {
        !ColituUiMode.warmSpareActive(advancedMode, warmSpare) -> "setting off"
        server.isMultihop -> "multihop route"
        rotationActive -> "rotating exit"
        forcedProtocol(server) != null -> "whitelist connection"
        else -> null
    }
    if (off != null) {
        spareNone = off
        return null
    }
    spareNone = null
    val started = android.os.SystemClock.elapsedRealtime()
    // Recovery set: the API cannot be asked, so the set's next server is the spare.
    if (recovery) return recoveryNext?.let { SparePlan(it.first, it.second, null, started) } ?: SparePlan(server, null, null, started)
    if (!connectsAutomatically) return SparePlan(server, null, null, started)
    val other = ColituWarmSpare.spareServer(rankedServers, server.id, penalizedHere(networkKey, System.currentTimeMillis()))
        ?: return SparePlan(server, null, null, started)
    val fetch = viewModelScope.async {
        val result = safeCall { ColituServerRepository.fetchNodeCandidates(other.id) }
        val ms = android.os.SystemClock.elapsedRealtime() - started
        LogUtil.w(
            AppConfig.TAG,
            "Colitu: spare profile ${other.id.take(8)} " +
                (result.exceptionOrNull()?.let { "failed: ${it.message} ($ms ms)" } ?: "fetched in $ms ms (${result.getOrNull()?.size ?: 0} transports)") +
                if (ms > SPARE_WAIT_MS) ", after the start budget: cached for the next start" else "",
        )
        result.getOrNull()
    }
    return SparePlan(other, ColituServerRepository.cachedNodeCandidates(other.id), fetch, started)
}

/**
 * The spare for [primary]: the other transport family where possible
 * (ColituWarmSpare.spareTransport), never one that stalled on this
 * network; null when there is none or its profile is not there within
 * [SPARE_WAIT_MS] of the start of this server's connect.
 */
internal suspend fun ColituController.spareFor(plan: SparePlan?, primary: ColituVpnConfig, sameServer: List<ColituVpnConfig>): ColituVpnConfig? {
    if (plan == null) {
        LogUtil.w(AppConfig.TAG, "Colitu: warm spare none: ${spareNone ?: "no plan"}")
        return null
    }
    val other = if (plan.sameServer) null else when {
        plan.fetch?.isCompleted == true -> plan.fetch.await() ?: plan.cached
        plan.cached != null -> plan.cached
        else -> {
            val left = SPARE_WAIT_MS - (android.os.SystemClock.elapsedRealtime() - plan.startedAt)
            if (left > 0) withTimeoutOrNull(left) { plan.fetch?.await() } else null
        }
    }?.takeIf { it.isNotEmpty() }
    // The next server's profile is not there (yet): the same server's other family instead.
    val spareServer = if (other != null) plan.server else connectedServerFor(primary)
    val configs = other ?: sameServer
    val onSame = other == null
    val now = System.currentTimeMillis()
    val offeredSpare = configs.mapNotNull { it.protocolType }
    val deadHere = deadSpares.filter { it.first == spareServer.id }.mapTo(mutableSetOf()) { it.second }
    val stalled = ColituTransportOrder.effectiveStalled(
        offeredSpare,
        stalledTransports(spareServer.id) + memory.stalled(networkKey, spareServer.id, now),
        (if (onSame) stalledThisConnect else emptySet()) + deadHere,
    )
    val network = networkKey
    val worked = offeredSpare.filterTo(mutableSetOf()) { memory.workedOnNetwork(network, it, now) }
    val choice = ColituWarmSpare.spareChoice(
        primary.protocolType, offeredSpare, stalled, sameServer = onSame, hinted = hintedBlocked(now), worked = worked,
    )
    val protocol = choice?.first
    val chosen = protocol?.let { p -> configs.firstOrNull { it.protocolType == p } }
    if (chosen == null) {
        val why = if (!plan.sameServer && other == null) "next server's profile not ready, " else ""
        LogUtil.w(AppConfig.TAG, "Colitu: warm spare none: ${why}no other usable transport (offered ${configs.mapNotNull { it.protocolType }}, stalled $stalled)")
        return null
    }
    LogUtil.w(
        AppConfig.TAG,
        "Colitu: warm spare attached: ${if (onSame) "same server" else "next server ${spareServer.id.take(8)}"}/${chosen.protocolType} " +
            "(primary ${primary.protocolType}; spare reason: ${choice?.second}; proven here $worked; stalled $stalled; profile ${if (other == null) "same server" else if (plan.fetch?.isCompleted == true) "fetched" else "cached"})",
    )
    return chosen
}

/**
 * A new spare after [dead] died, by the spare rules: the dead spare's
 * server (other transports), then the next ranked server, then (or in
 * manual mode only) the primary's own server; profiles from the cache or
 * fetched. Null: nothing qualifies.
 */
internal suspend fun ColituController.replacementSpareFor(server: ColituServer, dead: Pair<ColituServer, String>): ColituVpnConfig? {
    val primary = connectedConfig ?: return null
    val now = System.currentTimeMillis()
    val network = networkKey
    val profiles = linkedMapOf<String, List<ColituVpnConfig>>()
    if (connectsAutomatically && !server.isMultihop) {
        val penalized = memory.penalized(network, now)
        val nextServer = rankedServers.firstOrNull { it.id != server.id && it.id != dead.first.id && it.id !in penalized }
        listOfNotNull(dead.first.takeIf { it.id != server.id }, nextServer).forEach { candidate ->
            val configs = ColituServerRepository.cachedNodeCandidates(candidate.id)
                ?: safeCall { ColituServerRepository.fetchNodeCandidates(candidate.id) }.getOrNull()
            configs?.takeIf { it.isNotEmpty() }?.let { profiles[candidate.id] = it }
        }
    }
    profiles[server.id] = connectedCandidates
    val options = profiles.map { (id, configs) ->
        ColituWarmSpare.SpareOption(
            serverId = id,
            sameServer = id == server.id,
            offered = configs.mapNotNull { it.protocolType },
            stalled = stalledTransports(id) + memory.stalled(network, id, now) + if (id == server.id) setOfNotNull(primary.protocolType) else emptySet(),
        )
    }
    val worked = XrayMobileAdapter.supportedProtocols.filterTo(mutableSetOf()) { memory.workedOnNetwork(network, it, now) }
    val (serverId, protocol, reason) = ColituWarmSpare.replacement(primary.protocolType, options, deadSpares, worked, hintedBlocked(now))
        ?: return null
    LogUtil.w(AppConfig.TAG, "Colitu: replacement spare $protocol on ${serverId.take(8)} (spare reason: $reason)")
    return profiles[serverId]?.firstOrNull { it.protocolType == protocol }
}

/**
 * Reloads the core with the same primary and [newSpare] (about a second
 * without traffic; only called while the tunnel is idle). As a connect
 * job, so the short stop is not taken for a drop; the status stays
 * "Connected". When the primary does not come back, a normal reconnect.
 */
internal fun ColituController.swapSpare(server: ColituServer, newSpare: ColituVpnConfig) {
    val primary = connectedConfig ?: return
    val candidates = connectedCandidates
    connectJob?.cancel()
    connectJob = viewModelScope.launch {
        val context = getApplication<Application>()
        if (serviceUp) {
            stopService(force = true, hold = true)
            delay(TEARDOWN_SETTLE_MS)
        }
        val begin = android.os.SystemClock.elapsedRealtime()
        val outcome = tryStart(
            context, server, listOf(primary), begin, fromCache = false, deadline = begin + TRANSPORT_BUDGET_MS,
            sameServer = candidates, forcedSpare = newSpare, quiet = true,
        )
        if (outcome != StartOutcome.Connected) {
            LogUtil.w(AppConfig.TAG, "Colitu: the primary did not come back after the spare swap, reconnecting")
            startConnectFlow(fresh = false, continuing = true)
        }
    }
}

/**
 * The primary [protocol] is dead but the spare carries the traffic: the
 * primary goes last on this server for the next connect and the spare's
 * transport (and server) becomes the remembered good one. Nothing
 * restarts now.
 */
internal fun ColituController.recordSpareCarrying(server: ColituServer, protocol: String, spare: Pair<ColituServer, String>) {
    val now = System.currentTimeMillis()
    LogUtil.w(AppConfig.TAG, "Colitu: $protocol is dead, the warm spare ${spare.second} carries the traffic; it leads the next connect")
    val proven = memory.workedOnNetwork(networkKey, protocol, now)
    store.encode(ColituTransportOrder.midSessionStallKey(server.id, protocol), now + ColituTransportOrder.midSessionPenaltyMs(proven, MID_SESSION_STALL_PENALTY_MS))
    memory.markStalled(networkKey, server.id, protocol, now, confirmed = protocol != "hysteria2")
    memory.recordSuccess(networkKey, spare.first.id, spare.second, now, goodServer = acAuto && !spare.first.isMultihop)
    saveMemory()
    udpStalled(protocol)
    if (protocol !in ColituNetworkHintsPolicy.UDP_TRANSPORTS) tcpFailedToo("$protocol died under the spare")
    observe(server, protocol, reachable = false, latencyMs = null)
    flushObservations()
}
