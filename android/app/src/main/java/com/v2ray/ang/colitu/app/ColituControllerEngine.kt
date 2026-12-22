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
import com.v2ray.ang.colitu.app.ColituController.Companion.KEY_MEASURE_RUN_PREFIX
import com.v2ray.ang.colitu.app.ColituController.Companion.KEY_WHITELIST_STATE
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

// ColituController: Adaptive Connect order (AC 3/AC 4), ping rounds and whitelist mode.
// Split out of ColituController.kt as extension functions; the state stays in the class.

/**
 * With the VPN on the panel sees the exit: the stored token (VPN off) names the network, and
 * without one nothing is fetched, so a model of the exit's country cannot replace the stored one.
 */
internal fun ColituController.refreshAcModel() {
    val off = vpnReallyOff()
    val token = if (off) null else networkRecord?.tokenFor(clientNetwork, System.currentTimeMillis())
    if (!ColituListGuard.fetchesModel(off, token)) return
    viewModelScope.launch { ColituAcModel.refreshIfDue(token) }
}

/**
 * Spec TLS-PROBE-SPEC section 3: with the VPN off and no connect under way, once per due moment (never run on
 * this network, or the last run >= interval_h ago) every target of the panel's list is TLS-probed at the same
 * time (<= 8 s), cellular included; one probe event each (measure:true). Only with the usage-statistics switch on.
 */
internal fun ColituController.maybeMeasureTargets(network: String) {
    val list = measureTargets ?: return
    if (!ColituMetrics.enabled || !ColituFeatures.tlsProbeEvents() || measureJob?.isActive == true) return
    val vpnOn = status != VpnStatus.Disconnected || serviceUp || pendingStart != null || connectJob?.isActive == true
    val now = System.currentTimeMillis()
    val last = store.decodeLong(KEY_MEASURE_RUN_PREFIX + network, 0L).takeIf { it > 0L }
    val ageH = last?.let { ((now - it) / 3_600_000.0).takeIf { h -> h >= 0 } }
    if (!ColituIpBlock.measurementDue(vpnOn, list.targets.size, ageH, list.intervalH)) return
    store.encode(KEY_MEASURE_RUN_PREFIX + network, now)
    measureJob = viewModelScope.launch {
        val outcomes = ColituTlsProbe.probeAll(
            list.targets.map { ColituTlsProbe.Target(it.host, it.port, it.sni) }, ColituTlsProbe.androidIo(null), ColituIpBlock.MEASURE_BUDGET_MS,
        )
        // A connect that began meanwhile owns the network: its numbers would be the tunnel's, not the operator's.
        if (status != VpnStatus.Disconnected || serviceUp || networkKey != network) return@launch
        outcomes.forEach { o ->
            val target = list.targets.firstOrNull { it.host == o.target.host && it.port == o.target.port } ?: return@forEach
            acRecord(ColituAcEvents.tlsProbe(target.nodeId, target.protocol, o.result, o.ms, target.port, measure = true))
        }
        ColituEngineJournalStore.add("tls_measure") {
            addProperty("link", networkLink)
            addProperty("targets", list.targets.size)
            addProperty("ok", outcomes.count { it.result == ColituTlsProbe.Result.Ok })
            addProperty("tls_rst", outcomes.count { it.result == ColituTlsProbe.Result.TlsRst })
        }
    }
}

/** Engine journal: the round's summary, and the hidden servers when they changed. */
internal fun ColituController.journalPingRound(measured: Map<String, Int?>, connectedRound: Boolean) {
    val ok = measured.values.filterNotNull()
    ColituEngineJournalStore.add("ping") {
        addProperty("vpn", connectedRound)
        addProperty("link", networkLink)
        addProperty("measured", measured.size)
        addProperty("ok", ok.size)
        if (ok.isNotEmpty()) addProperty("best_ms", ok.min())
        addProperty("network_problem", reachability.networkProblem)
    }
    val unreachable = unreachableIds
    val hidden = hiddenServerIds
    if (hidden == journaledHidden) return
    journaledHidden = hidden
    ColituEngineJournalStore.add("hidden") {
        addProperty("unreachable", unreachable.size)
        addProperty("russia", (hidden - unreachable).size)
        add("ids", com.google.gson.JsonArray().apply { hidden.take(60).forEach(::add) })
    }
}

internal fun ColituController.isNode(id: String?): Boolean = id != null && servers.any { it.id == id }

/** The token of the last /servers answer made with the VPN off, and the link type; both may be empty. */
internal fun ColituController.acRecord(event: com.google.gson.JsonObject?) {
    if (event == null || !ColituMetrics.enabled) return
    val token = networkRecord?.tokenFor(clientNetwork, System.currentTimeMillis()).orEmpty()
    ColituAcEvents.record(event, token, networkLink)
}

/**
 * The automatic order for this connect: the Go decision engine ([ColituEngine])
 * orders the candidates, the app's own ranking is the fallback.
 */
internal suspend fun ColituController.connectOrder(context: Context): List<ColituServer> {
    ac4Pick = null
    var reason = "flag_off"
    if (ColituFeatures.acEngine4()) {
        refreshAcModel()
        val (ac4, why) = ac4Order()
        if (ac4 != null) {
            acEngine = ColituLm.ENGINE_AC4
            return ac4
        }
        reason = why
    }
    acEngine = ColituLm.ENGINE_AC3
    val now = System.currentTimeMillis()
    val network = networkKey
    val app = rankedServers
    val request = ColituEngine.rankRequest(
        autoCandidates(), pings, network, memory.lastGoodServer(network, now), penaltyTimesHere(network, now), clientCountry, now,
    )
    val (order, source) = ColituEngine.decideOrder(context, "rank", request, app) { it.id }
    LogUtil.i(AppConfig.TAG, "Colitu: automatic order ($source): ${order.take(5).joinToString(" > ") { it.id }}")
    ColituEngineJournalStore.add("decision") {
        addProperty("engine", ColituLm.ENGINE_AC3)
        addProperty("source", source)
        addProperty("reason", reason)
        addProperty("whitelist", whitelistMode)
        addProperty("candidates_total", order.size)
        order.firstOrNull()?.let { addProperty("choice", it.id) }
        add("order", com.google.gson.JsonArray().apply { order.take(ColituEngineJournal.MAX_CANDIDATES).forEach { add(it.id) } })
    }
    return order
}

/**
 * Servers and routes the model may score: available, not unreachable, no alpha node
 * automatic mode may not use; routes only as bridges entering in the network's country
 * (or flagged for whitelists while in whitelist mode). Bridge nodes ("(Köprü)") are
 * servers. Plain Russian servers stay in: the model never picks them outside whitelist mode.
 */
private fun ColituController.ac4Pool(): List<ColituServer> {
    val unreachable = unreachableIds
    val country = clientCountry?.trim()?.uppercase()
    val whitelist = whitelistMode
    val bridges = routes.filter { route ->
        ColituRussianServers.isBridge(route) &&
            (route.route?.entry?.country == country || (whitelist && route.whitelistOk))
    }
    return (servers + bridges).filter {
        it.isAvailable && it.id !in unreachable && !(it.alpha && !com.v2ray.ang.colitu.data.ColituCslStore.autoAlpha)
    }
}

/** The model's candidates: every server of [pool] x its protocols. */
private fun ColituController.ac4Candidates(pool: List<ColituServer>, network: String, now: Long): List<ColituLm.Candidate> {
    val hinted = ColituWhitelistRow.addressBlocked(servers, networkRecord?.blockedServersFor(clientNetwork, now).orEmpty(), whitelistMode)
    val history = ColituAcModel.history()
    return pool.flatMap { server ->
        val (entry, exit) = ColituRussianServers.countries(server)
        val ms = pings[server.id]?.takeIf { it.usable(network, now) }?.ms?.toDouble()
        server.protocols.ifEmpty { listOf("") }.map { protocol ->
            ColituLm.Candidate(
                nodeId = server.id, protocol = protocol, entryCountry = entry, exitCountry = exit,
                whitelistOk = server.whitelistOk, recommended = server.recommended, hintBlocked = server.id in hinted,
                load = server.load, latencyMs = ms, history = history.outcomes(network, server.id, protocol, now),
            )
        }
    }
}

/**
 * Adaptive Connect 4: the model's order (its choice first, then the ranking, one entry per
 * server) and the reason; a null order means the Adaptive Connect 3 rules (no model, a model
 * of another country, unknown version, nothing eligible).
 */
private fun ColituController.ac4Order(): Pair<List<ColituServer>?, String> {
    val now = System.currentTimeMillis()
    val network = networkKey
    val stored = ColituAcModel.current()
    val model = ColituLm.modelFor(stored?.first, clientCountry)
    val whitelist = whitelistMode
    val pool = ac4Pool()
    val candidates = ac4Candidates(pool, network, now)
    val input = ColituLm.Input(
        model = model,
        modelAgeH = stored?.let { (now - it.second).coerceAtLeast(0L) / 3_600_000.0 } ?: 0.0,
        engineEnabled = true,
        country = clientCountry.orEmpty(),
        networkType = ColituAcEvents.networkTypeOf(networkLink),
        whitelistMode = whitelist,
        seed = java.security.SecureRandom().nextInt().toLong() and 0xFFFFFFFFL,
        candidates = candidates,
    )
    val decision = ColituLm.decide(input)
    val choice = decision.choice
    val reason = when {
        decision.engine != ColituLm.ENGINE_AC4 -> when {
            stored == null -> "no_model"
            model == null -> "model_country"
            else -> "model_version"
        }
        choice == null -> "no_eligible"
        decision.explored -> "explore"
        whitelist && !decision.whitelistNone -> "whitelist"
        else -> "best_score"
    }
    ColituEngineJournalStore.add("decision") {
        ColituEngineJournal.decisionFields(this, decision, candidates, stored?.first?.version, whitelist, reason, stored?.first, clientCountry.orEmpty())
    }
    if (decision.engine != ColituLm.ENGINE_AC4 || choice == null) {
        LogUtil.w(AppConfig.TAG, "Colitu: AC4 model not used ($reason); Adaptive Connect 3 rules")
        return null to reason
    }
    val byId = pool.associateBy { it.id }
    val modelOrder = (listOf(choice) + decision.ranking).map { candidates[it].nodeId }.distinct().mapNotNull { byId[it] }
    // A server that just carried nothing on this network (penalized for 30 minutes) goes last:
    // the model alone put the same dead server first again on every reconnect.
    val penalized = memory.penalized(network, now)
    val order = ColituFlapGuard.penalizedLast(modelOrder) { it.id in penalized }
    if (order !== modelOrder) {
        LogUtil.w(AppConfig.TAG, "Colitu: AC4 order, penalized server(s) moved last: ${modelOrder.filter { it.id in penalized }.joinToString { it.id.take(8) }}")
    }
    ac4Pick = candidates[choice].nodeId to candidates[choice].protocol
    LogUtil.i(
        AppConfig.TAG,
        "Colitu: automatic order (ac4 $reason${if (decision.stale) ", stale model" else ""}${if (whitelist) ", whitelist" else ""}): " +
            "${candidates[choice].nodeId.take(8)}/${candidates[choice].protocol}; ${order.take(5).joinToString(" > ") { it.id.take(8) }}",
    )
    return order to reason
}

/** Automatic mode picked [server]: how its measured ping compares with the best measured one. */
internal fun ColituController.acChoice(server: ColituServer) {
    if (!ColituMetrics.enabled || server.isMultihop) return
    val now = System.currentTimeMillis()
    val network = networkKey
    val candidates = servers.filter { it.isAvailable && !it.isMultihop && !ColituServerRanking.autoExcluded(it) }
        .associate { it.id to pings[it.id]?.takeIf { p -> p.fresh(network, now) }?.ms }
    acRecord(ColituAcEvents.choice(server.id, candidates))
}

/** Every transport tried on [serverId] in this connect failed: the device history keeps it. */
internal fun ColituController.lmServerFailed(serverId: String) {
    val tried = lmTried.remove(serverId).orEmpty()
    tried.forEach { ColituAcModel.recordOutcome(networkKey, serverId, it, ok = false) }
    if (acAuto) ColituEngineJournalStore.add("outcome") {
        addProperty("node_id", serverId)
        add("failed", com.google.gson.JsonArray().apply { tried.forEach(::add) })
        addProperty("ok", false)
    }
}

/** [protocol] carried traffic on [serverId]; transports that stalled there before it failed. */
internal fun ColituController.lmServerConnected(serverId: String, protocol: String?) {
    val tried = lmTried.remove(serverId).orEmpty()
    val failed = tried.filter { it != protocol && it in stalledThisConnect }
    failed.forEach { ColituAcModel.recordOutcome(networkKey, serverId, it, ok = false) }
    protocol?.let { ColituAcModel.recordOutcome(networkKey, serverId, it, ok = true) }
    if (acAuto) ColituEngineJournalStore.add("outcome") {
        addProperty("node_id", serverId)
        protocol?.let { addProperty("protocol", it) }
        if (failed.isNotEmpty()) add("failed", com.google.gson.JsonArray().apply { failed.forEach(::add) })
        addProperty("ok", true)
        addProperty("model_pick", ac4Pick?.let { (id, p) -> id == serverId && p == protocol } == true)
    }
}

/**
 * A connect ended in an error the network may cause (not auth, quota, a crash or a network
 * change, and with a network up). Two in a row with the VPN off start a whitelist check.
 */
internal fun ColituController.noteConnectFailure(code: String?) {
    if (ColituAcEvents.reasonOf(code) in setOf("auth", "quota", "core_crash", "network_change")) return
    if (!ColituEngineStart.blamesServer(code)) return
    if (underlyingCaps().isEmpty()) return
    failuresInRow++
    if (!ColituFeatures.acEngine4() || whitelistMode) return
    if (ColituWhitelist.checkDue(status == VpnStatus.Disconnected, failuresInRow)) runWhitelistCheck("failures")
}

/**
 * One whitelist check ([ColituWhitelist.check], at most 4 s). With the VPN on (a re-check)
 * it runs on the physical network. Enters or leaves the mode, tells the user and the panel.
 */
internal fun ColituController.runWhitelistCheck(trigger: String) {
    if (whitelistCheckJob?.isActive == true) return
    whitelistCheckJob = viewModelScope.launch { whitelistCheckNow(trigger) }
}

/**
 * The check itself (suspends, at most 4 s). True when whitelist mode was entered by this check.
 * Also called inside a running automatic connect (trigger "servers").
 */
internal suspend fun ColituController.whitelistCheckNow(trigger: String): Boolean {
        val network = networkKey
        val outside = if (status == VpnStatus.Connected || serviceUp) outsideNetwork() ?: return false else null
        val domestic = ColituWhitelist.domesticHosts(whitelistProbe, clientCountry)
        val nodes = ColituWhitelist.colituTargets(servers) { pings[it.id]?.ms }
        val check = ColituWhitelist.check(nodes, domestic, outside)
        if (networkKey != network) return false
        val was = whitelistMode
        val on = ColituWhitelist.next(was, check)
        LogUtil.w(AppConfig.TAG, "Colitu: whitelist check ($trigger): ${check.flag} in ${check.ms} ms, country ${clientCountry ?: "?"}")
        ColituEngineJournalStore.add("whitelist") {
            addProperty("trigger", trigger)
            addProperty("flag", check.flag)
            addProperty("foreign_ok", check.foreignOk)
            addProperty("foreign_total", check.foreignTotal)
            addProperty("domestic_ok", check.domesticOk)
            addProperty("domestic_total", check.domesticTotal)
            addProperty("ms", check.ms)
            addProperty("state", if (on) "on" else "off")
            addProperty("changed", on != was)
        }
        saveWhitelistState(on, network)
        whitelistLedger.onNetwork(network)
        whitelistLedger.checked(System.currentTimeMillis(), whitelist = on)
        if (on == was) return false
        acRecord(ColituAcEvents.whitelist(on, check.foreignOk, check.foreignTotal, check.domesticOk, check.domesticTotal, check.ms))
        if (on) enterWhitelistMode(network) else leaveWhitelistMode()
        return on
}

private fun ColituController.enterWhitelistMode(network: String) {
    whitelistNetwork = network
    startWhitelistRecheck()
    val flagged = (servers + routes).filter { it.isAvailable && it.whitelistOk }
    if (flagged.isEmpty()) {
        LogUtil.w(AppConfig.TAG, "Colitu: whitelist mode, but no server is flagged for whitelists: notice only")
        showToast(ColituLoc["ac4.whitelist.none"], error = false)
        return
    }
    LogUtil.w(AppConfig.TAG, "Colitu: whitelist mode: ${flagged.size} flagged servers (${flagged.joinToString { it.id.take(8) }})")
    showToast(ColituLoc["ac4.whitelist.switched"], error = false)
    // The automatic choice now takes only flagged servers: connect once to the best of them.
    if (status == VpnStatus.Disconnected && connectsAutomatically && VpnService.prepare(getApplication()) == null) connect()
}

private fun ColituController.leaveWhitelistMode() {
    whitelistNetwork = null
    whitelistRecheckJob?.cancel()
    whitelistRecheckJob = null
    LogUtil.w(AppConfig.TAG, "Colitu: whitelist mode ended (the foreign set answers again)")
    showToast(ColituLoc["ac4.whitelist.off"], error = false)
}

/**
 * App start: whitelist mode found on this network at most 5 min ago is on again right away
 * (its re-check follows when those 5 min are up); a mode from another network or an older
 * check is checked again first. Nothing happens when it was off.
 */
internal fun ColituController.restoreWhitelistMode() {
    if (!ColituFeatures.acEngine4() || whitelistNetwork != null) return
    val saved = ColituWhitelist.savedFromJson(store.decodeString(KEY_WHITELIST_STATE)) ?: return
    val now = System.currentTimeMillis()
    val network = networkKey
    when (ColituWhitelist.restore(saved, network, now)) {
        ColituWhitelist.Restore.None -> Unit
        ColituWhitelist.Restore.On -> {
            whitelistNetwork = network
            LogUtil.w(AppConfig.TAG, "Colitu: whitelist mode restored (checked ${(now - saved.checkedAt) / 1000} s ago on this network)")
            ColituEngineJournalStore.add("whitelist") {
                addProperty("state", "on")
                addProperty("trigger", "restore")
            }
            startWhitelistRecheck(ColituWhitelist.RECHECK_MS - (now - saved.checkedAt))
        }
        ColituWhitelist.Restore.Recheck -> {
            LogUtil.w(AppConfig.TAG, "Colitu: saved whitelist mode is stale or from another network: checking again")
            runWhitelistCheck("restore")
        }
    }
}

private fun ColituController.saveWhitelistState(on: Boolean, network: String) {
    store.encode(KEY_WHITELIST_STATE, ColituWhitelist.savedToJson(ColituWhitelist.Saved(on, System.currentTimeMillis(), network)))
}

/** In whitelist mode: a check every 5 min (the first after [firstDelayMs]); another network ends the mode silently. */
private fun ColituController.startWhitelistRecheck(firstDelayMs: Long = ColituWhitelist.RECHECK_MS) {
    whitelistRecheckJob?.cancel()
    whitelistRecheckJob = viewModelScope.launch {
        var wait = firstDelayMs.coerceIn(0L, ColituWhitelist.RECHECK_MS)
        while (whitelistNetwork != null) {
            delay(wait)
            wait = ColituWhitelist.RECHECK_MS
            val mode = whitelistNetwork ?: break
            if (mode != networkKey) {
                whitelistNetwork = null
                saveWhitelistState(false, mode)
                ColituEngineJournalStore.add("whitelist") {
                    addProperty("state", "off")
                    addProperty("trigger", "network_change")
                }
                break
            }
            if (!busy) runWhitelistCheck("recheck")
        }
    }
}
