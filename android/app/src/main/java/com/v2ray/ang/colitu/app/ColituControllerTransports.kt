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
import com.v2ray.ang.colitu.app.ColituController.Companion.KEY_FP_STATE
import com.v2ray.ang.colitu.app.ColituController.Companion.MID_SESSION_STALL_PENALTY_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.MIN_TRANSPORT_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.MIN_VERIFY_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.PARALLEL_GRACE_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.TRANSPORT_BUDGET_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.VERIFY_TIMEOUT_MS
import com.v2ray.ang.colitu.app.ColituController.SparePlan
import com.v2ray.ang.colitu.app.ColituController.StartOutcome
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

// ColituController: transport order, fingerprints and per-network hints.
// Split out of ColituController.kt as extension functions; the state stays in the class.

internal fun ColituController.fpKey(serverId: String?, protocol: String?) = "$serverId|$protocol"

private fun ColituController.chosenFingerprint(protocol: String?): String? {
    if (protocol !in ColituFingerprint.TLS_TRANSPORTS) return null
    val policy = fpPolicy ?: return null
    val network = networkKey
    val deviceId = ColituTokenManager.getDeviceId().orEmpty()
    val entries = synchronized(fpState) { fpState.entries(network).toMap() }
    return ColituFingerprint.choose(policy, deviceId, network, entries, System.currentTimeMillis()).takeIf { it.isNotEmpty() }
}

/** [config] with this network's chosen fingerprint rendered in (TLS transports only); remembers what it carries. */
internal fun ColituController.withFingerprint(config: ColituVpnConfig): ColituVpnConfig {
    val fp = chosenFingerprint(config.protocolType) ?: return config
    val raw = config.rawConfig ?: return config
    fpUsed[fpKey(config.serverId, config.protocolType)] = fp
    return config.copy(rawConfig = XrayMobileAdapter.withFingerprint(raw, config.protocolType, fp))
}

private fun ColituController.saveFingerprints() {
    store.encode(KEY_FP_STATE, synchronized(fpState) { fpState.toJson() })
}

internal fun ColituController.fingerprintWorked(config: ColituVpnConfig) {
    val fp = fpUsed[fpKey(config.serverId, config.protocolType)] ?: return
    synchronized(fpState) { fpState.markOk(networkKey, fp, System.currentTimeMillis()) }
    saveFingerprints()
}

/**
 * Section 5: [config] was up but carried nothing. When that is a fingerprint-type failure (TCP reachable, the
 * server answers TLS, not an outage) the fingerprint is marked failed and true is returned when the next choice
 * differs: the caller retries the same transport on the same server.
 */
private fun ColituController.fingerprintRetry(actual: ColituServer, config: ColituVpnConfig, transportBegin: Long, deadline: Long): Boolean {
    val protocol = config.protocolType
    val fp = fpUsed[fpKey(config.serverId, protocol)] ?: return false
    if (serverOutageThisRound || deadline - android.os.SystemClock.elapsedRealtime() < MIN_TRANSPORT_MS) return false
    val tcpOk = roundProbe[protocol]?.let { it >= 0 } ?: true
    if (!ColituFingerprint.shouldRetry(protocol, tcpOk, tlsProbeResult[actual.id], fpRetriesThisConnect)) return false
    synchronized(fpState) { fpState.markFailed(networkKey, fp, System.currentTimeMillis()) }
    saveFingerprints()
    val next = chosenFingerprint(protocol)
    if (next == null || next == fp) return false
    // The failed fingerprint is its own connect event (the retry is another one, first_try false).
    if (ColituFeatures.fpEvents() && ColituMetrics.enabled) {
        acRecord(
            ColituAcEvents.connect(
                actual.id.takeIf { isNode(it) }, protocol, false, "TIMEOUT", android.os.SystemClock.elapsedRealtime() - transportBegin,
                firstTry = acFallbacks == 0 && !acTransportFallback && fpRetriesThisConnect == 0, auto = acAuto, engine = acEngine,
                fingerprint = fp,
            ),
        )
    }
    fpRetriesThisConnect++
    acTransportFallback = true
    LogUtil.w(AppConfig.TAG, "Colitu: $protocol fingerprint $fp carried nothing here (TCP and TLS answer); retrying with $next")
    return true
}

/**
 * Transports the panel hints as blocked on this network that this phone
 * did not see carry traffic here in the last 24 h, and UDP once it kept
 * stalling mid-session here: they go last, and the warm spare takes one
 * only when nothing else qualifies.
 */
/**
 * Servers the panel hints as blocked in this country (an address block),
 * except the last good one here: this phone's own success beats the hint.
 * Automatic mode treats them like servers that failed on this network
 * (last, still a fallback); a manual choice is untouched.
 */
private fun ColituController.hintedServers(network: String, now: Long): Set<String> {
    val hinted = ColituWhitelistRow.addressBlocked(servers, networkRecord?.blockedServersFor(clientNetwork, now).orEmpty(), whitelistMode)
    if (hinted.isEmpty()) return emptySet()
    return hinted - setOfNotNull(memory.lastGoodServer(network, now))
}

/** Penalized on this network: own failures plus [hintedServers]. */
internal fun ColituController.penalizedHere(network: String, now: Long): Set<String> = memory.penalized(network, now) + hintedServers(network, now)

/** Penalty times for ranking: hinted servers count as the oldest penalty, own penalties keep their time. */
internal fun ColituController.penaltyTimesHere(network: String, now: Long): Map<String, Long> =
    hintedServers(network, now).associateWith { 0L } + memory.penaltyTimes(network, now)

internal fun ColituController.hintedBlocked(now: Long = System.currentTimeMillis()): Set<String> {
    val blocked = networkRecord?.blockedFor(clientNetwork, now).orEmpty()
    val network = networkKey
    val udpDemoted = memory.udpDemoted(network, now)
    if (blocked.isEmpty() && !udpDemoted) return emptySet()
    return ColituNetworkHintsPolicy.demoted(blocked, udpDemoted) { memory.workedOnNetwork(network, it, now) }
}

/**
 * A UDP transport stopped carrying traffic mid-session on this network
 * ([paths] at once). After repeated ones UDP goes after the TCP
 * transports here (ColituConnectMemory.recordUdpStall), in automatic
 * and manual mode alike; a manual pick keeps its server.
 */
internal fun ColituController.udpStalled(protocol: String?, paths: Int = 1) {
    if (protocol !in ColituNetworkHintsPolicy.UDP_TRANSPORTS) return
    if (memory.recordUdpStall(networkKey, System.currentTimeMillis(), paths)) {
        LogUtil.w(
            AppConfig.TAG,
            "Colitu: UDP stalled ${ColituConnectMemory.UDP_STALLS_TO_DEMOTE}x within ${ColituConnectMemory.UDP_STALL_WINDOW_MS / 60_000} min on this network; " +
                "$protocol goes after the TCP transports here for ${ColituConnectMemory.UDP_DEMOTED_TTL_MS / 3_600_000} h",
        )
    }
    saveMemory()
}

/**
 * While UDP is put last on this network, a TCP transport stalled too, or
 * only UDP carried traffic in a connect: the network freezes TCP as well,
 * so UDP gets its place back (it at least lasted minutes).
 */
internal fun ColituController.tcpFailedToo(why: String) {
    if (!memory.liftUdpDemotion(networkKey, System.currentTimeMillis())) return
    LogUtil.w(AppConfig.TAG, "Colitu: $why while UDP was put last on this network; UDP goes back to its place")
    saveMemory()
}

/** The node a primary profile belongs to (for the same-server spare's memory). */
internal fun ColituController.connectedServerFor(config: ColituVpnConfig): ColituServer =
    servers.firstOrNull { it.id == config.serverId } ?: ColituServer(config.serverId, config.serverId, null, null, false, true)

internal suspend fun ColituController.fetchCandidates(server: ColituServer): Result<List<ColituVpnConfig>> =
    if (server.isMultihop) ColituServerRepository.fetchRouteCandidates(server.id) else ColituServerRepository.fetchConfigCandidates()

/** VLESS only while connecting over a multihop route or while the exit IP rotates; the other transports cannot be carried through the mesh. */
internal fun ColituController.restrictFor(server: ColituServer, configs: List<ColituVpnConfig>): List<ColituVpnConfig> =
    if (server.isMultihop || rotationActive) ColituMultihop.restrictToVless(configs) else configs

/**
 * The transport that last worked on this server and network first (no
 * probe), unless it is not Hysteria2 and Hysteria2 is on offer; otherwise
 * the probe decides. The rest follow in preference order; stalled ones last.
 */
internal suspend fun ColituController.orderForStart(server: ColituServer, configs: List<ColituVpnConfig>, probe: Boolean): List<ColituVpnConfig> {
    val now = System.currentTimeMillis()
    val network = networkKey
    // Transports that keep freezing right after the connect on this network go last; a
    // successful connect clears the stall marks, so they alone did not hold them back.
    val flapping = configs.mapNotNull { it.protocolType }.filterTo(mutableSetOf()) { flaps.isDemoted(network, server.id, it, now) }
    val autoAll = ColituFlapGuard.demotedLast(automaticOrderForStart(server, configs, probe)) { it.protocolType in flapping }
    forcedProtocol(server)?.let { forced ->
        // Whitelist: the operator holds new connections to the entry for minutes after a burst, so
        // attempts go one at a time with growing gaps (0, 30 s, 60 s, 120 s) until one connects.
        val wait = whitelistPacer.waitMs(android.os.SystemClock.elapsedRealtime())
        if (wait > 0) {
            LogUtil.w(AppConfig.TAG, "Colitu: whitelist attempt paced, waiting ${wait / 1000} s")
            delay(wait)
        }
        whitelistPacer.attempted(android.os.SystemClock.elapsedRealtime())
        LogUtil.w(AppConfig.TAG, "Colitu: whitelist connection, only $forced is tried on ${server.id.take(8)}")
        return ColituWhitelistRow.forcedOrder(autoAll) { it.protocolType }
    }
    val auto = ColituWhitelistRow.normalOrder(autoAll) { it.protocolType }
    if (flapping.isNotEmpty() && autoAll.isNotEmpty()) {
        LogUtil.w(AppConfig.TAG, "Colitu: dropped right after connecting here recently, tried last: $flapping")
    }
    val picked = preferredTransport.takeIf { it.isNotEmpty() } ?: return ac4First(server, auto, flapping)
    // A pick that stalled on this server and network (or keeps freezing here) is no longer forced first.
    val skip = stalledThisConnect + memory.stalled(network, server.id, now) + flapping
    val order = ColituTransportChoice.putFirst(auto, { it.protocolType }, picked, skip = skip)
    LogUtil.w(
        AppConfig.TAG,
        when {
            order.firstOrNull()?.protocolType == picked -> "Colitu: connection method picked by the user goes first: $picked"
            picked in skip -> "Colitu: connection method picked by the user ($picked) stalled on this server and network recently; automatic order"
            else -> "Colitu: connection method picked by the user ($picked) is not offered here; automatic order"
        },
    )
    return order
}

/**
 * The transport the model chose for [server] goes first, unless it stalled in this connect,
 * stalled on this network or is hinted as blocked here (then the automatic order stays).
 */
private fun ColituController.ac4First(server: ColituServer, order: List<ColituVpnConfig>, flapping: Set<String> = emptySet()): List<ColituVpnConfig> {
    val (id, protocol) = ac4Pick ?: return order
    if (id != server.id || protocol.isEmpty()) return order
    val now = System.currentTimeMillis()
    val skip = stalledThisConnect + memory.stalled(networkKey, server.id, now) + hintedBlocked(now) + flapping
    val result = ColituTransportChoice.putFirst(order, { it.protocolType }, protocol, skip)
    if (result.firstOrNull()?.protocolType != order.firstOrNull()?.protocolType) {
        LogUtil.w(AppConfig.TAG, "Colitu: transport chosen by the model goes first: $protocol")
    }
    return result
}

/**
 * The order for this connect; in the round probe ([probe]) the TLS ip_blocked check of the server
 * runs at the same time (spec TLS-PROBE-SPEC section 2): a blocked IP gets an empty order (no
 * transport is tried, no stall marks; [serverOutageThisRound] keeps the marks off and ends pending retries).
 */
private suspend fun ColituController.automaticOrderForStart(server: ColituServer, configs: List<ColituVpnConfig>, probe: Boolean): List<ColituVpnConfig> = coroutineScope {
    val blocked = if (probe) async { serverIpBlocked(server, configs) } else null
    val order = automaticOrderForStartUnchecked(server, configs, probe)
    if (blocked?.await() == true) {
        serverOutageThisRound = true
        LogUtil.w(AppConfig.TAG, "Colitu: ip_blocked ${server.id.take(8)}: TLS handshakes are reset on distinct ports; no transport of this server is tried")
        emptyList()
    } else {
        order
    }
}

/**
 * TLS-probes 2 endpoints of distinct ports (Reality, XHTTP, Trojan) of [server] outside the tunnel:
 * ip_blocked when at least 2 handshakes are reset. Then one probe event per probed port goes out. The ledger
 * of silent servers gets the server once, when the connect fails (whitelistLedger.add in the connect loop).
 */
private suspend fun ColituController.serverIpBlocked(server: ColituServer, configs: List<ColituVpnConfig>): Boolean {
    val network = networkKey
    tlsProbeResult.remove(server.id)
    // The TCP ping of this server timed out on this network: nothing to probe.
    pings[server.id]?.takeIf { it.fresh(network, System.currentTimeMillis()) && it.ms == null }?.let { return false }
    val endpoints = ColituIpBlock.pickEndpoints(configs.mapNotNull { ColituIpBlock.endpointOf(it.protocolType, it.rawConfig) })
    if (endpoints.size < ColituIpBlock.MAX_ENDPOINTS) return false
    // Bound to the physical network like the whitelist probes: with the tunnel up, no network means no probe.
    val outside = if (status == VpnStatus.Connected || serviceUp) outsideNetwork() ?: return false else null
    val outcomes = ColituTlsProbe.probeAll(
        endpoints.map { ColituTlsProbe.Target(it.host, it.port, it.sni) }, ColituTlsProbe.androidIo(outside), ColituIpBlock.CLASSIFIER_BUDGET_MS,
    )
    val blocked = ColituIpBlock.ipBlocked(outcomes.map { it.target.port to it.result })
    tlsProbeResult[server.id] = when {
        outcomes.any { it.result == ColituTlsProbe.Result.TlsRst } -> "tls_rst"
        outcomes.isNotEmpty() && outcomes.all { it.result == ColituTlsProbe.Result.Ok } -> "ok"
        else -> null
    }
    LogUtil.w(AppConfig.TAG, "Colitu: TLS probe ${server.id.take(8)} ${outcomes.map { "${it.target.port}=${it.result.wire}" }} blocked=$blocked")
    if (blocked) {
        outcomes.forEach { o ->
            val endpoint = endpoints.firstOrNull { it.port == o.target.port } ?: return@forEach
            acRecord(ColituAcEvents.tlsProbe(server.id, endpoint.protocol, o.result, o.ms, o.target.port, measure = false))
        }
    }
    return blocked
}

private suspend fun ColituController.automaticOrderForStartUnchecked(server: ColituServer, configs: List<ColituVpnConfig>, probe: Boolean): List<ColituVpnConfig> {
    val now = System.currentTimeMillis()
    serverOutageThisRound = false
    roundProbe = emptyMap()
    val hinted = hintedBlocked(now)
    // Hinted transports rank like stalled ones: last, and never the remembered shortcut.
    val remembered = stalledTransports(server.id) + memory.stalled(networkKey, server.id, now) + hinted
    val offered = configs.mapNotNull { it.protocolType }
    val stalled = ColituTransportOrder.effectiveStalled(offered, remembered, stalledThisConnect)
    if (stalled != remembered + stalledThisConnect) {
        val network = networkKey
        val worked = offered.filterTo(mutableSetOf()) { memory.workedOnNetwork(network, it, now) }
        // UDP put last on this network stays last: Hysteria2 always "worked" (it connects every time),
        // so the locked order led with it again.
        val order = ColituTransportOrder.udpLast(
            ColituTransportOrder.lockedOrder(configs, remembered, stalledThisConnect, worked),
            memory.udpDemoted(network, now),
        )
        LogUtil.w(
            AppConfig.TAG,
            "Colitu: stall marks cover (almost) every transport ($remembered): a network problem, ignored for this round; order ${order.mapNotNull { it.protocolType }}",
        )
        return order
    }
    val lastGood = memory.lastGoodTransport(networkKey, server.id, now)
    LogUtil.w(AppConfig.TAG, "Colitu: transports ${configs.mapNotNull { it.protocolType }} on ${networkKey.substringBefore('|')}, stalled $stalled (hinted $hinted), last good $lastGood")
    ColituTransportOrder.remembered(configs, lastGood, stalled)?.let { return it }
    // No memory of this network: what worked for most phones here goes first.
    if (ColituFeatures.hintedStart()) {
        val preferred = networkRecord?.preferredFor(clientNetwork, now).orEmpty()
        ColituNetworkHintsPolicy.hintedStart(configs, { it.protocolType }, preferred, stalled, lastGood) { ColituTransportOrder.byRank(it, stalled) }?.let {
            LogUtil.w(AppConfig.TAG, "Colitu: no memory of this network, starting with the hinted ${it.mapNotNull { c -> c.protocolType }}")
            return it
        }
    }
    if (!probe) return ColituTransportOrder.byRank(configs, stalled)
    phase = ConnectPhase.Probing
    val order = rank(configs, stalled)
    serverOutageThisRound = ColituTransportOrder.serverOutage(roundProbe) && deviceOnline()
    if (!serverOutageThisRound) return order
    // The transports whose port did not answer cannot connect either (about 7 s each): the round
    // gets back to Hysteria2 sooner.
    if (ColituFlapGuard.nothingCanConnect(order, { it.protocolType }, roundProbe)) {
        // No UDP transport to fall back on and no TCP port answered: each one would cost about
        // 8 s. Nothing to try; the connect moves on (and penalizes the server, see connectServer).
        LogUtil.w(AppConfig.TAG, "Colitu: server outage and no transport left to try on ${server.id.take(8)}; giving it up")
        return emptyList()
    }
    val reachable = ColituTransportOrder.withoutSilent(order, { it.protocolType }, roundProbe)
    val skipped = order.filter { it !in reachable }.mapNotNull { it.protocolType }
    LogUtil.w(
        AppConfig.TAG,
        "Colitu: no TCP transport of this server answers outside the tunnel while the phone is online: a server outage, " +
            "failed transports of this round are not marked${if (skipped.isNotEmpty()) "; skipped $skipped" else ""}",
    )
    return reachable
}

/**
 * On [serverId], every transport whose mid-session stall from
 * [watchTransport] is younger than [MID_SESSION_STALL_PENALTY_MS]. Stalls
 * found while connecting are in the per-network [memory].
 */
internal fun ColituController.stalledTransports(serverId: String): Set<String> {
    val now = System.currentTimeMillis()
    return XrayMobileAdapter.supportedProtocols.filterTo(mutableSetOf()) { protocol ->
        val key = ColituTransportOrder.midSessionStallKey(serverId, protocol)
        val until = store.decodeLong(key, 0L)
        val midSession = until > 0L && now < until
        if (until > 0L && !midSession) store.removeValueForKey(key)
        midSession
    }
}

internal fun ColituController.rankOf(protocol: String?, stalled: Set<String>) = ColituTransportOrder.rankOf(protocol, stalled)

/**
 * Starts the transports in [order] and checks real traffic through each;
 * "connected" is shown only once that check passed. A transport that
 * carries nothing while the phone itself is online is remembered as
 * stalled on this network. Later transports only start while [deadline]
 * leaves room; the first always gets its full try.
 */
internal suspend fun ColituController.tryStart(
    context: Application,
    server: ColituServer,
    order: List<ColituVpnConfig>,
    begin: Long,
    fromCache: Boolean,
    deadline: Long,
    spare: SparePlan? = null,
    sameServer: List<ColituVpnConfig> = order,
    forcedSpare: ColituVpnConfig? = null,
    quiet: Boolean = false,
): StartOutcome {
    var cameUp = false
    for ((attempt, config) in order.withIndex()) {
        if (attempt > 0 && deadline - android.os.SystemClock.elapsedRealtime() < MIN_TRANSPORT_MS) break
        phase = if (attempt == 0) ConnectPhase.Starting else ConnectPhase.Switching
        if (attempt > 0) showToast(ColituLoc["home.switchingTransport"], error = false)
        // A fingerprint retry runs this transport again on the same server (FP-SPEC section 5).
        var again: Boolean
        do {
        again = false
        // Parallel connect (happy eyeballs): the best two candidates start
        // together as primary and spare and are checked at the same time.
        val spareConfig = forcedSpare ?: spareFor(spare, config, sameServer)
        val transportBegin = android.os.SystemClock.elapsedRealtime()
        acNode = config.serverId.takeIf { isNode(it) }
        acProtocol = config.protocolType
        config.protocolType?.let { lmTried.getOrPut(server.id) { mutableSetOf() } += it }
        val guid = startCore(context, config, spareConfig) ?: if (engineNotStarted) return StartOutcome.EngineNotStarted else continue
        cameUp = true
        phase = ConnectPhase.Verifying
        // Start plus check within TRANSPORT_BUDGET_MS (per pair), never
        // below the minimum a QUIC/TLS handshake through the tunnel needs.
        val spent = android.os.SystemClock.elapsedRealtime() - transportBegin
        val budget = (TRANSPORT_BUDGET_MS - spent).coerceIn(MIN_VERIFY_MS, VERIFY_TIMEOUT_MS)
        val checkBegin = android.os.SystemClock.elapsedRealtime()
        // The method the user picked is not swapped out for a spare that answers first:
        // it gets its whole check (XHTTP's first request is slower than Hysteria2's).
        val picked = preferredTransport.isNotEmpty() && config.protocolType == preferredTransport
        val (primaryMs, spareMs) = verifyPair(budget, withSpare = spareConfig != null, primaryGraceMs = if (picked) budget else PARALLEL_GRACE_MS)
        val winner = ColituWarmSpare.parallelWinner(primaryMs, spareMs)
        LogUtil.w(
            AppConfig.TAG,
            "Colitu: parallel round: ${config.protocolType} vs ${spareConfig?.let { "${it.protocolType} on ${it.serverId.take(8)}" } ?: "none"} " +
                "→ winner ${winner.name.lowercase()} in ${android.os.SystemClock.elapsedRealtime() - checkBegin} ms",
        )
        // The route id stays the identity of a multihop choice (list marker, remembered transport).
        val actual = if (server.isMultihop) server else servers.firstOrNull { it.id == config.serverId } ?: server
        when (winner) {
            ColituWarmSpare.ParallelWinner.Primary -> {
                if (attempt > 0) acTransportFallback = true
                if (spareConfig != null && spareMs != null && spareMs < 0) {
                    // Known dead at once: noted, the spare probe replaces it later.
                    LogUtil.w(AppConfig.TAG, "Colitu: spare ${spareConfig.protocolType} failed its first check")
                }
                connected(actual, config, spareConfig, guid, primaryMs, begin, fromCache, sameServer, quiet)
                return StartOutcome.Connected
            }
            ColituWarmSpare.ParallelWinner.Spare -> {
                val newPrimary = requireNotNull(spareConfig)
                if (!deviceOnline()) return StartOutcome.Offline
                primaryFailed(actual, config, fromCache)
                // Roles swap: the passing spare becomes the primary (one quick
                // reload, nothing is open yet) with a new spare beside it.
                val newServer = servers.firstOrNull { it.id == newPrimary.serverId } ?: actual
                val newSpare = spareAfterSwap(newPrimary, sameServer, config)
                stopService(force = true, hold = true)
                if (attempt > 0) acTransportFallback = true
                val swappedGuid = startCore(context, newPrimary, newSpare) ?: if (engineNotStarted) return StartOutcome.EngineNotStarted else continue
                val delayMs = verifyTunnel(budget, VerifyPath.Primary)
                if (delayMs >= 0) {
                    LogUtil.w(AppConfig.TAG, "Colitu: roles swapped: ${newPrimary.protocolType} on ${newPrimary.serverId.take(8)} is the primary, spare ${newSpare?.protocolType ?: "none"}")
                    connected(newServer, newPrimary, newSpare, swappedGuid, delayMs, begin, fromCache, if (newServer.id == actual.id) sameServer else emptyList(), quiet)
                    return StartOutcome.Connected
                }
                LogUtil.w(AppConfig.TAG, "Colitu: ${newPrimary.protocolType} passed as spare but not as primary")
                stopService(force = true, hold = true)
            }
            ColituWarmSpare.ParallelWinner.None -> {
                LogUtil.w(AppConfig.TAG, "Colitu: ${config.protocolType} is up but carries no traffic")
                // fail() ends the hold.
                if (!deviceOnline()) return StartOutcome.Offline
                if (fingerprintRetry(actual, config, transportBegin, deadline)) {
                    again = true
                } else {
                    primaryFailed(actual, config, fromCache)
                    spareConfig?.let { failedSpare ->
                        failedSpare.protocolType?.let { protocol ->
                            deadSpares += failedSpare.serverId to protocol
                            if (failedSpare.serverId == actual.id) stalledThisConnect += protocol
                        }
                    }
                }
                stopService(force = true, hold = true)
            }
        }
        } while (again)
    }
    return StartOutcome.Failed(cameUp)
}

// ── ColituGecko as a protocol (Adaptive Connect: normal → Gecko → Whitelist → RU) ──
