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
import com.v2ray.ang.colitu.app.ColituController.Companion.ADBLOCK_PROBE_TIMEOUT_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.ADBLOCK_WATCH_TICK_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.AUTO_SWITCH_MIN_GAP_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.KNOWN_DEAD_SPARE_FAILURES
import com.v2ray.ang.colitu.app.ColituController.Companion.MID_SESSION_STALL_PENALTY_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.OBSERVATION_DELAY_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.RECONNECT_DELAYS_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.STALL_CONFIRM_INTERVAL_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.STALL_PROBE_FAILURES
import com.v2ray.ang.colitu.app.ColituController.Companion.STALL_PROBE_INTERVAL_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.STALL_PROBE_TIMEOUT_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.TCP_WATCH_FAST_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.TCP_WATCH_SLOW_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.WATCH_LATE_LOG_MS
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

// ColituController: watching the running tunnel and reconnecting after drops.
// Split out of ColituController.kt as extension functions; the state stays in the class.

/** Remembers one result for the panel's per-transport statistics (nodes only, never a route). */
internal fun ColituController.observe(server: ColituServer, protocol: String?, reachable: Boolean, latencyMs: Long?) {
    if (server.isMultihop || protocol.isNullOrBlank()) return
    val token = networkRecord?.tokenFor(clientNetwork, System.currentTimeMillis())
    observations += Triple(server.id, ColituObservation(protocol, reachable, latencyMs), token)
}

/**
 * Sends what was observed, one request per node, a few seconds after the
 * connect settled, on its own; a failure is dropped. Never blocks or
 * delays a connect.
 */
internal fun ColituController.flushObservations() {
    if (observations.isEmpty()) return
    val batch = observations.toList()
    observations.clear()
    viewModelScope.launch(Dispatchers.IO) {
        delay(OBSERVATION_DELAY_MS)
        batch.groupBy { it.first to it.third }.forEach { (key, items) ->
            val body = ColituNetworkHintsPolicy.observationBody(key.first, items.map { it.second }, key.second) ?: return@forEach
            runCatching { com.v2ray.ang.colitu.api.ColituApiClient.post("/client/protocol-observations", body) }
        }
    }
}

/**
 * The tunnel went down by itself (not the user, another VPN or the
 * plan): reconnect after [RECONNECT_DELAYS_MS], then show the error.
 * [unprotected]: no interface is left that could hold the traffic back, so
 * the first reconnect does not wait.
 */
internal fun ColituController.onUnexpectedDrop(unprotected: Boolean = false) {
    if (userStopped || denial != null || planRequired || devicePause != null) return
    LogUtil.w(AppConfig.TAG, "Colitu: the tunnel dropped by itself, reconnecting")
    ColituMetrics.count("unexpected_disconnects")
    val up = acConnected
    acConnected = null
    if (up != null) {
        val minutes = (android.os.SystemClock.elapsedRealtime() - up.third) / 60_000
        // The reason of a drop is not known; with no network under the VPN it is that.
        acRecord(ColituAcEvents.drop(up.first, up.second, if (networkLink == "none") "no_network" else "other", minutes))
    }
    beginMetricRecovery(android.os.SystemClock.elapsedRealtime(), protocol = null, detected = false, nodeId = up?.first, failedProtocol = up?.second)
    reconnectAttempt = 0
    resumeOnNetwork = false
    if (!scheduleReconnect(atOnce = unprotected)) showToast(ColituLoc["info.disconnected"], error = false)
}

/** Starts the next automatic reconnect after its delay; false once they are used up. */
internal fun ColituController.scheduleReconnect(atOnce: Boolean = false): Boolean {
    val wait = RECONNECT_DELAYS_MS.getOrNull(reconnectAttempt)?.let { if (atOnce) 0L else it } ?: return false
    reconnectAttempt++
    verifyJob?.cancel()
    // Per attempt, as in startConnectFlow: left set from the attempt before, an ordinary start
    // failure of this one ended the connect at once as "engine not started" (no other
    // transport or server tried).
    engineNotStarted = false
    // What stalled in this connect stays last (it is cleared once a connect succeeds).
    reconnecting = true
    userStopped = false
    cancelledStart = false
    status = VpnStatus.Connecting
    phase = ConnectPhase.Reconnecting
    error = null
    connectJob?.cancel()
    connectJob = viewModelScope.launch {
        // Held while the app says "reconnecting": the traffic waits instead of leaving unprotected.
        // The VPN service ends a hold nobody follows up after a minute by itself.
        stopService(hold = true)
        delay(wait)
        if (!deviceOnline()) {
            stopService()
            flushObservations()
            // Nothing to learn while the phone is offline; the network callback resumes.
            reconnecting = false
            resumeOnNetwork = true
            status = VpnStatus.Disconnected
            phase = ConnectPhase.Idle
            error = failureMessage("network_error")
            return@launch
        }
        try {
            runConnect()
        } finally {
            flushObservations()
        }
    }
    return true
}

/**
 * Y20: while ad blocking is on, checks that its DNS servers still answer,
 * through the tunnel's SOCKS inbound like the apps' own traffic. A dead
 * resolver takes every name lookup down ("VPN on, internet gone"), so after
 * [ColituAdBlockHealth.MISSES_TO_PAUSE] silent checks (the tunnel itself
 * working) ad blocking pauses and the tunnel is rebuilt with normal DNS;
 * a recheck every 10 minutes brings it back. Nothing of the user's lookups
 * is sent or logged: the question is always example.com.
 */
internal suspend fun ColituController.watchAdBlockDns(serverId: String) {
    val health = ColituAdBlock.health
    while (connected && connectedServerId == serverId) {
        delay(ADBLOCK_WATCH_TICK_MS)
        if (!connected || connectedServerId != serverId) return
        if (!ColituAdBlock.enabled) continue
        if (!health.due(android.os.SystemClock.elapsedRealtime())) continue
        // Offline, Doze or a network change: a silent resolver would say nothing.
        if (underlyingNetworks() == null || deviceIdle()) continue
        val proxy = ColituLocalProxy.activeTunnel() ?: continue
        val answered = ColituAdBlock.anyServerAnswers(ColituAdBlock.dohServers, proxy, ADBLOCK_PROBE_TIMEOUT_MS)
        if (!connected || connectedServerId != serverId) return
        // A dead tunnel is watchTransport's: only a working tunnel makes a silent resolver count.
        if (!answered && verifyTunnel(STALL_PROBE_TIMEOUT_MS) < 0) continue
        if (!answered && !health.paused) {
            LogUtil.w(AppConfig.TAG, "Colitu: ad-blocking DNS did not answer (${health.missCount + 1}/${ColituAdBlockHealth.MISSES_TO_PAUSE})")
        }
        when (health.record(answered, android.os.SystemClock.elapsedRealtime())) {
            ColituAdBlockChange.Paused -> {
                LogUtil.w(AppConfig.TAG, "Colitu: ad blocking paused: its DNS servers stopped answering, reconnecting with normal DNS")
                adBlockPaused = true
                showToast(ColituLoc["warn.adBlockPaused"], error = true)
                startConnectFlow()
                return
            }
            ColituAdBlockChange.Resumed -> {
                LogUtil.w(AppConfig.TAG, "Colitu: ad-blocking DNS answers again, reconnecting with ad blocking")
                adBlockPaused = false
                showToast(ColituLoc["info.adBlockBack"], error = false)
                startConnectFlow()
                return
            }
            ColituAdBlockChange.None -> Unit
        }
    }
}

/**
 * The tunnel can stop carrying traffic after the connect check passed:
 * Russian mobile networks throttle a long-lived UDP flow (Hysteria2), and
 * DPI freezes TCP flows to a server once it has seen a few kilobytes
 * (Reality/XHTTP "connected but nothing loads"). Runs in [verifyJob] (so
 * every connect, switch and disconnect stops it): a real request through
 * the tunnel (spare included: only both paths dead counts) every
 * [STALL_PROBE_INTERVAL_MS], for TCP transports only during the first
 * [TCP_WATCH_FAST_MS] and then every [TCP_WATCH_SLOW_MS]; after
 * [STALL_PROBE_FAILURES] misses in a row while the phone itself is online
 * on an unchanged network, [protocol] goes last on this server for
 * [MID_SESSION_STALL_PENALTY_MS] (a TCP one also stalls on this network in
 * the memory) and the same server is reconnected on the next transport,
 * silently. Within [AUTO_SWITCH_MIN_GAP_MS] of such a switch the transport just left goes last
 * again; with no other transport on offer see [ColituTransportOrder.stallMove].
 */
internal suspend fun ColituController.watchTransport(server: ColituServer, protocol: String) {
    var failures = 0
    // Elapsed time of the first missed probe of the current streak (statistics: failure time).
    var firstMissAt = 0L
    // With a warm spare: misses of the primary alone while the normal
    // path (balancer, i.e. the spare) still works.
    var primaryMisses = 0
    var primaryRecorded = false
    val spare = attachedSpare
    // Spare health: checked alone every spareProbeIntervalMs while the primary is healthy.
    var spareMisses = 0
    var spareDead = false
    var nextSpareProbeAt = android.os.SystemClock.elapsedRealtime() + ColituWarmSpare.spareProbeIntervalMs(spare?.second)
    var replacementSpare: ColituVpnConfig? = null
    var lastDeferral: String? = null
    var swapDeferredSince = 0L
    var lastNetworks: Set<String>? = null
    // After a network change the next probe comes at the fast pace, not
    // TCP_WATCH_SLOW_MS later (Wi-Fi rejoined after sleep, mobile data back).
    var recheckSoon = false
    // A nudge from before this watch (an earlier session) says nothing about it.
    watchNudge.tryReceive()
    val started = android.os.SystemClock.elapsedRealtime()
    while (connected && transport == protocol && connectedServerId == server.id) {
        val fast = protocol == "hysteria2" || android.os.SystemClock.elapsedRealtime() - started < TCP_WATCH_FAST_MS || failures > 0 || recheckSoon
        recheckSoon = false
        // A miss waiting for confirmation is checked again after a second: an outage is called
        // about 10 s after it is first seen instead of 20-30 s (5 s pace, probes in turn).
        val confirming = ColituTransportOrder.confirmingMiss(failures, if (spareDead) KNOWN_DEAD_SPARE_FAILURES else STALL_PROBE_FAILURES) ||
            (!primaryRecorded && ColituTransportOrder.confirmingMiss(primaryMisses, STALL_PROBE_FAILURES))
        val pause = ColituTransportOrder.watchDelayMs(confirming, fast, STALL_CONFIRM_INTERVAL_MS, STALL_PROBE_INTERVAL_MS, TCP_WATCH_SLOW_MS)
        val sleptFrom = android.os.SystemClock.elapsedRealtime()
        // The app coming to the front (onForeground) cuts the wait short:
        // the tunnel may have died while the phone slept, and until it is
        // replaced the app's own API calls fail too ("can't reach Colitu").
        withTimeoutOrNull(pause) { watchNudge.receive() }
        // This watcher runs in the app's process: while the system keeps it frozen
        // in the background (or the CPU sleeps) a stall is only seen once it runs
        // again. The warm spare inside the core does not wait for it.
        val late = android.os.SystemClock.elapsedRealtime() - sleptFrom - pause
        if (late >= WATCH_LATE_LOG_MS) {
            val restart = ColituTransportOrder.restartStreakAfterPause(late, WATCH_LATE_LOG_MS, failures + primaryMisses)
            LogUtil.w(AppConfig.TAG, "Colitu: stall watch was paused ${late / 1000} s (app process frozen or asleep)${if (restart) " during a miss streak: checking again now, streak restarted" else ""}")
            // The misses before the freeze and their first-miss time are stale: this round's
            // probe starts a new streak, so detect_ms is not inflated by the freeze.
            if (restart) {
                failures = 0
                if (!primaryRecorded) primaryMisses = 0
                firstMissAt = 0L
            }
        }
        if (!connected || transport != protocol || connectedServerId != server.id) return
        val networks = underlyingNetworks()
        // Offline, airplane mode, Doze or a network change in progress:
        // the misses would say nothing about the transport.
        if (networks == null || networks != lastNetworks || deviceIdle()) {
            // A network that is new (not the first look) is probed again soon.
            recheckSoon = lastNetworks != null && networks != null && networks != lastNetworks
            lastNetworks = networks
            failures = 0
            continue
        }
        // Both paths at once: in turn a dead primary cost one more timeout per round.
        val (primaryOk, normalOk) = if (spare == null) {
            false to (verifyTunnel(STALL_PROBE_TIMEOUT_MS) >= 0)
        } else coroutineScope {
            val primary = async { verifyTunnel(STALL_PROBE_TIMEOUT_MS, VerifyPath.Primary) >= 0 }
            val normal = async { verifyTunnel(STALL_PROBE_TIMEOUT_MS) >= 0 }
            val p = primary.await()
            p to (p || normal.await())
        }
        if (spare != null && primaryOk) {
            val tick = android.os.SystemClock.elapsedRealtime()
            if (!spareDead && tick >= nextSpareProbeAt) {
                nextSpareProbeAt = tick + ColituWarmSpare.spareProbeIntervalMs(spare.second)
                val spareOk = verifyTunnel(STALL_PROBE_TIMEOUT_MS, VerifyPath.Spare) >= 0
                LogUtil.w(AppConfig.TAG, "Colitu: spare probe ${if (spareOk) "ok" else "miss"} (${spare.second} on ${spare.first.id.take(8)})")
                spareMisses = if (spareOk) 0 else spareMisses + 1
                if (spareMisses >= ColituWarmSpare.SPARE_PROBE_MISSES && deviceOnline()) {
                    spareDead = true
                    deadSpares += spare.first.id to spare.second
                    memory.markStalled(networkKey, spare.first.id, spare.second, System.currentTimeMillis(), confirmed = false)
                    saveMemory()
                    udpStalled(spare.second)
                    replacementSpare = replacementSpareFor(server, spare)
                    if (replacementSpare == null) LogUtil.w(AppConfig.TAG, "Colitu: spare ${spare.second} is dead and nothing can replace it; keeping it")
                }
            }
            val next = replacementSpare
            if (next != null) {
                if (swapDeferredSince == 0L) swapDeferredSince = tick
                val deferral = ColituWarmSpare.swapDeferral(recentTunnelBytes(), tick - swapDeferredSince)
                if (deferral == null) {
                    LogUtil.w(AppConfig.TAG, "Colitu: spare replaced: ${spare.second} on ${spare.first.id.take(8)} → ${next.protocolType} on ${next.serverId.take(8)} (spare probe missed ${ColituWarmSpare.SPARE_PROBE_MISSES}x, waited ${(tick - swapDeferredSince) / 1000} s)")
                    swapSpare(server, next)
                    return
                }
                // Logged once per reason, not once per probe with the byte count.
                val reason = deferral.substringBefore(" (")
                if (reason != lastDeferral) LogUtil.w(AppConfig.TAG, "Colitu: spare swap deferred: $deferral")
                lastDeferral = reason
            }
        }
        // The spare is known dead: a dead primary means a reconnect right away, not after the usual misses.
        if (spareDead && !primaryOk && !normalOk) {
            if (failures == 0) firstMissAt = android.os.SystemClock.elapsedRealtime()
            if (++failures >= KNOWN_DEAD_SPARE_FAILURES && deviceOnline()) {
                LogUtil.w(AppConfig.TAG, "Colitu: $protocol died while the spare is known dead, reconnecting")
                udpStalled(protocol)
                leaveServerIfBothDead(server, bothPathsDead = true)
                stalledThisConnect += protocol
                observe(server, protocol, reachable = false, latencyMs = null)
                flushObservations()
                beginMetricRecovery(firstMissAt, protocol, detected = true, nodeId = server.id.takeIf { isNode(it) })
                startConnectFlow(fresh = false, continuing = true)
                return
            }
            continue
        }
        var action = ColituTransportOrder.watchAction(spare != null, primaryOk, normalOk)
        // The miss that would end in a reconnect: the spare is probed alone once first.
        if (action == ColituTransportOrder.WatchAction.BothDead && spare != null && failures + 1 >= STALL_PROBE_FAILURES) {
            val spareOk = verifyTunnel(STALL_PROBE_TIMEOUT_MS, VerifyPath.Spare) >= 0
            action = ColituTransportOrder.confirmBothDead(action, spareOk)
            if (spareOk) LogUtil.w(AppConfig.TAG, "Colitu: both paths missed but the spare ${spare.second} answered alone: no reconnect")
            if (!connected || transport != protocol || connectedServerId != server.id) return
        }
        when (action) {
            ColituTransportOrder.WatchAction.Fine -> {
                failures = 0
                primaryMisses = 0
                continue
            }
            ColituTransportOrder.WatchAction.SpareCarries -> {
                failures = 0
                // The spare carries the traffic: no reconnect, only the next
                // connect starts on the spare's transport instead.
                if (spare != null && ++primaryMisses >= STALL_PROBE_FAILURES && !primaryRecorded && deviceOnline()) {
                    primaryRecorded = true
                    recordSpareCarrying(server, protocol, spare)
                    noteFlap(server, protocol, android.os.SystemClock.elapsedRealtime() - started, "the warm spare took over")
                }
                continue
            }
            ColituTransportOrder.WatchAction.BothDead -> Unit
        }
        if (failures == 0) firstMissAt = android.os.SystemClock.elapsedRealtime()
        if (++failures < STALL_PROBE_FAILURES) continue
        if (!connected || underlyingNetworks() != lastNetworks) {
            failures = 0
            continue
        }
        val now = android.os.SystemClock.elapsedRealtime()
        val nothingElse = offeredTransports.isNotEmpty() && offeredTransports.none { it != protocol }
        val inGap = lastAutoSwitchAt > 0L && now - lastAutoSwitchAt < AUTO_SWITCH_MIN_GAP_MS
        val spareOnOtherServer = spare != null && spare.first.id != server.id
        val automatic = connectsAutomatically && !server.isMultihop
        val move = ColituTransportOrder.stallMove(nothingElse, automatic, inGap, spareOnOtherServer)
        // Inside the gap the misses keep counting, so the reconnect happens as
        // soon as the gap ends instead of after three more misses.
        if (move == ColituTransportOrder.StallMove.Wait) continue
        if (!deviceOnline()) continue
        failures = 0
        noteFlap(server, protocol, now - started, "it stopped carrying traffic")
        val previousSwitchAt = lastAutoSwitchAt
        val switchedFrom = lastAutoSwitchFrom
        lastAutoSwitchAt = now
        lastAutoSwitchFrom = server.id to protocol
        if (move != ColituTransportOrder.StallMove.SwitchTransport) {
            // The only transport on offer carried nothing: no other transport to move to.
            udpStalled(protocol)
            if (move == ColituTransportOrder.StallMove.NextServer) {
                memory.penalize(networkKey, server.id, System.currentTimeMillis())
                saveMemory()
                LogUtil.w(AppConfig.TAG, "Colitu: $protocol, the only transport of ${server.id.take(8)}, stalled mid-session; penalized for 30 minutes, the reconnect starts on the next server")
            } else {
                LogUtil.w(AppConfig.TAG, "Colitu: $protocol, the only transport of ${server.id.take(8)}, stalled mid-session; reconnecting the same server")
            }
            observe(server, protocol, reachable = false, latencyMs = null)
            flushObservations()
            // Not a transport switch: the transport stays the same.
            beginMetricRecovery(firstMissAt, null, detected = true, nodeId = server.id.takeIf { isNode(it) }, failedProtocol = protocol)
            startConnectFlow(fresh = false, continuing = true)
            return
        }
        // Inside the gap after a switch the transport just left goes last again: no switching straight back.
        ColituTransportOrder.avoidAfterSwitch(inGap, switchedFrom?.second, switchedFrom?.first, server.id, protocol)?.let {
            LogUtil.w(AppConfig.TAG, "Colitu: $protocol stalled ${(now - previousSwitchAt) / 1000} s after a switch from $it; $it stays last")
            stalledThisConnect += it
        }
        val wallNow = System.currentTimeMillis()
        val proven = memory.workedOnNetwork(networkKey, protocol, wallNow)
        // A UDP primary and a UDP spare (another server) dying together is the
        // network throttling UDP, not the server: the transport is marked, the
        // server kept, and the reconnect moves to TCP.
        val udpPair = ColituTransportOrder.udpPair(protocol, spare?.second)
        val bothPathsDead = spare != null && !udpPair
        if (!bothPathsDead) udpStalled(protocol, paths = if (udpPair) 2 else 1)
        if (protocol !in ColituNetworkHintsPolicy.UDP_TRANSPORTS) tcpFailedToo("$protocol stalled mid-session")
        if (ColituTransportOrder.markTransportAfterStall(online = true, bothPathsDead)) {
            LogUtil.w(AppConfig.TAG, "Colitu: $protocol stalled mid-session ($STALL_PROBE_FAILURES probes failed, ${(now - started) / 1000} s after connect${if (proven) ", proven here: short penalty" else ""}), switching transport")
            store.encode(
                ColituTransportOrder.midSessionStallKey(server.id, protocol),
                wallNow + ColituTransportOrder.midSessionPenaltyMs(proven, MID_SESSION_STALL_PENALTY_MS),
            )
            // Tentative: confirmed only when the reconnect finds another transport that works.
            // Hysteria2 too: on networks that drop UDP it otherwise led every new server again.
            memory.markStalled(networkKey, server.id, protocol, System.currentTimeMillis(), confirmed = false)
            saveMemory()
        } else {
            // Primary and spare (another transport) died together: the server or the path to it.
            // Marking the transport put the worst one first once the outage ended.
            LogUtil.w(AppConfig.TAG, "Colitu: $protocol and the warm spare carried nothing together (${(now - started) / 1000} s after connect); the transport is not marked, reconnecting")
        }
        // A spare on another server dying at the same time points at the phone's network
        // (or a frozen app), not at this server: it is kept.
        leaveServerIfBothDead(server, bothPathsDead, spareOnOtherServer)
        stalledThisConnect += protocol
        observe(server, protocol, reachable = false, latencyMs = null)
        flushObservations()
        beginMetricRecovery(firstMissAt, protocol, detected = true, nodeId = server.id.takeIf { isNode(it) })
        // Cancels this job; the cached profile starts the next transport right away.
        startConnectFlow(fresh = false, continuing = true)
        return
    }
}

/**
 * Primary and warm spare both carried nothing while the phone is online: in automatic mode the
 * server is penalized (30 min, this network), so the reconnect starts on the next ranked server
 * instead of this server's other transports. A picked server is kept. Same rule as Windows/Linux.
 */
private suspend fun ColituController.leaveServerIfBothDead(server: ColituServer, bothPathsDead: Boolean, spareOnOtherServer: Boolean = false) {
    if (bothPathsDead && spareOnOtherServer) {
        LogUtil.w(AppConfig.TAG, "Colitu: both paths died, the spare on another server too: the network, not ${server.id.take(8)}; server kept")
    }
    if (!ColituTransportOrder.leaveServerWhenBothDead(connectsAutomatically && !server.isMultihop, deviceOnline(), bothPathsDead, spareOnOtherServer)) return
    memory.penalize(networkKey, server.id, System.currentTimeMillis())
    saveMemory()
    LogUtil.w(AppConfig.TAG, "Colitu: both paths died on ${server.id.take(8)}; penalized for 30 minutes, the reconnect starts on the next server")
}
