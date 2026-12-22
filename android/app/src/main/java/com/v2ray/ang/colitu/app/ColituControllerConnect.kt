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
import com.v2ray.ang.colitu.app.ColituController.Companion.API_NETWORK_FAILURES
import com.v2ray.ang.colitu.app.ColituController.Companion.CONNECT_BUDGET_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.GECKO_AFTER_CODES
import com.v2ray.ang.colitu.app.ColituController.Companion.KEY_PREFERRED_TRANSPORT
import com.v2ray.ang.colitu.app.ColituController.Companion.KEY_SYNCED_SERVER
import com.v2ray.ang.colitu.app.ColituController.Companion.MAX_SERVERS_PER_CONNECT
import com.v2ray.ang.colitu.app.ColituController.Companion.MIN_TRANSPORT_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.PENDING_RETRY_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.PENDING_SETTLE_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.PREVIOUS_FLOW_WAIT_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.SERVER_BUDGET_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.SPARE_WAIT_MS
import com.v2ray.ang.colitu.app.ColituController.Companion.TEARDOWN_SETTLE_MS
import com.v2ray.ang.colitu.app.ColituController.ServerOutcome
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

// ColituController: the connect flow: server order, recovery set, one server.
// Split out of ColituController.kt as extension functions; the state stays in the class.

internal fun ColituController.connect(): ToggleResult {
    if (planRequired) {
        showToast(ColituLoc["err.noPlan"], error = true)
        return ToggleResult.PlanRequired
    }
    denial?.let {
        error = colituErrorMessage(it)
        showToast(error!!, error = true)
        return ToggleResult.Ignored
    }
    if (VpnService.prepare(getApplication()) != null) {
        _permissionRequests.tryEmit(Unit)
        return ToggleResult.NeedsPermission
    }
    beginMetricAttempt()
    startConnectFlow()
    return ToggleResult.Started
}

internal fun ColituController.startConnectFlow(fresh: Boolean = false, continuing: Boolean = false) {
    // Who asked (the caller's method), for the log: repeated starts are visible by their source.
    val reason = Throwable().stackTrace.getOrNull(1)?.methodName ?: "?"
    val target = "${if (autoSelection) "auto" else selectedServerId.orEmpty()}|wl=${whitelistRowId.orEmpty()}|m=$preferredTransport|f=$fresh|c=$continuing"
    val running = connectJob?.isActive == true
    if (!connectGate.shouldStart(target, android.os.SystemClock.elapsedRealtime(), running)) {
        LogUtil.w(AppConfig.TAG, "Colitu: connect flow: $reason folded into the one already running")
        return
    }
    LogUtil.w(AppConfig.TAG, "Colitu: connect flow: $reason")
    offerFastest = false
    offerAutoProtocol = false
    attachedSpare = null
    lmTried.clear()
    engineNotStarted = false
    if (!continuing) {
        ac4Pick = null
        deadSpares.clear()
        stalledThisConnect.clear()
        freshFailedThisConnect.clear()
        reconnecting = false
        reconnectAttempt = 0
        resumeOnNetwork = false
    } else {
        // A recovery the watcher started: when it fails, the automatic
        // reconnects follow (fail() → scheduleReconnect) instead of the
        // tunnel staying down until the user taps again.
        reconnecting = true
        reconnectAttempt = 0
    }
    // cancelAndJoin: the previous flow is fully gone before this one starts (two runConnect never overlap).
    val previous = connectJob
    previous?.cancel()
    verifyJob?.cancel()
    userStopped = false
    cancelledStart = false
    connectJob = viewModelScope.launch {
        // Bounded: a previous flow stuck in a native call must not keep the new one from starting.
        if (previous != null) withTimeoutOrNull(PREVIOUS_FLOW_WAIT_MS) { previous.join() }
        try {
            runConnect(fresh)
        } finally {
            flushObservations()
        }
    }
}

/**
 * Connects to the effective server; in automatic mode, when every
 * transport of it failed, it is penalized on this network and the next
 * ranked server follows (at most [MAX_SERVERS_PER_CONNECT], within
 * [CONNECT_BUDGET_MS]). A manual choice or a route is never switched.
 */
internal suspend fun ColituController.runConnect(fresh: Boolean = false) {
    val context = getApplication<Application>()
    val begin = android.os.SystemClock.elapsedRealtime()
    status = VpnStatus.Connecting
    phase = ConnectPhase.Preparing
    error = null
    ColituServerRepository.clearConfigUnreachable()
    acEngine = null
    fpRetriesThisConnect = 0
    geckoTried = false
    ColituGeckoProtocol.prepare()
    if (preferredTransport == ColituGeckoRules.PROTOCOL && ColituGeckoProtocol.offer == ColituGeckoOffer.NotOffered) {
        // 404: Gecko is not offered to this account any more, the picker no longer lists it.
        LogUtil.w(AppConfig.TAG, "Colitu: ColituGecko is no longer offered; the pick is back to automatic")
        preferredTransport = ""
        store.encode(KEY_PREFERRED_TRANSPORT, "")
    }
    if (ColituGeckoRules.pickApplies(preferredTransport, whitelistRowSelected = whitelistRowId != null)) {
        // Picked by hand: Gecko-only, whatever normal server is selected; on failure the connect error, never another protocol.
        // A Whitelist row is not a normal server: it connects through its whitelist exit (the pick stays for later).
        acAuto = false
        acFallbacks = 0
        acTransportFallback = false
        connectGecko(context, begin, manual = true)?.let { code ->
            fail(code)
            // The pick is kept (no silent fall-back): the notice offers the automatic choice in one tap.
            offerAutoProtocol = true
        }
        return
    }
    var server = effectiveServer
    if (server == null) {
        // No server list (the API was blocked from the start): the recovery set may still carry the connect.
        if (ColituFeatures.recoverySet() && servers.isEmpty() && connectsAutomatically) {
            // Nothing on the device ordered it: the servers and their order are the panel's.
            acAuto = true
            acEngine = ColituAcEvents.ENGINE_PANEL
            safeCall { ColituServerRepository.fetchConfigCandidates() }
            if (apiUnreachable(null) && connectViaRecoverySet(context, emptyList(), begin, connectsAutomatically)) return
        }
        if (connectsAutomatically && geckoAfter(context, begin, ColituGeckoRules.STEP_NORMAL)) return
        fail(if (servers.isEmpty()) "NO_SERVERS" else "NO_SERVER_SELECTED")
        return
    }
    val automatic = autoSelection && !server.isMultihop
    acAuto = automatic
    acFallbacks = 0
    acTransportFallback = false
    // Whitelist mode: Gecko-only goes before the whitelist rows (Adaptive Connect: normal → Gecko → Whitelist → RU).
    if (automatic && ColituGeckoRules.firstStep(whitelistMode, geckoUsable()) == ColituGeckoRules.STEP_GECKO && deviceOnline()) {
        if (connectGecko(context, begin, manual = false) == null) return
    }
    // Automatic: this connect's order (engine, else the app's), its first server and its fallbacks.
    var order = if (automatic) connectOrder(context) else rankedServers
    if (automatic) {
        server = order.firstOrNull() ?: server
        acChoice(server)
    }
    var connectDeadline = begin + CONNECT_BUDGET_MS
    var maxServers = MAX_SERVERS_PER_CONNECT
    val failed = mutableListOf<String>()
    var cameUp = false
    var recoveryTried = false
    // Every way an automatic connect ends in failure goes through here: the recovery set gets one run first.
    suspend fun giveUp(code: String?) {
        val unreachable = automatic && apiUnreachable(code)
        if (ColituFeatures.recoveryAtGiveUp(automatic, unreachable, recoveryTried)) {
            recoveryTried = true
            if (connectViaRecoverySet(context, failed, begin, automatic)) return
        } else if (automatic && ColituFeatures.recoverySet()) {
            LogUtil.w(AppConfig.TAG, "Colitu: recovery set not tried (API unreachable: $unreachable, already tried: $recoveryTried)")
        }
        // Every normal server and transport failed: the Gecko step (once per connect, not while cooling down).
        if (automatic && !engineNotStarted && (code in GECKO_AFTER_CODES || unreachable) &&
            geckoAfter(context, begin, ColituGeckoRules.STEP_NORMAL)
        ) return
        fail(if (engineNotStarted) ColituEngineStart.ENGINE_NOT_STARTED else code)
    }
    while (server != null) {
        val serverDeadline = if (automatic) minOf(android.os.SystemClock.elapsedRealtime() + SERVER_BUDGET_MS, connectDeadline) else connectDeadline
        when (val outcome = connectServer(context, server, fresh, begin, serverDeadline)) {
            ServerOutcome.Connected -> return
            is ServerOutcome.Fatal -> {
                giveUp(outcome.code)
                return
            }
            is ServerOutcome.Failed -> {
                cameUp = cameUp || outcome.cameUp
                if (!deviceOnline()) {
                    giveUp("network_error")
                    return
                }
                lmServerFailed(server.id)
                whitelistLedger.add(networkKey, server.id, ColituRussianServers.countries(server).first)
                // A picked server is never left, so it is not penalized either, except in a
                // server outage (no port answered): then the reconnects and Adaptive Connect 4
                // started on it again at once.
                if (ColituTransportOrder.penalizeFailedServer(automatic) || serverOutageThisRound) {
                    memory.penalize(networkKey, server.id, System.currentTimeMillis())
                    saveMemory()
                }
                failed += server.id
                // Whitelist trigger T1: the 3rd silent server (2+ countries) checks for a whitelist before
                // the next normal server starts; if it is one, the rest of this connect takes whitelist servers.
                if (automatic && ColituFeatures.acEngine4() && !whitelistMode && whitelistCheckJob?.isActive != true &&
                    whitelistLedger.due(System.currentTimeMillis()) && underlyingCaps().isNotEmpty()
                ) {
                    whitelistLedger.started(System.currentTimeMillis())
                    val entered = whitelistCheckNow("servers")
                    val flagged = (servers + routes).any { it.isAvailable && it.whitelistOk }
                    if (entered && flagged) {
                        // Normal → Gecko → Whitelist: Gecko-only is tried before the whitelist servers.
                        if (geckoAfter(context, begin, ColituGeckoRules.STEP_NORMAL)) return
                        order = connectOrder(context)
                        maxServers = failed.size + MAX_SERVERS_PER_CONNECT
                        connectDeadline = android.os.SystemClock.elapsedRealtime() + CONNECT_BUDGET_MS
                    }
                }
                val left = connectDeadline - android.os.SystemClock.elapsedRealtime()
                server = ColituServerRanking.fallbackServer(automatic, order, failed, maxServers, left >= MIN_TRANSPORT_MS)
                if (server != null) {
                    acFallbacks++
                    acChoice(server)
                    LogUtil.w(AppConfig.TAG, "Colitu: every transport failed on the server, trying another one (${failed.size})")
                    phase = ConnectPhase.SwitchingServer
                    showToast(ColituLoc["home.phase.switchingServer"], error = false)
                    // What stalled on the last server stays last here too (not left out): cleared,
                    // a UDP stall led the next server with Hysteria2 again.
                }
            }
        }
    }
    // A manual choice is never switched: the error offers the fastest server instead.
    if (!automatic) offerFastest = true
    giveUp(if (cameUp) "VERIFY_FAILED" else "UNREACHABLE")
}

/**
 * Adaptive Connect 3.0: an API call of this connect got no HTTP answer from
 * any base (or [code] says so for the call that failed) and the phone has a
 * network. Not [deviceOnline]: where the system's validation is blocked it
 * says "offline" although the node addresses of the set are reachable.
 */
private fun ColituController.apiUnreachable(code: String?): Boolean =
    (ColituServerRepository.configApiUnreachable || code in setOf("network_error", "timeout")) && underlyingCaps().isNotEmpty()

/**
 * Last resort of an automatic connect: no API base answered and the cached
 * profile is none, past its grace or failed. Tries the stored recovery set's
 * servers in order (skipping [failed]); each envelope is used like a cached
 * one but valid until the set's `recovery_until`. The next server of the
 * set is the warm spare. True once connected.
 */
private suspend fun ColituController.connectViaRecoverySet(context: Application, failed: List<String>, begin: Long, automatic: Boolean): Boolean {
    if (!ColituFeatures.recoverySet()) return false
    // A server penalized on this network (both paths just died there) goes last, not first again.
    val plan = ColituServerRepository.recoveryPlan(failed, memory.penalized(networkKey, System.currentTimeMillis())) ?: return false
    LogUtil.w(AppConfig.TAG, "Colitu: API unreachable and no usable cache: recovery set, ${plan.entries.size} servers (until ${plan.until})")
    // The connect's own budget, not a fresh one on top of it (recoveries took 150-168 s);
    // at least one server's worth when the regular attempts used it up.
    val deadline = ColituTransportOrder.recoveryDeadline(begin, android.os.SystemClock.elapsedRealtime(), CONNECT_BUDGET_MS, SERVER_BUDGET_MS)
    val entries = plan.entries
    fun serverOf(id: String, configs: List<ColituVpnConfig>) =
        servers.firstOrNull { it.id == id } ?: ColituServer(id, id, configs.firstOrNull()?.serverCountry, null, false, true)
    for ((index, entry) in entries.withIndex()) {
        if (deadline - android.os.SystemClock.elapsedRealtime() < MIN_TRANSPORT_MS) break
        val (id, configs) = entry
        val server = serverOf(id, configs)
        val offered = restrictFor(server, configs)
        if (offered.isEmpty()) continue
        offeredTransports = offered.mapNotNull { it.protocolType }.toSet()
        if (serviceUp) {
            stopService(force = true, hold = true)
            delay(TEARDOWN_SETTLE_MS)
        }
        val next = entries.getOrNull(index + 1)?.let { (nextId, nextConfigs) ->
            val nextServer = serverOf(nextId, nextConfigs)
            nextServer to restrictFor(nextServer, nextConfigs)
        }?.takeIf { it.second.isNotEmpty() }
        LogUtil.w(AppConfig.TAG, "Colitu: recovery: trying ${id.take(8)}/${configs.firstOrNull()?.serverCountry ?: "?"}")
        val spare = planSpare(server, recovery = true, recoveryNext = next)
        val serverDeadline = minOf(android.os.SystemClock.elapsedRealtime() + SERVER_BUDGET_MS, deadline)
        when (tryStart(context, server, orderForStart(server, offered, probe = true), begin, fromCache = true, serverDeadline, spare, offered)) {
            StartOutcome.Connected -> {
                LogUtil.w(AppConfig.TAG, "Colitu: recovery: connected via ${id.take(8)} ${connectedConfig?.protocolType ?: "?"}")
                // Through the tunnel the API answers again: server list, config and recovery set follow.
                viewModelScope.launch { load(showLoading = false) }
                return true
            }
            StartOutcome.Offline -> {
                LogUtil.w(AppConfig.TAG, "Colitu: recovery: ${id.take(8)} failed (phone offline)")
                return false
            }
            StartOutcome.EngineNotStarted -> return false
            is StartOutcome.Failed -> {
                LogUtil.w(AppConfig.TAG, "Colitu: recovery: ${id.take(8)} failed")
                if (ColituTransportOrder.penalizeFailedServer(automatic)) {
                    memory.penalize(networkKey, id, System.currentTimeMillis())
                    saveMemory()
                }
            }
        }
    }
    return false
}

/**
 * Connect to [server] as fast as the last good state allows: the cached
 * profile and the transport that worked last time on this network start
 * right away; probing and a fresh profile are only needed when that
 * fails. [fresh] forces both.
 */
internal suspend fun ColituController.connectServer(context: Application, server: ColituServer, fresh: Boolean, begin: Long, deadline: Long): ServerOutcome {
    // A route is not a node: it is never stored as the preferred node, so
    // there is nothing to sync and its config comes from its own endpoint.
    val isRoute = server.isMultihop
    val synced = isRoute || store.decodeString(KEY_SYNCED_SERVER) == server.id
    if (serviceUp) {
        // Switch: the interface stays up (held) so no app falls back to the
        // plain network while the next transport starts. Before the preference
        // sync below: with the old tunnel still up that call goes through it,
        // and after a mid-session stall (both paths dead, the reconnect starts
        // on another server) it hung until its timeout and failed the recovery.
        stopService(force = true, hold = true)
        // Probes started while the old tunnel was still closing all failed
        // at once on a real phone (EOF within 300 ms); let it settle first.
        delay(TEARDOWN_SETTLE_MS)
    }
    if (!isRoute && !synced) {
        // Without the new preference the panel would hand out the previous
        // node's profile while the app shows this one, so a failed switch
        // stops here instead of connecting somewhere else.
        val switched = safeCall { ColituServerRepository.selectServer(server.id) }
        switched.exceptionOrNull()?.let {
            if (it.message == "auth_expired") endSession(ColituLoc["auth.expired"])
            // The API did not answer at all: this server's own cached profile still carries the
            // connect (no fetch follows, so the panel's old preference cannot hand out another node).
            if (it.message in API_NETWORK_FAILURES) {
                val stored = ColituServerRepository.cachedConfigCandidates(server.id)?.let { c -> restrictFor(server, c) }?.takeIf { c -> c.isNotEmpty() }
                if (stored != null) {
                    LogUtil.w(AppConfig.TAG, "Colitu: server preference not synced (${it.message}); trying the cached profile of ${server.id.take(8)}")
                    when (tryStart(context, server, orderForStart(server, stored, probe = false), begin, fromCache = true, deadline, planSpare(server), stored)) {
                        StartOutcome.Connected -> return ServerOutcome.Connected
                        StartOutcome.Offline -> return ServerOutcome.Fatal("network_error")
                        StartOutcome.EngineNotStarted -> return ServerOutcome.Fatal(ColituEngineStart.ENGINE_NOT_STARTED)
                        is StartOutcome.Failed -> Unit
                    }
                }
            }
            return ServerOutcome.Fatal(it.message)
        }
        store.encode(KEY_SYNCED_SERVER, server.id)
    }

    // Fetched beside the primary's profile; never waited for longer than
    // SPARE_WAIT_MS. A late answer is not cancelled: it is cached for the
    // next start (ColituServerRepository.cachedNodeCandidates).
    val spare = planSpare(server)
    return connectServerWith(context, server, fresh, synced, begin, deadline, spare)
}

private suspend fun ColituController.connectServerWith(
    context: Application,
    server: ColituServer,
    fresh: Boolean,
    synced: Boolean,
    begin: Long,
    deadline: Long,
    spare: SparePlan?,
): ServerOutcome {
    val isRoute = server.isMultihop
    var cameUp = false
    val cached = if (fresh || !synced) null else {
        val stored = if (isRoute) ColituServerRepository.cachedRouteCandidates(server.id) else ColituServerRepository.cachedConfigCandidates(server.id)
        stored?.let { restrictFor(server, it) }?.takeIf { it.isNotEmpty() }
    }
    if (cached != null) {
        // Only the first cached transport: a stale profile (credentials
        // rotated, node changed) must not use up the server's budget; the
        // fresh profile below brings the rest.
        when (val outcome = tryStart(context, server, orderForStart(server, cached, probe = false).take(1), begin, fromCache = true, deadline, spare, cached)) {
            StartOutcome.Connected -> return ServerOutcome.Connected
            StartOutcome.Offline -> return ServerOutcome.Fatal("network_error")
            StartOutcome.EngineNotStarted -> return ServerOutcome.Fatal(ColituEngineStart.ENGINE_NOT_STARTED)
            is StartOutcome.Failed -> cameUp = outcome.cameUp
        }
    }

    var candidates = safeCall { fetchCandidates(server) }
    if (candidates.isFailure && candidates.exceptionOrNull()?.message in setOf("network_error", "timeout", "CONFIG_NOT_READY")) {
        delay(1500)
        candidates = safeCall { fetchCandidates(server) }
    }
    val fetched = candidates.getOrElse {
        if (it.message == "auth_expired") endSession(ColituLoc["auth.expired"])
        // The API did not answer: the cached transports after the first one are tried before giving up.
        val rest = cached?.let { c -> orderForStart(server, c, probe = false).drop(1) }.orEmpty()
        if (it.message in API_NETWORK_FAILURES && rest.isNotEmpty()) {
            LogUtil.w(AppConfig.TAG, "Colitu: profile fetch failed (${it.message}); trying the other cached transports ${rest.mapNotNull { c -> c.protocolType }}")
            when (val outcome = tryStart(context, server, rest, begin, fromCache = true, deadline, spare, cached!!)) {
                StartOutcome.Connected -> return ServerOutcome.Connected
                StartOutcome.Offline -> return ServerOutcome.Fatal("network_error")
                StartOutcome.EngineNotStarted -> return ServerOutcome.Fatal(ColituEngineStart.ENGINE_NOT_STARTED)
                is StartOutcome.Failed -> cameUp = cameUp || outcome.cameUp
            }
        }
        // The route was removed or renamed: learn the current list.
        if (it.message == "MULTIHOP_ROUTE_NOT_FOUND") viewModelScope.launch { load(showLoading = false) }
        return ServerOutcome.Fatal(it.message)
    }
    // A multihop route and a rotating exit run on VLESS only.
    val offered = restrictFor(server, fetched)
    if (offered.isEmpty()) return ServerOutcome.Fatal(if (isRoute) "MULTIHOP_NEEDS_VLESS" else "ROTATION_NEEDS_VLESS")
    offeredTransports = offered.mapNotNull { it.protocolType }.toSet()

    // A new credential the node had not confirmed yet (the panel's
    // credentials_pending): its silence says nothing about the network,
    // so it is not remembered, and the same server is tried again while
    // the node takes it (normally within a second or two).
    val pending = offered.any { it.credentialsPending }
    // What stalled before this server's tries (a mid-session freeze that started this recovery)
    // stays marked through the pending retries; only what failed while the node took the new
    // credentials is forgiven.
    val stalledBefore = stalledThisConnect.toSet()
    // What already stalled in this connect goes last (see orderForStart).
    var outcome = tryStart(context, server, orderForStart(server, offered, probe = true), begin, fromCache = pending, deadline, spare, offered)
    if (pending) {
        val settleUntil = minOf(deadline, android.os.SystemClock.elapsedRealtime() + PENDING_SETTLE_MS)
        // Not in a server outage: no port answered, new credentials cannot help.
        while (outcome is StartOutcome.Failed && !serverOutageThisRound && android.os.SystemClock.elapsedRealtime() + PENDING_RETRY_MS < settleUntil) {
            LogUtil.w(AppConfig.TAG, "Colitu: new credentials not on ${server.id.take(8)} yet; trying it again")
            cameUp = cameUp || outcome.cameUp
            delay(PENDING_RETRY_MS)
            stalledThisConnect.retainAll(stalledBefore)
            outcome = tryStart(context, server, orderForStart(server, offered, probe = true), begin, fromCache = true, deadline, spare, offered)
        }
    }
    return when (outcome) {
        StartOutcome.Connected -> ServerOutcome.Connected
        StartOutcome.Offline -> ServerOutcome.Fatal("network_error")
        StartOutcome.EngineNotStarted -> ServerOutcome.Fatal(ColituEngineStart.ENGINE_NOT_STARTED)
        is StartOutcome.Failed -> ServerOutcome.Failed(cameUp || outcome.cameUp)
    }
}
