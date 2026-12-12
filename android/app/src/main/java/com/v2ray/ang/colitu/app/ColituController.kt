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
import com.v2ray.ang.colitu.api.ColituClock
import com.v2ray.ang.colitu.api.ColituAuthEvents
import com.v2ray.ang.colitu.api.ColituTokenManager
import com.v2ray.ang.colitu.data.ClientBootstrapPolicy
import com.v2ray.ang.colitu.api.ColituLocalProxy
import com.v2ray.ang.colitu.data.ColituAdBlock
import com.v2ray.ang.colitu.data.ColituAdBlockChange
import com.v2ray.ang.colitu.data.ColituAdBlockHealth
import com.v2ray.ang.colitu.data.ColituFingerprint
import com.v2ray.ang.colitu.data.ColituIpBlock
import com.v2ray.ang.colitu.data.ColituTlsProbe
import com.v2ray.ang.colitu.data.ColituConnectMemory
import com.v2ray.ang.colitu.data.ColituAcEvents
import com.v2ray.ang.colitu.data.ColituMetrics
import com.v2ray.ang.colitu.data.ColituReachability
import com.v2ray.ang.colitu.data.ColituMetricsRules
import com.v2ray.ang.colitu.data.ColituNetworkHintsPolicy
import com.v2ray.ang.colitu.data.ColituNetworkRecord
import com.v2ray.ang.colitu.data.ColituObservation
import com.v2ray.ang.colitu.data.ColituDeviceOutlook
import com.v2ray.ang.colitu.data.ColituDevicePause
import com.v2ray.ang.colitu.data.ColituMultihop
import com.v2ray.ang.colitu.data.ColituPing
import com.v2ray.ang.colitu.data.ColituFeatures
import com.v2ray.ang.colitu.data.ColituRecoverySet
import com.v2ray.ang.colitu.data.ColituRecoveryTestMode
import com.v2ray.ang.colitu.data.ColituRotation
import com.v2ray.ang.colitu.data.ColituRotationPreference
import com.v2ray.ang.colitu.data.ColituRotationStatus
import com.v2ray.ang.colitu.data.ColituSplitTunnel
import com.v2ray.ang.colitu.data.ColituRuBypass
import com.v2ray.ang.colitu.data.ColituServer
import com.v2ray.ang.colitu.data.ColituServerRanking
import com.v2ray.ang.colitu.data.ColituEngine
import com.v2ray.ang.colitu.data.ColituAcModel
import com.v2ray.ang.colitu.data.ColituEngineJournal
import com.v2ray.ang.colitu.data.ColituEngineJournalStore
import com.v2ray.ang.colitu.data.ColituGeckoOffer
import com.v2ray.ang.colitu.data.ColituGeckoRules
import com.v2ray.ang.colitu.data.ColituGeckoRuntime
import com.v2ray.ang.colitu.data.ColituGeckoStore
import com.v2ray.ang.colitu.data.ColituLm
import com.v2ray.ang.colitu.data.ColituRussianServers
import com.v2ray.ang.colitu.data.ColituWhitelist
import com.v2ray.ang.colitu.data.ColituSubscription
import com.v2ray.ang.colitu.data.ColituTransportChoice
import com.v2ray.ang.colitu.data.ColituWhitelistRow
import com.v2ray.ang.colitu.data.ColituUser
import com.v2ray.ang.colitu.data.ColituVpnConfig
import com.v2ray.ang.colitu.data.ColituUiMode
import com.v2ray.ang.colitu.data.ColituWarmSpare
import com.v2ray.ang.colitu.data.ColituFlapGuard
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Deferred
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
import java.time.Instant

enum class VpnStatus { Disconnected, Connecting, Connected, Disconnecting }

enum class ConnectPhase { Idle, Preparing, Probing, Starting, Verifying, Switching, SwitchingServer, Reconnecting }

enum class ToggleResult { Started, PlanRequired, NeedsPermission, Ignored }

data class ColituToastMessage(val text: String, val error: Boolean, val id: Long = System.nanoTime())

/**
 * Connection state shared by every tab, like the iOS ColituConnectionController:
 * servers and selection, the connect flow (probe every transport the panel
 * offers, start the fastest, verify real traffic, fall back to the next),
 * live speed, the session clock and the account/plan summary.
 */
class ColituController(application: Application) : AndroidViewModel(application) {
    private val store by lazy { MMKV.mmkvWithID("COLITU_SETTINGS", MMKV.MULTI_PROCESS_MODE) }

    var status by mutableStateOf(VpnStatus.Disconnected)
        private set
    var phase by mutableStateOf(ConnectPhase.Idle)
        private set
    var servers by mutableStateOf<List<ColituServer>>(emptyList())
        private set

    /** Multihop (double VPN) routes; their ids are route ids, never node ids. */
    var routes by mutableStateOf<List<ColituServer>>(emptyList())
        private set
    /** Rotating exit IP preference; null until known (an older panel has none). */
    var rotation by mutableStateOf<ColituRotationPreference?>(null)
        private set
    /** Rotation status of the connected node (current exit, next change); null when not rotating. */
    var rotationStatus by mutableStateOf<ColituRotationStatus?>(null)
        private set
    private var rotationPollJob: Job? = null

    /**
     * Last measured ping per server id, with the time and network key it was
     * measured on (only a fresh one on this network counts for the ranking).
     * Measured only while the VPN is off (through the tunnel it would be
     * node-to-node) and kept between runs.
     */
    var pings by mutableStateOf(ColituServerRanking.pingsFromJson(store.decodeString(KEY_PINGS)))
        private set
    private var pingJob: Job? = null
    /** When the last ping round outside the tunnel ran while connected (they are throttled). */
    private var connectedPingAt = 0L

    /** Failed VPN-off rounds per server: what the list and automatic mode hide (Adaptive Connect 4). */
    var reachability by mutableStateOf(ColituReachability.fromJson(store.decodeString(KEY_REACHABILITY)))
        private set

    private val vpnOn: Boolean get() = status != VpnStatus.Disconnected

    /**
     * No tunnel is up or on its way, as far as anything here can tell. [vpnOn] alone is not enough:
     * after an app restart with the tunnel up, or a start from the tile or Always-on, the status says
     * Disconnected until the VPN process answers.
     */
    private fun vpnReallyOff(): Boolean = ColituListGuard.vpnOff(
        status, serviceUp, serviceHeld,
        starting = pendingStart != null || connectJob?.isActive == true,
        coreUp = store.decodeLong(AppConfig.PREF_COLITU_CONNECTED_AT, 0L) > 0L && systemVpnUp(),
    )

    /** A VPN interface exists: without one the VPN process died and its connected-at mark is a leftover. */
    private fun systemVpnUp(): Boolean = runCatching {
        val cm = connectivity() ?: return@runCatching true
        @Suppress("DEPRECATION")
        cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
    }.getOrDefault(true)

    /**
     * The ping a row shows. With the VPN on only one measured in the last 30 min (outside the
     * tunnel, or the last one with the VPN off); else "— ms".
     */
    fun pingOf(server: ColituServer): Int? = ColituReachability.displayMs(pings[server.id], vpnOn, System.currentTimeMillis())

    /** The last VPN-off ping of [server] failed while the network itself worked: the row says so in words. */
    fun pingFailed(server: ColituServer): Boolean =
        !vpnOn && !reachability.networkProblem && pings[server.id]?.let { it.ms == null } == true

    /** Never hidden: the connected server, the one being connected to and a server chosen by hand. */
    private fun keptVisible(): Set<String> = setOfNotNull(
        connectedServerId.takeIf { status != VpnStatus.Disconnected },
        acNode.takeIf { status == VpnStatus.Connecting },
        selectedServerId.takeIf { !autoSelection },
    ) + ColituWhitelistRow.keepVisible(servers, whitelistRowId, whitelistMode)

    /** Unreachable with the VPN off ([ColituReachability]): left out of the list and of automatic mode. */
    private val unreachableIds: Set<String>
        get() = reachability.hidden((servers + routes).map { it.id }, keptVisible(), networkKey, System.currentTimeMillis())

    /**
     * Servers and routes the list leaves out: the [unreachableIds], and servers in Russia unless
     * the app speaks Russian or the network is in Russia ([ColituRussianServers]).
     */
    val hiddenServerIds: Set<String>
        get() = unreachableIds + ColituRussianServers.hiddenIds(servers + routes, ColituLoc.language, clientCountry, keptVisible())

    /** Nodes automatic mode may pick from: without the [hiddenServerIds]. */
    private fun autoCandidates(): List<ColituServer> {
        val hidden = hiddenServerIds
        return if (hidden.isEmpty()) servers else servers.filterNot { it.id in hidden }
    }

    // ── Adaptive Connect 4 (ColituLm, whitelist mode; only with features.ac_engine_4) ──

    /** `whitelist_probe` of the last /servers (kept: under a whitelist the panel may not answer). */
    private var whitelistProbe: Map<String, List<String>>? = ColituWhitelist.probeFromJson(store.decodeString(KEY_WHITELIST_PROBE))
    /**
     * The network key whitelist mode was detected on; null: off. Kept in MMKV ([KEY_WHITELIST_STATE])
     * with the time of its last check; app start brings it back ([restoreWhitelistMode]).
     */
    var whitelistNetwork by mutableStateOf<String?>(null)
        private set
    /** The saved whitelist state was looked at (once per process, after the first load). */
    private var whitelistRestored = false
    /** Whitelist mode applies to this network. */
    val whitelistMode: Boolean get() = whitelistNetwork != null && whitelistNetwork == networkKey
    /** Connects that ended in an error in a row (a success resets it); two start a whitelist check. */
    private var failuresInRow = 0
    /** Whitelist trigger T1: distinct servers whose every transport failed in a connect on this network. */
    private val whitelistLedger = ColituWhitelist.FailureLedger()
    /** `measure_targets` of the last /servers that sent them (kept; only RU clients get any). */
    private var measureTargets: ColituIpBlock.MeasureTargets? = ColituIpBlock.targetsFromJson(store.decodeString(KEY_MEASURE_TARGETS))

    // ── Learned uTLS fingerprint per network (FP-SPEC) ──
    /** The panel's `fingerprint_policy`; null from an older panel (the endpoint's own fingerprint stays). */
    private var fpPolicy: ColituFingerprint.Policy? = runCatching {
        ColituFingerprint.parsePolicy(store.decodeString(KEY_FP_POLICY)?.let { com.google.gson.JsonParser.parseString(it).asJsonObject })
    }.getOrNull()
    private val fpState = ColituFingerprint.State.fromJson(store.decodeString(KEY_FP_STATE))
    /** The fingerprint each started transport ("serverId|protocol") carries now. */
    private val fpUsed = mutableMapOf<String, String>()
    private var fpRetriesThisConnect = 0
    /** Worst TLS probe result of the last round per server: "ok", "tls_rst" or null (unknown). */
    private val tlsProbeResult = mutableMapOf<String, String?>()

    private fun fpKey(serverId: String?, protocol: String?) = "$serverId|$protocol"

    private fun chosenFingerprint(protocol: String?): String? {
        if (protocol !in ColituFingerprint.TLS_TRANSPORTS) return null
        val policy = fpPolicy ?: return null
        val network = networkKey
        val deviceId = ColituTokenManager.getDeviceId().orEmpty()
        val entries = synchronized(fpState) { fpState.entries(network).toMap() }
        return ColituFingerprint.choose(policy, deviceId, network, entries, System.currentTimeMillis()).takeIf { it.isNotEmpty() }
    }

    /** [config] with this network's chosen fingerprint rendered in (TLS transports only); remembers what it carries. */
    private fun withFingerprint(config: ColituVpnConfig): ColituVpnConfig {
        val fp = chosenFingerprint(config.protocolType) ?: return config
        val raw = config.rawConfig ?: return config
        fpUsed[fpKey(config.serverId, config.protocolType)] = fp
        return config.copy(rawConfig = XrayMobileAdapter.withFingerprint(raw, config.protocolType, fp))
    }

    private fun saveFingerprints() {
        store.encode(KEY_FP_STATE, synchronized(fpState) { fpState.toJson() })
    }

    private fun fingerprintWorked(config: ColituVpnConfig) {
        val fp = fpUsed[fpKey(config.serverId, config.protocolType)] ?: return
        synchronized(fpState) { fpState.markOk(networkKey, fp, System.currentTimeMillis()) }
        saveFingerprints()
    }

    /**
     * Section 5: [config] was up but carried nothing. When that is a fingerprint-type failure (TCP reachable, the
     * server answers TLS, not an outage) the fingerprint is marked failed and true is returned when the next choice
     * differs: the caller retries the same transport on the same server.
     */
    private fun fingerprintRetry(actual: ColituServer, config: ColituVpnConfig, transportBegin: Long, deadline: Long): Boolean {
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
    private var measureJob: Job? = null
    private var whitelistCheckJob: Job? = null
    private var whitelistRecheckJob: Job? = null
    /** The server and transport the model chose for this connect (its transport goes first there). */
    private var ac4Pick: Pair<String, String>? = null
    /** Transports tried per server in this connect: the device history's evidence. */
    private val lmTried = mutableMapOf<String, MutableSet<String>>()
    /** Hidden ids last written to the engine journal (a new record only when they change). */
    private var journaledHidden: Set<String>? = null

    /** Last non-empty client_country / client_network of /servers (empty through the VPN, so never overwritten by that). */
    private var clientCountry by mutableStateOf(store.decodeString(KEY_CLIENT_COUNTRY))
    private var clientNetwork by mutableStateOf(store.decodeString(KEY_CLIENT_NETWORK))
    /** wifi / cellular / ethernet / other / none: the link under the VPN. */
    private var networkLink by mutableStateOf(currentLink())

    /** The panel's token and hinted transports of the last network seen with the VPN off. */
    private var networkRecord: ColituNetworkRecord? = ColituNetworkRecord.fromJson(store.decodeString(KEY_NETWORK_RECORD))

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
    private fun hintedServers(network: String, now: Long): Set<String> {
        val hinted = ColituWhitelistRow.addressBlocked(servers, networkRecord?.blockedServersFor(clientNetwork, now).orEmpty(), whitelistMode)
        if (hinted.isEmpty()) return emptySet()
        return hinted - setOfNotNull(memory.lastGoodServer(network, now))
    }

    /** Penalized on this network: own failures plus [hintedServers]. */
    private fun penalizedHere(network: String, now: Long): Set<String> = memory.penalized(network, now) + hintedServers(network, now)

    /** Penalty times for ranking: hinted servers count as the oldest penalty, own penalties keep their time. */
    private fun penaltyTimesHere(network: String, now: Long): Map<String, Long> =
        hintedServers(network, now).associateWith { 0L } + memory.penaltyTimes(network, now)

    private fun hintedBlocked(now: Long = System.currentTimeMillis()): Set<String> {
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
    private fun udpStalled(protocol: String?, paths: Int = 1) {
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
    private fun tcpFailedToo(why: String) {
        if (!memory.liftUdpDemotion(networkKey, System.currentTimeMillis())) return
        LogUtil.w(AppConfig.TAG, "Colitu: $why while UDP was put last on this network; UDP goes back to its place")
        saveMemory()
    }

    /** Memory of one network is never applied on another (see ColituConnectMemory). */
    val networkKey: String get() = ColituServerRanking.networkKey(networkLink, clientNetwork)

    /** What worked and what failed, per network, each with its expiry. */
    private val memory: ColituConnectMemory by lazy { loadMemory() }
    /** Bumped on every memory write so the ranking (Compose readers) follows. */
    private var memoryVersion by mutableIntStateOf(0)

    var loading by mutableStateOf(true)
        private set
    var offline by mutableStateOf(false)
        private set
    var autoSelection by mutableStateOf(store.decodeBool(KEY_AUTO_SELECTION, true))
        private set
    var selectedServerId by mutableStateOf(ColituServerRepository.getSelectedServerId())
        private set
    /** Node whose virtual "Whitelist" row is the selection (stored as "whitelist:<nodeId>"); null for a normal pick. */
    var whitelistRowId by mutableStateOf(ColituWhitelistRow.nodeOf(store.decodeString(KEY_SELECTION_KEY)))
        private set
    /** Selected as a normal row of its own: not the automatic choice and not the whitelist row. */
    fun isNormalSelection(id: String): Boolean = !autoSelection && selectedServerId == id && whitelistRowId == null
    var connectedServerId by mutableStateOf<String?>(store.decodeString(KEY_CONNECTED_SERVER))
        private set
    var transport by mutableStateOf<String?>(store.decodeString(KEY_LAST_TRANSPORT))
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var toast by mutableStateOf<ColituToastMessage?>(null)
        private set
    var user by mutableStateOf<ColituUser?>(cachedUser())
        private set
    var subscription by mutableStateOf<ColituSubscription?>(null)
        private set
    var denial by mutableStateOf<String?>(null)
        private set
    var autoConnect by mutableStateOf(store.decodeBool(KEY_AUTO_CONNECT, false))
        private set
    var adBlock by mutableStateOf(ColituAdBlock.enabled)
        private set
    /** The panel has named ad-blocking resolvers; the switch is shown only then. */
    var adBlockAvailable by mutableStateOf(ColituAdBlock.available)
        private set
    /** Ad blocking is on but paused: its resolvers stopped answering, the tunnel uses normal DNS (Y20). */
    var adBlockPaused by mutableStateOf(false)
        private set
    /** Advanced mode shows split tunneling, privacy mode, multihop and the rest; Simple hides them (ColituUiMode). */
    var advancedMode by mutableStateOf(ColituUiMode.advanced)
        private set
    /** Warm spare: a second path inside the core takes over when the first dies (ColituWarmSpare). */
    var warmSpare by mutableStateOf(ColituWarmSpare.enabled)
        private set
    /** The connection method picked on the home screen, "" = automatic (ColituTransportChoice). */
    var preferredTransport by mutableStateOf(ColituTransportChoice.normalize(store.decodeString(KEY_PREFERRED_TRANSPORT, "")))
        private set
    /** CSL alpha ("Seamless session") and the testers' switch for alpha nodes in automatic mode. */
    var cslAlpha by mutableStateOf(com.v2ray.ang.colitu.data.ColituCslStore.enabled)
        private set
    var autoAlpha by mutableStateOf(com.v2ray.ang.colitu.data.ColituCslStore.autoAlpha)
        private set
    /** Only tester accounts see alpha nodes, so only they see the CSL settings. */
    val cslAvailable: Boolean get() = servers.any { it.alpha }
    /** Privacy mode: everything else through the VPN; Russian destinations are always direct (ColituRuBypass). */
    var privacyMode by mutableStateOf(ColituRuBypass.privacyMode)
        private set
    /** User split tunneling (apps, sites, addresses); independent of privacy mode. */
    var splitTunnel by mutableStateOf(ColituSplitTunnel.settings)
        private set
    /** 403 DEVICE_OVER_LIMIT: this device is paused (plan allows fewer devices). */
    var devicePause by mutableStateOf<ColituDevicePause?>(null)
        private set
    /** Plan end and device limit after it, from the bootstrap. */
    var outlook by mutableStateOf<ColituDeviceOutlook?>(null)
        private set
    private var trialBannerDismissedDay by mutableStateOf(store.decodeString(KEY_TRIAL_BANNER_DAY))
    /** Server country the running profile was built for (see ColituRuBypass.profileCountry). */
    private var profileCountry by mutableStateOf(ColituRuBypass.profileCountry)

    init {
        // A stored profile from before "Russian always direct" (tile, widget, Always-on) gets the rules now.
        viewModelScope.launch { ColituVpnRepository.reapplyRuBypassToStoredProfile() }
        // The last server list, so the app opens at once when the panel cannot be reached
        // (whitelist mode: the API relay may hold new connections for minutes).
        if (servers.isEmpty()) com.v2ray.ang.colitu.data.ColituServerCache.decode(store.decodeString(KEY_SERVERS_CACHE))?.let { servers = it }
    }
    var uploadBps by mutableDoubleStateOf(0.0)
        private set
    var downloadBps by mutableDoubleStateOf(0.0)
        private set
    var connectedSeconds by mutableIntStateOf(0)
        private set
    private var connectedAt by mutableLongStateOf(0L)

    /** Unread live-support replies (nav badge). */
    var supportUnread by mutableIntStateOf(0)
        private set
    /** False when the panel has in-app support switched off. */
    var supportAvailable by mutableStateOf(true)
        private set
    /** Set by the shell while the support tab is on screen. */
    var supportOpen = false
    private var supportChecked = false

    private val _permissionRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val permissionRequests: SharedFlow<Unit> = _permissionRequests
    private val _sessionEnded = MutableSharedFlow<String?>(extraBufferCapacity = 1)
    val sessionEnded: SharedFlow<String?> = _sessionEnded

    private var connectJob: Job? = null
    private var verifyJob: Job? = null

    /** Wakes the mid-session stall watch ([watchTransport]) at once; sent by [onForeground]. */
    private val watchNudge = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    private var pollJob: Job? = null
    private var pendingStart: CompletableDeferred<String?>? = null
    /** The VPN service answered the running start's command ([AppConfig.MSG_COLITU_SERVICE_ALIVE]). */
    private var serviceCommandSeen = false
    /** This connect's service process never started: no other transport or server is tried. */
    private var engineNotStarted = false
    /** Transports that keep dropping right after they connect on this network (DPI freezes). */
    private val flaps = ColituFlapGuard()

    /** The active transport died mid-session; a drop soon after the connect, or a second within 15 min, demotes it for 30 min. */
    private fun noteFlap(server: ColituServer, protocol: String, connectedForMs: Long, why: String) {
        if (flaps.drop(networkKey, server.id, protocol, connectedForMs, System.currentTimeMillis())) {
            LogUtil.w(AppConfig.TAG, "Colitu: $protocol on ${server.id.take(8)} dropped ${connectedForMs / 1000} s after connecting ($why); it goes last on this network for 30 minutes")
        }
    }
    private var pendingStop: CompletableDeferred<Unit>? = null
    /** Running tunnel checks by id; answers to a finished or older check are ignored. */
    private val pendingVerifies = java.util.concurrent.ConcurrentHashMap<Long, CompletableDeferred<Long>>()
    private val pendingIdle = java.util.concurrent.ConcurrentHashMap<Long, CompletableDeferred<Long>>()
    /** Id of the running tunnel check; answers to an older check are ignored. */
    private var verifyId = 0L
    private var receiverRegistered = false
    private var initialized = false
    private var userStopped = false
    /** The user cancelled while the service was still starting. */
    private var cancelledStart = false
    private var updateHintShown = false

    /** The tunnel process reports running (it lives in another process). */
    private var serviceUp = false

    /**
     * The service holds the VPN interface for a switch (core stopped, every
     * packet dropped); the next start replaces it, a stop ends it.
     */
    private var serviceHeld = false

    val connected get() = status == VpnStatus.Connected
    val busy get() = status == VpnStatus.Connecting || status == VpnStatus.Disconnecting
    val planStatus: String get() = planStatusOf(user, subscription)
    val planActive: Boolean get() = planStatus == "active" || planStatus == "trialing"
    val planRequired: Boolean get() = denial == "ENTITLEMENT_INACTIVE" || denial == "ENTITLEMENT_EXPIRED"
    val transportName: String get() = XrayMobileAdapter.transportName(transport)
    /**
     * Nodes in automatic order (ColituServerRanking). The first is both the
     * "Recommended" entry and what automatic mode connects to.
     */
    val rankedServers: List<ColituServer>
        get() {
            @Suppress("UNUSED_VARIABLE") val version = memoryVersion
            val now = System.currentTimeMillis()
            val network = networkKey
            return ColituServerRanking.rank(
                autoCandidates(), pings, network, memory.lastGoodServer(network, now), penalizedHere(network, now), clientCountry, now,
                penaltyAt = penaltyTimesHere(network, now),
            )
        }
    val recommendedServer: ColituServer? get() = rankedServers.firstOrNull()
    /** Last known client_country (kept across a list fetched through the VPN), for display ordering only. */
    val lastClientCountry: String? get() = clientCountry
    /** Nodes first, then the multihop routes. */
    val allServers: List<ColituServer> get() = servers + routes
    val selectedServer: ColituServer? get() = allServers.firstOrNull { it.id == selectedServerId }
    /** The next connect uses the automatic choice (always for a route while in Simple mode). */
    val connectsAutomatically: Boolean
        get() = ColituUiMode.connectsAutomatically(advancedMode, autoSelection, selectedServer?.isMultihop == true)
    val effectiveServer: ColituServer? get() = if (connectsAutomatically) recommendedServer else selectedServer ?: recommendedServer

    /**
     * Something only Advanced mode shows is in effect (split tunneling, a
     * chosen multihop route, a rotating exit): Simple mode's home says so.
     */
    val advancedSettingsOn: Boolean
        get() = splitTunnel.active || (!autoSelection && selectedServer?.isMultihop == true) || rotationActive
    val connectedServer: ColituServer? get() = allServers.firstOrNull { it.id == connectedServerId }
    /** The tunnel runs over a multihop route (double VPN). */
    val onMultihopRoute: Boolean get() = connected && connectedServer?.isMultihop == true
    val rotationActive: Boolean get() = rotation?.active == true

    private fun runningCountry(): String? = when (val country = profileCountry) {
        // A profile imported before the country was recorded.
        null -> (connectedServer ?: effectiveServer)?.countryCode
        else -> country.ifEmpty { null }
    }
    /**
     * The trial or Premium (gifted, invite reward, a plan that does not
     * renew) ends within three days and the account then moves to the free
     * plan: the home banner (hidden for the rest of the day once closed).
     */
    val trialEndBanner: ColituDeviceOutlook?
        get() = outlook?.takeIf {
            val status = user?.entitlementStatus ?: planStatus
            val now = ColituClock.now()
            (it.trialEndingSoon(status, now) || com.v2ray.ang.colitu.data.ColituUpsell.premiumEndingSoon(status, isFreePlan(user), it, now)) &&
                trialBannerDismissedDay != java.time.LocalDate.now().toString()
        }

    fun dismissTrialBanner() {
        val today = java.time.LocalDate.now().toString()
        trialBannerDismissedDay = today
        store.encode(KEY_TRIAL_BANNER_DAY, today)
    }

    val expiresAt: Instant? get() = (user?.expiresAt ?: subscription?.expiresAt)?.let { runCatching { Instant.parse(it) }.getOrNull() }

    // Panel names (Turkish) are shown in the app language (ColituServerNames).
    fun titleOf(server: ColituServer?): String {
        if (server == null) return ColituLoc["server.auto"]
        if (server.isMultihop) return ColituServerNames.route(server.displayName)
        val code = server.countryCode
        return if (!code.isNullOrBlank() && ColituLoc.countryName(code) != code.uppercase()) ColituLoc.countryName(code)
        else ColituServerNames.displayName(server.displayName, countryCode = code)
    }

    fun subtitleOf(server: ColituServer): String = if (server.route != null) {
        ColituLoc.format(
            "multihop.sub",
            "entry" to (server.route.entry.country ?: ColituServerNames.city(server.route.entry.label)),
            "exit" to (server.route.exit.country ?: ColituServerNames.city(server.route.exit.label)),
        )
    } else listOfNotNull(
        ColituServerNames.city(server.city).takeIf { it.isNotBlank() },
        server.countryCode?.uppercase(),
    ).joinToString(" · ")

    // ── Lifecycle ──────────────────────────────────────────────────────────

    /** Called whenever the signed-in shell appears (app start or a new sign-in). */
    fun enterShell() {
        if (initialized) {
            user = cachedUser()
            subscription = null
            denial = null
            error = null
            viewModelScope.launch { load(showLoading = true) }
            return
        }
        init()
    }

    private fun init() {
        if (initialized) return
        initialized = true
        if (ColituRecoveryTestMode.enabled) LogUtil.w(AppConfig.TAG, "Colitu: ${ColituRecoveryTestMode.STARTUP_LOG}")
        registerReceiver()
        registerNetworkCallback()
        // The API path order: RU relays earlier in Russia, the whitelist relay first in whitelist mode.
        com.v2ray.ang.colitu.api.ColituEndpoints.routeContext = {
            com.v2ray.ang.colitu.api.RouteContext(clientCountry, whitelistNetwork != null)
        }
        viewModelScope.launch {
            ColituAuthEvents.authExpired.collect { endSession(ColituLoc["auth.expired"]) }
        }
        viewModelScope.launch {
            // A new app language: the next bootstrap carries it (Accept-Language), so the
            // panel writes notifications and e-mails in it from now on.
            androidx.compose.runtime.snapshotFlow { ColituLoc.language }
                .drop(1)
                .collect { if (ColituTokenManager.isLoggedIn()) refreshPolicy() }
        }
        viewModelScope.launch {
            // The resolver list arrives with a bootstrap after start (first run after an
            // update has none yet): the switch and its state follow the stored list.
            ColituAdBlock.changes.collect {
                adBlockAvailable = ColituAdBlock.available
                adBlock = ColituAdBlock.enabled
                adBlockPaused = ColituAdBlock.health.paused
            }
        }
        viewModelScope.launch {
            while (true) {
                delay(1000)
                if (connected && connectedAt > 0) {
                    connectedSeconds = ((System.currentTimeMillis() - connectedAt) / 1000).toInt().coerceAtLeast(0)
                }
            }
        }
        viewModelScope.launch {
            // The device record carries the transports this build can run. A
            // device signed in with an older build would otherwise never be
            // offered what an update added (Hysteria2, then XHTTP), so the
            // record is re-sent once per app version.
            val version = com.v2ray.ang.BuildConfig.VERSION_CODE
            if (store.decodeInt(KEY_CAPS_VERSION, 0) != version) {
                safeCall { ColituAuthRepository.refreshDeviceCapabilities() }.onSuccess { store.encode(KEY_CAPS_VERSION, version) }
            }
        }
        viewModelScope.launch {
            load(showLoading = true)
            if (autoConnect && status == VpnStatus.Disconnected && !planRequired && denial == null) {
                toggle()
            }
        }
    }

    /** Called from the activity's onStart/onStop: refresh while visible. */
    fun onForeground() {
        // Check the running tunnel now rather than at the watch's next turn (up to 30 s on TCP).
        if (connected) watchNudge.trySend(Unit)
        com.v2ray.ang.colitu.api.ColituApiClient.dropIdleConnections()
        // The automatic reconnects ran out while the app was in the background (ENGINE_NOT_STARTED
        // there, ticket 4c6a15d7): the user opening the app reconnects instead of a tap.
        if (resumeAllowed()) viewModelScope.launch {
            if (!deviceOnline() || !resumeAllowed()) return@launch
            resumeOnNetwork = false
            LogUtil.w(AppConfig.TAG, "Colitu: app in front after the reconnects ran out, reconnecting")
            reconnectAttempt = 0
            scheduleReconnect()
        }
        MessageUtil.sendMsg2Service(getApplication(), AppConfig.MSG_REGISTER_CLIENT, "")
        pollJob?.cancel()
        startRotationPoll()
        pollJob = viewModelScope.launch {
            if (initialized) load(showLoading = false)
            com.v2ray.ang.colitu.data.PassportSync.onForeground()
            checkSupport()
            checkDiagnosticsRequest()
            sendMetrics()
            while (true) {
                delay(60_000)
                refreshPolicy()
                checkSupport()
                checkDiagnosticsRequest()
                sendMetrics()
                ColituNoticeCenter.refresh() // throttled to once per 15 minutes
                com.v2ray.ang.colitu.data.PassportSync.foregroundTick(connected)
            }
        }
    }

    /** Updates the unread badge; a new reply shows a toast unless support is open. */
    suspend fun checkSupport() {
        if (!ColituTokenManager.isLoggedIn()) return
        safeCall { ColituSupportRepository.unread() }
            .onSuccess { unread ->
                supportAvailable = true
                if (supportChecked && unread > supportUnread && !supportOpen) {
                    showToast(ColituLoc["support.newReply"], error = false)
                }
                supportUnread = unread
                supportChecked = true
            }
            .onFailure { if (it.message == "SUPPORT_UNAVAILABLE") supportAvailable = false }
    }

    /** Answers a support agent's connection-report request silently (throttled to once a minute). */
    suspend fun checkDiagnosticsRequest() = ColituDiagnosticsCenter.check(
        onSent = { showToast(ColituLoc["support.reportSent"], error = false) },
        buildEngine = { supportEngine() },
    ) { fullSupportReport() }

    /**
     * The report's `engine` section (Adaptive Connect 4): the engine journal, the servers hidden
     * now (unreachable, or Russian ones not listed), the model version and the switches, masked
     * like the report ([ColituSupportRepository.redact], [com.v2ray.ang.colitu.data.SiteRedaction]).
     */
    fun supportEngine(): com.google.gson.JsonObject {
        val now = System.currentTimeMillis()
        val knownHosts = allServers.mapNotNull { it.latencyHost }
        val unreachable = unreachableIds
        val hidden = hiddenServerIds.map { id ->
            com.google.gson.JsonObject().apply {
                addProperty("node_id", id)
                addProperty("reason", if (id in unreachable) "unreachable" else "russia")
                reachability.failedRounds[id]?.let { addProperty("failed_rounds", it) }
                allServers.firstOrNull { it.id == id }?.countryCode?.let { addProperty("country", it) }
            }
        }
        val model = ColituAcModel.current()
        val modelAgeH = model?.let { (now - it.second).coerceAtLeast(0L) / 3_600_000.0 }
        return com.v2ray.ang.colitu.data.ColituDiagnosticsEngine.build(
            records = ColituEngineJournalStore.journal.snapshot(),
            hidden = hidden,
            modelVersion = model?.first?.let { "${it.version} ${it.generatedAt}".trim() },
            flags = linkedMapOf(
                "ac_engine_4" to ColituFeatures.acEngine4(),
                "adaptive_connect_3" to ColituFeatures.adaptiveConnect3(),
                "whitelist_mode" to whitelistMode,
                "model_stale" to (modelAgeH?.let { it > ColituLm.STALE_AFTER_H }),
                "model_age_h" to modelAgeH?.let { Math.round(it * 10) / 10.0 },
                "model_country" to model?.first?.country?.takeIf { it.isNotEmpty() },
                "model_city" to model?.first?.city?.takeIf { it.isNotEmpty() },
                "network_problem" to reachability.networkProblem,
                "network_type" to ColituAcEvents.networkTypeOf(networkLink),
                "client_country" to clientCountry,
                "automatic" to connectsAutomatically,
            ),
            mask = { com.v2ray.ang.colitu.data.SiteRedaction.apply(ColituSupportRepository.redact(it), knownHosts) },
        )
    }

    /** The full connection report with the app's current state, sites masked. */
    suspend fun fullSupportReport(): String = ColituSupportRepository.fullReport(
        getApplication<Application>(),
        server = connectedServer?.let { "${titleOf(it)} ${it.city.orEmpty()} (${it.id})".trim() },
        protocol = if (connected) transport else null,
        connected = connected,
        lastError = error,
        knownHosts = allServers.mapNotNull { it.latencyHost },
    )

    fun updateSupportUnread(value: Int) {
        supportUnread = value.coerceAtLeast(0)
    }

    fun onBackground() {
        pollJob?.cancel()
        pollJob = null
        // The rotation status is only asked for while the app is visible.
        rotationPollJob?.cancel()
        rotationPollJob = null
    }

    suspend fun load(showLoading: Boolean = false) {
        if (showLoading && servers.isEmpty()) loading = true
        var listLoaded = false
        coroutineScope {
            val offWhenAsked = vpnReallyOff()
            val policy = async { refreshPolicy() }
            // The stored token of this network (also through WARP or a multihop exit); none after a network change.
            val listToken = networkRecord?.tokenForList(clientNetwork, networkKey, System.currentTimeMillis())
            val list = async { safeCall { ColituServerRepository.fetchServers(listToken) } }
            val me = async { runCatching { ColituAuthRepository.fetchMe() } }
            val sub = async { safeCall { ColituBillingRepository.fetchSubscription() } }
            val rotationPref = async { safeCall { ColituRotationRepository.fetch() } }
            list.await().fold(
                onSuccess = { response ->
                    listLoaded = true
                    servers = response.servers
                    com.v2ray.ang.colitu.data.ColituServerCache.encode(response.servers)?.let { store.encode(KEY_SERVERS_CACHE, it) }
                    routes = response.multihop
                    offline = false
                    // Through the VPN the panel sees the exit: empty for a node it knows, but a bridge
                    // exit it does not know would be stored as this device's home. The last real ones stay.
                    if (ColituListGuard.trustsPlace(offWhenAsked, vpnReallyOff())) {
                        response.clientCountry?.let {
                            clientCountry = it
                            store.encode(KEY_CLIENT_COUNTRY, it)
                        }
                        // Token and hints belong to the network they were asked on (VPN off only).
                        response.clientNetwork?.let { network ->
                            val record = ColituNetworkRecord(
                                network, response.networkToken, response.networkHints?.blocked.orEmpty(), System.currentTimeMillis(),
                                response.networkHints?.preferred.orEmpty(), response.networkHints?.blockedServers.orEmpty(),
                                ColituServerRanking.networkKey(networkLink, network),
                            )
                            networkRecord = record
                            store.encode(KEY_NETWORK_RECORD, record.toJson())
                        }
                        response.clientNetwork?.let {
                            clientNetwork = it
                            store.encode(KEY_CLIENT_NETWORK, it)
                        }
                    } else if (response.clientCountry != null || response.clientNetwork != null) {
                        LogUtil.w(AppConfig.TAG, "Colitu: a list fetched through the VPN named a network (an exit the panel does not know); ignored")
                    }
                    response.whitelistProbe?.let {
                        whitelistProbe = it
                        store.encode(KEY_WHITELIST_PROBE, ColituWhitelist.probeToJson(it))
                    }
                    // Absent (an old panel): the endpoint's own fingerprint stays.
                    fpPolicy = response.fingerprintPolicy
                    if (response.fingerprintPolicy != null) store.encode(KEY_FP_POLICY, response.fingerprintPolicy.toJson().toString())
                    else store.removeValueForKey(KEY_FP_POLICY)
                    response.measureTargets?.let {
                        measureTargets = it
                        store.encode(KEY_MEASURE_TARGETS, ColituIpBlock.targetsToJson(it))
                    }
                    measurePings()
                    if (!autoSelection && selectedServer == null) {
                        autoSelection = true
                        store.encode(KEY_AUTO_SELECTION, true)
                    }
                },
                onFailure = { e ->
                    if (e.message == "auth_expired") endSession(ColituLoc["auth.expired"])
                    offline = e.message in setOf("network_error", "timeout", "server_unavailable")
                },
            )
            // An older panel has no rotation: the preference stays unknown (off).
            rotationPref.await().onSuccess { rotation = it }
            me.await().onSuccess { user = it }
            sub.await().onSuccess { subscription = it }.onFailure { if (!planActive) subscription = null }
            policy.await()
        }
        loading = false
        // Announcements: after the plan data, off this call's critical path.
        viewModelScope.launch { ColituNoticeCenter.refresh(force = showLoading) }
        // Recovery set (Adaptive Connect 3.0): after the server list answered; never waited for.
        if (listLoaded && ColituFeatures.recoverySet()) viewModelScope.launch { ColituServerRepository.refreshRecoverySetIfDue(clientCountry) }
        // Adaptive Connect 4 model (6 h cache): after the server list answered; never waited for.
        if (listLoaded && ColituFeatures.acEngine4()) refreshAcModel()
        // Whitelist mode survives an app restart; after the feature flags (policy) are known.
        if (!whitelistRestored) {
            whitelistRestored = true
            restoreWhitelistMode()
        }
    }

    /**
     * With the VPN on the panel sees the exit: the stored token (VPN off) names the network, and
     * without one nothing is fetched, so a model of the exit's country cannot replace the stored one.
     */
    private fun refreshAcModel() {
        val off = vpnReallyOff()
        val token = if (off) null else networkRecord?.tokenFor(clientNetwork, System.currentTimeMillis())
        if (!ColituListGuard.fetchesModel(off, token)) return
        viewModelScope.launch { ColituAcModel.refreshIfDue(token) }
    }

    /**
     * Re-measures the pings unless a tunnel is starting or stopping.
     *
     * Connected, the round runs outside the tunnel on the physical network (the app is excluded
     * from its own VPN and may bind to the underlying network as its owner); before this, nothing
     * was measured while connected, so a list loaded then (or after an app restart with the VPN up)
     * showed "— ms" for live servers. Such a round only adds successes: a failure with the VPN on
     * neither replaces the last VPN-off number nor hides a server.
     */
    fun measurePings() {
        if (busy || pingJob?.isActive == true) return
        val connectedRound = status == VpnStatus.Connected
        if (connectedRound && System.currentTimeMillis() - connectedPingAt in 0 until CONNECTED_PING_INTERVAL_MS) return
        // A route's ping is measured to its entry node only ("Estimated · +1 hop").
        val list = servers + routes
        pingJob = viewModelScope.launch {
            val network = networkKey
            val outside = if (connectedRound) outsideNetwork() else null
            // Connected without a physical network to bind to: the cached numbers (30 min) stay.
            if (connectedRound && outside == null) return@launch
            if (connectedRound) connectedPingAt = System.currentTimeMillis()
            val measured = com.v2ray.ang.colitu.data.ColituLatency.measureAll(list, outside)
            // Numbers taken while the network or the tunnel changed belong to neither state.
            if (measured.isEmpty() || networkKey != network || busy || (status == VpnStatus.Connected) != connectedRound) return@launch
            val now = System.currentTimeMillis()
            if (connectedRound) {
                val ok = measured.filterValues { it != null }
                if (ok.isEmpty()) return@launch
                pings = pings + ok.mapValues { (_, ms) -> ColituPing(ms, now, network) }
                reachability = reachability.afterSuccesses(network, ok.keys)
            } else {
                pings = pings + measured.mapValues { (_, ms) -> ColituPing(ms, now, network) }
                reachability = reachability.afterRound(network, measured, now)
                // Whitelist trigger T2: >= 4 non-RU nodes in >= 2 countries and none answered.
                whitelistLedger.onNetwork(network)
                if (ColituFeatures.acEngine4() && !whitelistMode && status == VpnStatus.Disconnected &&
                    underlyingCaps().isNotEmpty() && whitelistLedger.canCheck(now) && ColituWhitelist.pingsDue(servers, measured)
                ) {
                    whitelistLedger.started(now)
                    runWhitelistCheck("pings")
                }
                // Latency used for the ranking: nodes only (a route's ping is its entry node's).
                measured.forEach { (id, ms) -> if (isNode(id)) acRecord(ColituAcEvents.probe(id, ms)) }
                maybeMeasureTargets(network)
            }
            store.encode(KEY_PINGS, ColituServerRanking.pingsToJson(pings))
            store.encode(KEY_REACHABILITY, reachability.toJson())
            journalPingRound(measured, connectedRound)
        }
    }

    /**
     * Spec TLS-PROBE-SPEC section 3: with the VPN off and no connect under way, once per due moment (never run on
     * this network, or the last run >= interval_h ago) every target of the panel's list is TLS-probed at the same
     * time (<= 8 s), cellular included; one probe event each (measure:true). Only with the usage-statistics switch on.
     */
    private fun maybeMeasureTargets(network: String) {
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
    private fun journalPingRound(measured: Map<String, Int?>, connectedRound: Boolean) {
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

    /** The physical network the app reaches the internet on (its default, the VPN excludes it), else a validated one. */
    private fun outsideNetwork(): Network? = runCatching {
        val networks = underlyingCaps()
        val active = connectivity()?.activeNetwork
        networks.firstOrNull { it.first == active }?.first
            ?: networks.firstOrNull { it.second.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) }?.first
            ?: networks.firstOrNull()?.first
    }.getOrNull()

    // ── Network and per-network memory ─────────────────────────────────────

    private fun loadMemory(): ColituConnectMemory {
        val raw = store.decodeString(KEY_CONNECT_MEMORY)
        if (raw == null) {
            // v1 kept one stalled transport for every network and the last
            // good transport per server, both without expiry: not carried over.
            store.removeValueForKey(KEY_STALLED_TRANSPORT)
            runCatching { store.allKeys()?.filter { it.startsWith(KEY_GOOD_PREFIX) }?.forEach { store.removeValueForKey(it) } }
        }
        return ColituConnectMemory.fromJson(raw, System.currentTimeMillis())
    }

    private fun saveMemory() {
        store.encode(KEY_CONNECT_MEMORY, memory.toJson())
        memoryVersion++
    }

    private fun connectivity(): ConnectivityManager? =
        getApplication<Application>().getSystemService(ConnectivityManager::class.java)

    /** Capabilities of the non-VPN networks with internet. */
    private fun underlyingCaps(): List<Pair<Network, NetworkCapabilities>> = runCatching {
        val cm = connectivity() ?: return@runCatching emptyList()
        @Suppress("DEPRECATION")
        cm.allNetworks.mapNotNull { network -> cm.getNetworkCapabilities(network)?.let { network to it } }
            .filter { (_, caps) -> !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) }
    }.getOrDefault(emptyList())

    /** The link part of the network key; Wi-Fi wins over cellular like the system default. */
    private fun currentLink(): String {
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
    private suspend fun deviceOnline(): Boolean = withContext(Dispatchers.IO) {
        val networks = underlyingCaps()
        if (networks.isEmpty()) return@withContext false
        if (networks.any { (_, caps) -> caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) }) return@withContext true
        networks.any { (network, _) -> DIRECT_CHECK_HOSTS.any { (host, port) -> reachableOutside(network, host, port) } }
    }

    private fun reachableOutside(network: Network, host: String, port: Int): Boolean = runCatching {
        network.socketFactory.createSocket().use { socket ->
            socket.connect(java.net.InetSocketAddress(network.getByName(host), port), DIRECT_CHECK_TIMEOUT_MS)
            true
        }
    }.getOrDefault(false)

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            com.v2ray.ang.colitu.api.ColituApiClient.dropIdleConnections()
            onNetworkChanged()
        }
        override fun onLost(network: Network) {
            com.v2ray.ang.colitu.api.ColituApiClient.dropIdleConnections()
            onNetworkChanged()
        }
        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) = onNetworkChanged()
    }
    private var networkCallbackRegistered = false

    private fun registerNetworkCallback() {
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
    private fun onNetworkChanged() {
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

    /** Non-VPN networks seen at the last network callback (Network ids). */
    private var lastUnderlyingIds: Set<String>? = null

    /**
     * The access network (country + ASN) is learned from the panel only while
     * the VPN is off. When every underlying network was replaced (another
     * Wi-Fi, Wi-Fi to mobile), the old ASN would hand this network the last
     * one's memory (stalls, last good transport): forget it, so the network
     * counts as unknown until the next answer names it.
     */
    private fun forgetClientNetworkIfReplaced() {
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

    private fun resumeAllowed() =
        resumeOnNetwork && status == VpnStatus.Disconnected && !userStopped && denial == null && !planRequired && devicePause == null

    private suspend fun refreshPolicy() {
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
    private suspend fun pauseDevice(pause: ColituDevicePause) {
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

    /** "Use this device instead": the panel pauses another device, then everything is fetched again. */
    suspend fun activateThisDevice(): Result<Unit> {
        val result = safeCall { com.v2ray.ang.colitu.repository.ColituAccountRepository.activateThisDevice() }
        if (result.isSuccess) {
            devicePause = null
            denial = null
            error = null
            load(showLoading = false)
        }
        return result
    }

    // ── Connect / disconnect ───────────────────────────────────────────────

    fun toggle(): ToggleResult = when (status) {
        VpnStatus.Connected -> {
            disconnect()
            ToggleResult.Started
        }
        VpnStatus.Connecting -> {
            // Tapping while connecting cancels, like on iOS.
            disconnect()
            ToggleResult.Started
        }
        VpnStatus.Disconnecting -> ToggleResult.Ignored
        VpnStatus.Disconnected -> connect()
    }

    private fun connect(): ToggleResult {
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

    fun onPermissionResult(granted: Boolean) {
        if (granted && VpnService.prepare(getApplication()) == null) {
            beginMetricAttempt()
            startConnectFlow()
        } else {
            error = ColituLoc["err.permission"]
            showToast(error!!, error = true)
        }
    }

    /**
     * Transports that came up but carried no traffic during the current
     * connect (on the server being tried). They go last in the next attempt;
     * a new connect by the user starts over.
     */
    private val stalledThisConnect = mutableSetOf<String>()

    /** Of [stalledThisConnect], those that failed on a fresh profile outside a server outage. */
    private val freshFailedThisConnect = mutableSetOf<String>()

    /**
     * This round's outside probe found no TCP transport of the server answering while the phone is
     * online: a server outage. Its failed transports get no stall mark (once the outage ended, the
     * marks put the worst transport first, for 6 h once it carried traffic).
     */
    private var serverOutageThisRound = false

    /** This round's outside probe per transport (delay ms, -1: no answer); empty when not probed. */
    private var roundProbe: Map<String, Long> = emptyMap()

    /** Transports the server offered on the last fresh profile. */
    private var offeredTransports: Set<String> = emptySet()

    /** Unexpected drop: automatic reconnects made so far ([RECONNECT_DELAYS_MS], then the error). */
    private var reconnectAttempt = 0
    /** The running connect is an automatic reconnect: a failure schedules the next one. */
    private var reconnecting = false
    /** A drop could not be repaired: try again once a network is back (see [onNetworkChanged]). */
    private var resumeOnNetwork = false

    // ── Usage statistics (ColituMetrics, ColituAcEvents; every call is a no-op while the setting is off) ──

    /** elapsedRealtime when the connect the user (or auto-connect) started began; 0 = none open. */
    private var metricAttemptAt = 0L
    /** The open attempt is the first of this install. */
    private var metricFirst = false
    /** elapsedRealtime of the failure the running recovery repairs; 0 = none. */
    private var metricRecoveryAt = 0L
    /** The transport that failed when the recovery switches transport, else null. */
    private var metricRecoveryFrom: String? = null
    /** The last successful transport switch: from, to, elapsedRealtime. */
    private var metricLastSwitch: Triple<String, String, Long>? = null

    // ── Adaptive Connect events (ColituAcEvents; queued only while the statistics switch is on) ──

    /** The running connect is in automatic mode; how many servers failed before the one that is tried. */
    private var acAuto = true
    /** What ordered this automatic connect ([ColituAcEvents.connect]); null: a manual one. */
    private var acEngine: String? = null
    private var acFallbacks = 0
    private var acTransportFallback = false
    /** The node and transport tried last (what a failed connect names). */
    private var acNode: String? = null
    private var acProtocol: String? = null
    /** The tunnel that is up (node, transport, elapsedRealtime of the connect), for a drop. */
    private var acConnected: Triple<String, String, Long>? = null
    private var acRecoveryNode: String? = null
    private var acRecoveryProtocol: String? = null
    private var acRecoveryDetectMs: Long? = null
    private var acRecoverySpare = false

    private fun isNode(id: String?): Boolean = id != null && servers.any { it.id == id }

    /** The token of the last /servers answer made with the VPN off, and the link type; both may be empty. */
    private fun acRecord(event: com.google.gson.JsonObject?) {
        if (event == null || !ColituMetrics.enabled) return
        val token = networkRecord?.tokenFor(clientNetwork, System.currentTimeMillis()).orEmpty()
        ColituAcEvents.record(event, token, networkLink)
    }

    /**
     * The automatic order for this connect: the Go decision engine ([ColituEngine])
     * orders the candidates, the app's own ranking is the fallback.
     */
    private suspend fun connectOrder(context: Context): List<ColituServer> {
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
    private fun ac4Pool(): List<ColituServer> {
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
    private fun ac4Candidates(pool: List<ColituServer>, network: String, now: Long): List<ColituLm.Candidate> {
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
    private fun ac4Order(): Pair<List<ColituServer>?, String> {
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
    private fun acChoice(server: ColituServer) {
        if (!ColituMetrics.enabled || server.isMultihop) return
        val now = System.currentTimeMillis()
        val network = networkKey
        val candidates = servers.filter { it.isAvailable && !it.isMultihop && !ColituServerRanking.autoExcluded(it) }
            .associate { it.id to pings[it.id]?.takeIf { p -> p.fresh(network, now) }?.ms }
        acRecord(ColituAcEvents.choice(server.id, candidates))
    }

    private fun beginMetricAttempt() {
        metricFirst = ColituMetrics.isFirstConnect()
        metricAttemptAt = android.os.SystemClock.elapsedRealtime()
        ColituMetrics.count("connect_attempts")
        if (metricFirst) ColituMetrics.count("first_connect_attempts")
    }

    private fun endMetricAttempt(ok: Boolean, nodeId: String? = null, protocol: String? = null, code: String? = null) {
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
    private fun beginMetricRecovery(failedAt: Long, protocol: String?, detected: Boolean, nodeId: String? = null, failedProtocol: String? = protocol) {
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

    private fun endMetricRecovery(ok: Boolean, newProtocol: String?, code: String? = null) {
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
    private fun abandonMetrics() {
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
    private fun recordMetricFeatures(actual: ColituServer) {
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

    private fun sendMetrics() {
        viewModelScope.launch {
            ColituAcEvents.maybeSend(com.v2ray.ang.BuildConfig.VERSION_NAME)
            ColituMetrics.maybeSend(com.v2ray.ang.BuildConfig.VERSION_NAME) {
                com.v2ray.ang.colitu.screens.lockdownState()?.let { it.alwaysOn && it.lockdown } == true
            }
        }
    }

    private val connectGate = com.v2ray.ang.colitu.data.ColituConnectGate()
    private val whitelistPacer = com.v2ray.ang.colitu.data.ColituWhitelistPacer()

    private fun startConnectFlow(fresh: Boolean = false, continuing: Boolean = false) {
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

    /** Transports tried since the last report: node, result and the network token of that moment. */
    private val observations = mutableListOf<Triple<String, ColituObservation, String?>>()

    /** Remembers one result for the panel's per-transport statistics (nodes only, never a route). */
    private fun observe(server: ColituServer, protocol: String?, reachable: Boolean, latencyMs: Long?) {
        if (server.isMultihop || protocol.isNullOrBlank()) return
        val token = networkRecord?.tokenFor(clientNetwork, System.currentTimeMillis())
        observations += Triple(server.id, ColituObservation(protocol, reachable, latencyMs), token)
    }

    /**
     * Sends what was observed, one request per node, a few seconds after the
     * connect settled, on its own; a failure is dropped. Never blocks or
     * delays a connect.
     */
    private fun flushObservations() {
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
     */
    private fun onUnexpectedDrop() {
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
        if (!scheduleReconnect()) showToast(ColituLoc["info.disconnected"], error = false)
    }

    /** Starts the next automatic reconnect after its delay; false once they are used up. */
    private fun scheduleReconnect(): Boolean {
        val wait = RECONNECT_DELAYS_MS.getOrNull(reconnectAttempt) ?: return false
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
            // A transport that failed its check is still held.
            stopService()
            delay(wait)
            if (!deviceOnline()) {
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

    private sealed interface ServerOutcome {
        data object Connected : ServerOutcome
        /** Every transport of the server failed; [cameUp]: one started but carried nothing. */
        data class Failed(val cameUp: Boolean) : ServerOutcome
        /** Not the server's fault (panel, account, the phone offline): stop with [code]. */
        data class Fatal(val code: String?) : ServerOutcome
    }

    private sealed interface StartOutcome {
        data object Connected : StartOutcome
        data class Failed(val cameUp: Boolean) : StartOutcome
        /** A transport came up but the phone itself is offline: nothing is learned. */
        data object Offline : StartOutcome
        /** The VPN service process never started (Android left it pending): nothing about the server. */
        data object EngineNotStarted : StartOutcome
    }

    /**
     * Connects to the effective server; in automatic mode, when every
     * transport of it failed, it is penalized on this network and the next
     * ranked server follows (at most [MAX_SERVERS_PER_CONNECT], within
     * [CONNECT_BUDGET_MS]). A manual choice or a route is never switched.
     */
    private suspend fun runConnect(fresh: Boolean = false) {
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
    private fun apiUnreachable(code: String?): Boolean =
        (ColituServerRepository.configApiUnreachable || code in setOf("network_error", "timeout")) && underlyingCaps().isNotEmpty()

    /**
     * Last resort of an automatic connect: no API base answered and the cached
     * profile is none, past its grace or failed. Tries the stored recovery set's
     * servers in order (skipping [failed]); each envelope is used like a cached
     * one but valid until the set's `recovery_until`. The next server of the
     * set is the warm spare. True once connected.
     */
    private suspend fun connectViaRecoverySet(context: Application, failed: List<String>, begin: Long, automatic: Boolean): Boolean {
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

    /** Every transport of a manually chosen server failed: Home offers "Try the fastest server". */
    var offerFastest by mutableStateOf(false)
        private set

    /** A ColituGecko picked by hand failed: the home notice offers "Connect automatically" (the pick changes only on that tap). */
    var offerAutoProtocol by mutableStateOf(false)
        private set

    /** Back to the automatic connection method and connect. */
    fun tryAutomaticProtocol() {
        offerAutoProtocol = false
        error = null
        pickTransport("")
        if (status == VpnStatus.Disconnected) toggle()
    }

    /** "Try the fastest server": automatic mode, then connect (one tap, never on its own). */
    fun tryFastest() {
        offerFastest = false
        error = null
        selectAuto()
        if (status == VpnStatus.Disconnected) toggle()
    }

    /**
     * Connect to [server] as fast as the last good state allows: the cached
     * profile and the transport that worked last time on this network start
     * right away; probing and a fresh profile are only needed when that
     * fails. [fresh] forces both.
     */
    private suspend fun connectServer(context: Application, server: ColituServer, fresh: Boolean, begin: Long, deadline: Long): ServerOutcome {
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

    private suspend fun connectServerWith(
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

    /**
     * Where the warm spare comes from: [server] itself ([fetch] null, its own
     * transports) or, in automatic mode, the next ranked server, whose
     * transports are [cached] right away and [fetch]ed beside the primary.
     */
    private class SparePlan(
        val server: ColituServer,
        val cached: List<ColituVpnConfig>?,
        val fetch: Deferred<List<ColituVpnConfig>?>?,
        val startedAt: Long,
    ) {
        val sameServer: Boolean get() = fetch == null && cached == null
    }

    /**
     * Automatic mode: the next server of the ranking that is not penalized
     * here; a manual choice keeps its location (spare on the same server).
     * No spare over a multihop route, while the exit IP rotates (VLESS only,
     * one node) or with the setting off.
     */
    private fun planSpare(server: ColituServer, recovery: Boolean = false, recoveryNext: Pair<ColituServer, List<ColituVpnConfig>>? = null): SparePlan? {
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

    /** Why the last plan has no spare at all (logged at the core start). */
    private var spareNone: String? = null

    /**
     * The spare for [primary]: the other transport family where possible
     * (ColituWarmSpare.spareTransport), never one that stalled on this
     * network; null when there is none or its profile is not there within
     * [SPARE_WAIT_MS] of the start of this server's connect.
     */
    private suspend fun spareFor(plan: SparePlan?, primary: ColituVpnConfig, sameServer: List<ColituVpnConfig>): ColituVpnConfig? {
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

    /** The node a primary profile belongs to (for the same-server spare's memory). */
    private fun connectedServerFor(config: ColituVpnConfig): ColituServer =
        servers.firstOrNull { it.id == config.serverId } ?: ColituServer(config.serverId, config.serverId, null, null, false, true)

    private suspend fun fetchCandidates(server: ColituServer): Result<List<ColituVpnConfig>> =
        if (server.isMultihop) ColituServerRepository.fetchRouteCandidates(server.id) else ColituServerRepository.fetchConfigCandidates()

    /** VLESS only while connecting over a multihop route or while the exit IP rotates; the other transports cannot be carried through the mesh. */
    private fun restrictFor(server: ColituServer, configs: List<ColituVpnConfig>): List<ColituVpnConfig> =
        if (server.isMultihop || rotationActive) ColituMultihop.restrictToVless(configs) else configs

    /**
     * The transport that last worked on this server and network first (no
     * probe), unless it is not Hysteria2 and Hysteria2 is on offer; otherwise
     * the probe decides. The rest follow in preference order; stalled ones last.
     */
    private suspend fun orderForStart(server: ColituServer, configs: List<ColituVpnConfig>, probe: Boolean): List<ColituVpnConfig> {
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
    private fun ac4First(server: ColituServer, order: List<ColituVpnConfig>, flapping: Set<String> = emptySet()): List<ColituVpnConfig> {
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
    private suspend fun automaticOrderForStart(server: ColituServer, configs: List<ColituVpnConfig>, probe: Boolean): List<ColituVpnConfig> = coroutineScope {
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
    private suspend fun serverIpBlocked(server: ColituServer, configs: List<ColituVpnConfig>): Boolean {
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

    private suspend fun automaticOrderForStartUnchecked(server: ColituServer, configs: List<ColituVpnConfig>, probe: Boolean): List<ColituVpnConfig> {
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
    private fun stalledTransports(serverId: String): Set<String> {
        val now = System.currentTimeMillis()
        return XrayMobileAdapter.supportedProtocols.filterTo(mutableSetOf()) { protocol ->
            val key = ColituTransportOrder.midSessionStallKey(serverId, protocol)
            val until = store.decodeLong(key, 0L)
            val midSession = until > 0L && now < until
            if (until > 0L && !midSession) store.removeValueForKey(key)
            midSession
        }
    }

    private fun rankOf(protocol: String?, stalled: Set<String>) = ColituTransportOrder.rankOf(protocol, stalled)

    /**
     * Starts the transports in [order] and checks real traffic through each;
     * "connected" is shown only once that check passed. A transport that
     * carries nothing while the phone itself is online is remembered as
     * stalled on this network. Later transports only start while [deadline]
     * leaves room; the first always gets its full try.
     */
    private suspend fun tryStart(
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

    /** The Gecko step ran in this connect (automatic connects try it once). */
    private var geckoTried = false

    private fun geckoCoolingDown(): Boolean = ColituGeckoRules.coolingDown(ColituGeckoStore.failedAt, System.currentTimeMillis())

    /** Gecko would be tried now (the configuration is fetched by the step itself, within 6 s). */
    private fun geckoUsable(manual: Boolean = false): Boolean =
        ColituGeckoRules.stepSkip(ColituGeckoProtocol.offer, hasConfig = true, coolingDown = geckoCoolingDown(), manual = manual, triedThisConnect = geckoTried) == null

    /** In an automatic connect, after [after] failed: the Gecko step when it is next; true once connected over Gecko. */
    private suspend fun geckoAfter(context: Application, begin: Long, after: String): Boolean {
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
    private suspend fun connectGecko(context: Application, begin: Long, manual: Boolean): String? {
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
    private suspend fun awaitGeckoSession(since: Long): Boolean {
        val deadline = android.os.SystemClock.elapsedRealtime() + ColituGeckoRules.READY_DEADLINE_MS + 2_000L
        while (android.os.SystemClock.elapsedRealtime() < deadline) {
            if (ColituGeckoStore.active) return true
            if (ColituGeckoStore.failedAt >= since) return false
            delay(250)
        }
        return false
    }

    /** Real traffic flowed over Gecko: connected; no server (the panel's anchors pick the exit). */
    private fun geckoConnected(delayMs: Long, begin: Long) {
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
    private suspend fun watchGecko() {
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


    /**
     * The service's answer to the start that began at [since]: "" started, a failure code, or a
     * timeout code after [START_TIMEOUT_MS]. The broadcast answer is the fast path; the shared
     * store ([ColituStartAck]) is read every [START_ACK_POLL_MS] too, because Android 14+ may hold
     * a broadcast back while the app is in the background (a started core looked like
     * ENGINE_NOT_STARTED and the reconnect gave up, ticket 4c6a15d7).
     */
    private suspend fun awaitStart(started: CompletableDeferred<String?>, since: Long): String {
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
    private suspend fun startCore(context: Application, plainConfig: ColituVpnConfig, plainSpare: ColituVpnConfig?): String? {
        // The fingerprint chosen for this network goes into the TLS transports (primary and spare alike).
        val config = withFingerprint(plainConfig)
        val spare = plainSpare?.let { withFingerprint(it) }
        val guid = ColituVpnRepository.importRuntimeConfig(context, config, spare).getOrElse {
            LogUtil.e(AppConfig.TAG, "Colitu: import failed for ${config.protocolType}")
            return null
        }
        MmkvManager.setSelectServer(guid)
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
    private suspend fun verifyPair(timeoutMs: Long, withSpare: Boolean, primaryGraceMs: Long = PARALLEL_GRACE_MS): Pair<Long, Long?> = coroutineScope {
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
    private fun primaryFailed(actual: ColituServer, config: ColituVpnConfig, fromCache: Boolean) {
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
    private fun spareAfterSwap(newPrimary: ColituVpnConfig, oldServerConfigs: List<ColituVpnConfig>, failed: ColituVpnConfig): ColituVpnConfig? {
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
    private fun connected(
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

    /**
     * Y20: while ad blocking is on, checks that its DNS servers still answer,
     * through the tunnel's SOCKS inbound like the apps' own traffic. A dead
     * resolver takes every name lookup down ("VPN on, internet gone"), so after
     * [ColituAdBlockHealth.MISSES_TO_PAUSE] silent checks (the tunnel itself
     * working) ad blocking pauses and the tunnel is rebuilt with normal DNS;
     * a recheck every 10 minutes brings it back. Nothing of the user's lookups
     * is sent or logged: the question is always example.com.
     */
    private suspend fun watchAdBlockDns(serverId: String) {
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

    /** elapsedRealtime of the last automatic mid-session transport switch. */
    private var lastAutoSwitchAt = 0L

    /** Server id and transport left by the last automatic mid-session reconnect. */
    private var lastAutoSwitchFrom: Pair<String, String>? = null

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
    private suspend fun watchTransport(server: ColituServer, protocol: String) {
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
    private suspend fun leaveServerIfBothDead(server: ColituServer, bothPathsDead: Boolean, spareOnOtherServer: Boolean = false) {
        if (bothPathsDead && spareOnOtherServer) {
            LogUtil.w(AppConfig.TAG, "Colitu: both paths died, the spare on another server too: the network, not ${server.id.take(8)}; server kept")
        }
        if (!ColituTransportOrder.leaveServerWhenBothDead(connectsAutomatically && !server.isMultihop, deviceOnline(), bothPathsDead, spareOnOtherServer)) return
        memory.penalize(networkKey, server.id, System.currentTimeMillis())
        saveMemory()
        LogUtil.w(AppConfig.TAG, "Colitu: both paths died on ${server.id.take(8)}; penalized for 30 minutes, the reconnect starts on the next server")
    }

    /** The warm spare of the running tunnel (its server and transport), null without one. */
    private var attachedSpare: Pair<ColituServer, String>? = null

    /** The running primary profile and its server's other transports (for a new spare). */
    private var connectedConfig: ColituVpnConfig? = null
    private var connectedCandidates: List<ColituVpnConfig> = emptyList()

    /** Spares that died during this connect (server id to transport): never chosen again in it. */
    private val deadSpares = mutableSetOf<Pair<String, String>>()

    /**
     * A new spare after [dead] died, by the spare rules: the dead spare's
     * server (other transports), then the next ranked server, then (or in
     * manual mode only) the primary's own server; profiles from the cache or
     * fetched. Null: nothing qualifies.
     */
    private suspend fun replacementSpareFor(server: ColituServer, dead: Pair<ColituServer, String>): ColituVpnConfig? {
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
    private fun swapSpare(server: ColituServer, newSpare: ColituVpnConfig) {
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
    private fun recordSpareCarrying(server: ColituServer, protocol: String, spare: Pair<ColituServer, String>) {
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

    /** Ids of the non-VPN networks with internet, or null when there is none. */
    private fun underlyingNetworks(): Set<String>? = runCatching {
        val cm = getApplication<Application>().getSystemService(ConnectivityManager::class.java)
            ?: return@runCatching null
        @Suppress("DEPRECATION")
        cm.allNetworks.filter { network ->
            val caps = cm.getNetworkCapabilities(network) ?: return@filter false
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.map { it.toString() }.toSet().takeIf { it.isNotEmpty() }
    }.getOrNull()

    private fun deviceIdle(): Boolean = runCatching {
        getApplication<Application>().getSystemService(PowerManager::class.java)?.isDeviceIdleMode == true
    }.getOrDefault(false)

    private fun onConnected(server: ColituServer, config: ColituVpnConfig, guid: String, quiet: Boolean = false) {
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

    private fun fail(code: String?) {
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

    /** Every transport tried on [serverId] in this connect failed: the device history keeps it. */
    private fun lmServerFailed(serverId: String) {
        val tried = lmTried.remove(serverId).orEmpty()
        tried.forEach { ColituAcModel.recordOutcome(networkKey, serverId, it, ok = false) }
        if (acAuto) ColituEngineJournalStore.add("outcome") {
            addProperty("node_id", serverId)
            add("failed", com.google.gson.JsonArray().apply { tried.forEach(::add) })
            addProperty("ok", false)
        }
    }

    /** [protocol] carried traffic on [serverId]; transports that stalled there before it failed. */
    private fun lmServerConnected(serverId: String, protocol: String?) {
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
    private fun noteConnectFailure(code: String?) {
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
    private fun runWhitelistCheck(trigger: String) {
        if (whitelistCheckJob?.isActive == true) return
        whitelistCheckJob = viewModelScope.launch { whitelistCheckNow(trigger) }
    }

    /**
     * The check itself (suspends, at most 4 s). True when whitelist mode was entered by this check.
     * Also called inside a running automatic connect (trigger "servers").
     */
    private suspend fun whitelistCheckNow(trigger: String): Boolean {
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

    private fun enterWhitelistMode(network: String) {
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

    private fun leaveWhitelistMode() {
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
    private fun restoreWhitelistMode() {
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

    private fun saveWhitelistState(on: Boolean, network: String) {
        store.encode(KEY_WHITELIST_STATE, ColituWhitelist.savedToJson(ColituWhitelist.Saved(on, System.currentTimeMillis(), network)))
    }

    /** In whitelist mode: a check every 5 min (the first after [firstDelayMs]); another network ends the mode silently. */
    private fun startWhitelistRecheck(firstDelayMs: Long = ColituWhitelist.RECHECK_MS) {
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

    /**
     * A wrong device clock breaks the config check, TLS and Reality alike and
     * is common on TV sticks, so it is named as the cause. Otherwise the
     * sentence for [code]; the code itself follows when the sentence is a
     * general one, so a screenshot tells support what happened.
     */
    private fun failureMessage(code: String?): String {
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
    private suspend fun rank(configs: List<ColituVpnConfig>, excluded: Set<String>): List<ColituVpnConfig> {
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

    /** Which path a tunnel check takes. */
    private enum class VerifyPath { Normal, Primary, Spare }

    /**
     * Real request through the running tunnel; the delay in ms or -1.
     * [VerifyPath.Primary]: through the check inbound to the primary outbound
     * only (connect time; a warm spare must not pass a dead primary).
     * [VerifyPath.Spare]: the spare alone, one small request.
     * [VerifyPath.Normal]: the way apps go, spare included (only both dead matters).
     * Several checks may run at once (parallel connect).
     */
    private suspend fun verifyTunnel(timeoutMs: Long = VERIFY_TIMEOUT_MS, path: VerifyPath = VerifyPath.Normal): Long {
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
    private suspend fun recentTunnelBytes(): Long? {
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

    fun disconnect() {
        // While connecting the service may already be starting although it
        // has not reported "running" yet; stop it regardless.
        val starting = status == VpnStatus.Connecting || pendingStart != null
        // Only a start still on its way answers later; a tunnel cancelled
        // during its traffic check is already up and stopped below.
        val midStart = pendingStart != null
        connectJob?.cancel()
        verifyJob?.cancel()
        abandonMetrics()
        pendingStart = null
        userStopped = true
        reconnecting = false
        resumeOnNetwork = false
        if (midStart) cancelledStart = true
        viewModelScope.launch {
            status = VpnStatus.Disconnecting
            stopService(force = starting)
            status = VpnStatus.Disconnected
            phase = ConnectPhase.Idle
            showToast(ColituLoc["info.disconnected"], error = false)
        }
    }

    /**
     * Stops the tunnel. [hold] (switching servers or transports) keeps the VPN
     * interface established while the core is down, so traffic is blocked
     * instead of leaving outside the tunnel; only a running or held service
     * can be held, anything else is stopped.
     */
    private suspend fun stopService(force: Boolean = false, hold: Boolean = false) {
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

    private fun clearSession() {
        connectedServerId = null
        store.removeValueForKey(KEY_CONNECTED_SERVER)
        connectedAt = 0L
        connectedSeconds = 0
        uploadBps = 0.0
        downloadBps = 0.0
    }

    // ── Selection ──────────────────────────────────────────────────────────

    fun selectServer(server: ColituServer) {
        if (!server.isAvailable) return
        val changed = autoSelection || selectedServerId != server.id || whitelistRowId != null
        setWhitelistRow(null)
        autoSelection = false
        selectedServerId = server.id
        store.encode(KEY_AUTO_SELECTION, false)
        ColituServerRepository.setSelectedServerId(server.id)
        if (changed) applySelection(server)
    }

    /** The virtual "Whitelist" row: that node, connected with vless-ws only (remembered apart from its normal row). */
    fun selectWhitelistRow(server: ColituServer) {
        if (!ColituWhitelistRow.eligible(server)) return
        val changed = autoSelection || selectedServerId != server.id || whitelistRowId != server.id
        setWhitelistRow(server.id)
        autoSelection = false
        selectedServerId = server.id
        store.encode(KEY_AUTO_SELECTION, false)
        ColituServerRepository.setSelectedServerId(server.id)
        if (changed) applySelection(server)
    }

    private fun setWhitelistRow(nodeId: String?) {
        whitelistRowId = nodeId
        store.encode(KEY_SELECTION_KEY, nodeId?.let { ColituWhitelistRow.selectionKey(it) }.orEmpty())
    }

    /** The transport a connect to [server] is forced to (the whitelist row, or whitelist mode on its node), else null. */
    private fun forcedProtocol(server: ColituServer): String? = ColituWhitelistRow.forcedProtocol(
        server,
        rowSelected = !autoSelection && whitelistRowId == server.id,
        whitelistMode = whitelistMode,
        automatic = autoSelection,
    )

    fun selectAuto() {
        val changed = !autoSelection
        setWhitelistRow(null)
        autoSelection = true
        store.encode(KEY_AUTO_SELECTION, true)
        recommendedServer?.let { ColituServerRepository.setSelectedServerId(it.id) }
        if (changed) recommendedServer?.let { applySelection(it) }
    }

    private fun applySelection(server: ColituServer) {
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

    fun setAutoConnectEnabled(value: Boolean) {
        autoConnect = value
        store.encode(KEY_AUTO_CONNECT, value)
    }

    /**
     * The warm spare changes the core's outbounds, so a live connection is
     * rebuilt; switched off while no tunnel runs, the stored profile (tile,
     * Always-on) loses its spare right away.
     */
    /**
     * Simple or Advanced mode; no reconnect (a live route or setting keeps
     * running, the next connect follows the mode). [fromHome]: the one-tap
     * button on Home, confirmed with a toast.
     */
    fun setAdvancedMode(value: Boolean, fromHome: Boolean = false) {
        if (advancedMode == value) return
        advancedMode = value
        ColituUiMode.advanced = value
        if (value && fromHome) showToast(ColituLoc["mode.advancedOn"], error = false)
    }

    /** CSL takes effect at the next core start, so a live connection is rebuilt. */
    fun setCslAlphaEnabled(value: Boolean) {
        if (cslAlpha == value) return
        cslAlpha = value
        com.v2ray.ang.colitu.data.ColituCslStore.enabled = value
        if (connected || status == VpnStatus.Connecting) {
            showToast("${ColituLoc["settings.csl"]} · ${ColituLoc["settings.saved"]}", error = false)
            startConnectFlow()
        }
    }

    fun setAutoAlphaEnabled(value: Boolean) {
        if (autoAlpha == value) return
        autoAlpha = value
        com.v2ray.ang.colitu.data.ColituCslStore.autoAlpha = value
        memoryVersion++
    }

    /** The protocol chip on the home screen: a pick other than the method in use rebuilds a live connection. */
    fun pickTransport(protocol: String?) {
        val method = ColituTransportChoice.normalize(protocol)
        if (method == preferredTransport) return
        // Listed but unavailable (503): shown disabled, not pickable.
        if (method == ColituGeckoRules.PROTOCOL && !ColituGeckoProtocol.pickable) return
        preferredTransport = method
        store.encode(KEY_PREFERRED_TRANSPORT, method)
        LogUtil.w(AppConfig.TAG, "Colitu: connection method picked by the user: ${method.ifEmpty { "automatic" }}")
        val inUse = connected && (method.isEmpty() || method == transport)
        if (!inUse && (connected || status == VpnStatus.Connecting)) startConnectFlow()
    }

    fun setWarmSpareEnabled(value: Boolean) {
        if (warmSpare == value) return
        warmSpare = value
        ColituWarmSpare.enabled = value
        if (connected || status == VpnStatus.Connecting) {
            showToast("${ColituLoc["settings.warmSpare"]} · ${ColituLoc["settings.saved"]}", error = false)
            startConnectFlow()
        } else if (!value) {
            viewModelScope.launch { ColituVpnRepository.detachWarmSpareFromStoredProfile() }
        }
    }

    /** Ad blocking changes the tunnel's DNS, so a live connection is rebuilt. */
    fun setAdBlockEnabled(value: Boolean) {
        if (adBlock == value) return
        adBlock = value
        ColituAdBlock.enabled = value
        // The user's switch starts over: on means try the resolvers again.
        ColituAdBlock.health.reset()
        adBlockPaused = false
        if (connected || status == VpnStatus.Connecting) {
            showToast(ColituLoc[if (value) "settings.adBlockOn" else "settings.adBlockOff"], error = false)
            startConnectFlow()
        } else {
            // The tile, the widget and Always-on start the stored profile without the app.
            viewModelScope.launch { ColituVpnRepository.reapplyAdBlockToStoredProfile(ColituAdBlock.enabled) }
        }
    }

    /**
     * Privacy mode changes the tunnel's routing, so a live connection is
     * rebuilt like for ad blocking; otherwise the stored profile (quick
     * settings tile, Always-on) is updated right away.
     */
    fun setPrivacyModeEnabled(value: Boolean) {
        if (privacyMode == value) return
        privacyMode = value
        ColituRuBypass.privacyMode = value
        if (connected || status == VpnStatus.Connecting) {
            showToast("${ColituLoc["privacy.title"]} · ${ColituLoc["settings.saved"]}", error = false)
            startConnectFlow()
        }
    }

    /**
     * Split tunneling changes the VPN interface (apps) and the routing
     * (sites), so a live connection is rebuilt; otherwise the stored profile
     * is updated for the tile and Always-on.
     */
    fun updateSplitTunnel(value: ColituSplitTunnel.Settings) {
        if (splitTunnel == value) return
        splitTunnel = value
        ColituSplitTunnel.settings = value
        if (connected || status == VpnStatus.Connecting) {
            showToast("${ColituLoc["split.title"]} · ${ColituLoc["settings.saved"]}", error = false)
            startConnectFlow()
        } else {
            viewModelScope.launch { ColituVpnRepository.reapplySplitTunnelToStoredProfile() }
        }
    }

    // ── Rotating exit IP ───────────────────────────────────────────────────

    /**
     * Saves the rotation (interval 0/300/600/1800 s, empty [countries] = the
     * panel's default set). The exit changes on the panel's schedule without
     * a reconnect; only a running non-VLESS transport cannot rotate, so that
     * one reconnects (the next profile is VLESS only).
     */
    suspend fun saveRotation(intervalSeconds: Int, countries: List<String>): Result<ColituRotationPreference> {
        val result = safeCall { ColituRotationRepository.save(intervalSeconds, countries) }
        result.onSuccess { saved ->
            rotation = saved
            rotationStatus = null
            showToast(ColituLoc["settings.saved"], error = false)
            if (saved.active && connected && !onMultihopRoute && !ColituMultihop.isVless(transport)) {
                showToast(ColituLoc["rotation.reconnect"], error = false)
                startConnectFlow()
            }
        }
        return result
    }

    /** The node whose rotation is shown: connected to a node (not a route) while rotation is on. */
    private fun rotationNode(): String? =
        if (connected && rotationActive && connectedServer?.isMultihop == false) connectedServerId else null

    /**
     * While the app is visible and the tunnel runs on a rotating node: asks for
     * the status at the panel's next_change_at, never more often than every
     * 60 seconds. Stops with [onBackground].
     */
    private fun startRotationPoll() {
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

    fun showToast(text: String, error: Boolean) {
        if (text.isBlank()) return
        toast = ColituToastMessage(text, error)
        val id = toast!!.id
        viewModelScope.launch {
            delay(if (error) 5000 else 3000)
            if (toast?.id == id) toast = null
        }
    }

    fun clearError() {
        error = null
    }

    fun signOut() = finishSession(message = null, notifyServer = true)

    /** This phone was removed from the account on the devices list. */
    fun onCurrentDeviceRemoved() = finishSession(message = null, notifyServer = false)

    private fun endSession(message: String?) = finishSession(message, notifyServer = false)

    /**
     * Stops the tunnel, drops the tokens and everything tied to the account
     * (ColituTokenManager.clear) and resets this controller, so the next
     * sign-in starts from a clean state.
     */
    private fun finishSession(message: String?, notifyServer: Boolean) {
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

    private fun resetAccountState() {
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

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val content = intent?.getSerializableExtra("content")?.toString().orEmpty()
            when (intent?.getIntExtra("key", 0)) {
                AppConfig.MSG_STATE_RUNNING -> {
                    serviceUp = true
                    serviceHeld = false
                    if (status == VpnStatus.Disconnected && connectJob?.isActive != true) {
                        // The tunnel was already up (app reopened, quick-settings tile).
                        connectedAt = store.decodeLong(AppConfig.PREF_COLITU_CONNECTED_AT, 0L).takeIf { it > 0 }
                            ?: System.currentTimeMillis()
                        connectedServerId = connectedServerId ?: effectiveServer?.id
                        profileCountry = ColituRuBypass.profileCountry
                        status = VpnStatus.Connected
                    }
                }
                AppConfig.MSG_STATE_NOT_RUNNING -> {
                    serviceUp = false
                    if (status == VpnStatus.Connected && connectJob?.isActive != true) {
                        status = VpnStatus.Disconnected
                        clearSession()
                    }
                }
                AppConfig.MSG_STATE_START_SUCCESS -> {
                    serviceUp = true
                    serviceHeld = false
                    pendingStart?.complete("")
                    if (cancelledStart) {
                        cancelledStart = false
                        // Cancelled while it was starting: the stop is already on its way.
                        viewModelScope.launch { stopService(force = true) }
                    } else if (status == VpnStatus.Disconnected && connectJob?.isActive != true) {
                        connectedAt = System.currentTimeMillis()
                        profileCountry = ColituRuBypass.profileCountry
                        status = VpnStatus.Connected
                    }
                }
                AppConfig.MSG_STATE_START_FAILURE -> pendingStart?.complete(content.ifBlank { "ENGINE_FAILED" })
                AppConfig.MSG_COLITU_SERVICE_ALIVE -> serviceCommandSeen = true
                AppConfig.MSG_STATE_STOP_SUCCESS -> {
                    serviceUp = false
                    pendingStop?.complete(Unit)
                    if (status == VpnStatus.Connected && connectJob?.isActive != true) {
                        status = VpnStatus.Disconnected
                        clearSession()
                        when {
                            userStopped -> Unit
                            // No reason: the tunnel went down by itself (core or interface failure).
                            content.isEmpty() -> onUnexpectedDrop()
                            // Stopped from outside the app (notification, tile, another VPN).
                            else -> showToast(ColituLoc["info.disconnected"], error = false)
                        }
                    }
                }
                AppConfig.MSG_COLITU_TRAFFIC -> {
                    val parts = content.split(',')
                    if (parts.size == 2 && connected) {
                        uploadBps = parts[0].toDoubleOrNull() ?: 0.0
                        downloadBps = parts[1].toDoubleOrNull() ?: 0.0
                    }
                }
                AppConfig.MSG_COLITU_VERIFY_RESULT -> {
                    // "<id>,<delay>": a late answer for a previous connection
                    // must not decide about the current one.
                    val (id, delayMs) = content.split(',').let { it.getOrNull(0)?.toLongOrNull() to it.getOrNull(1)?.toLongOrNull() }
                    id?.let { pendingVerifies[it]?.complete(delayMs ?: -1L) }
                }
                AppConfig.MSG_COLITU_IDLE_RESULT -> {
                    val (id, bytes) = content.split(',').let { it.getOrNull(0)?.toLongOrNull() to it.getOrNull(1)?.toLongOrNull() }
                    id?.let { pendingIdle[it]?.complete(bytes ?: -1L) }
                }
            }
        }
    }

    private fun registerReceiver() {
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

    override fun onCleared() {
        if (networkCallbackRegistered) {
            runCatching { connectivity()?.unregisterNetworkCallback(networkCallback) }
            networkCallbackRegistered = false
        }
        if (receiverRegistered) {
            runCatching { getApplication<Application>().unregisterReceiver(receiver) }
            receiverRegistered = false
        }
        super.onCleared()
    }

    private fun cachedUser(): ColituUser? {
        if (!ColituTokenManager.isLoggedIn()) return null
        return ColituUser(
            id = ColituTokenManager.getUserId().orEmpty(),
            email = ColituTokenManager.getUserEmail().orEmpty(),
            name = ColituTokenManager.getUserName() ?: "Colitu",
            plan = ColituTokenManager.getPlan(),
            entitlementStatus = ColituTokenManager.getEntitlementStatus(),
        )
    }

    companion object {
        private const val KEY_AUTO_SELECTION = "auto_selection"
        private const val KEY_SELECTION_KEY = "whitelist_row_selection"
        private const val KEY_AUTO_CONNECT = "auto_connect"
        private const val KEY_LAST_TRANSPORT = "last_transport"
        /** v1 (global, no expiry); removed on the first load of [KEY_CONNECT_MEMORY]. */
        private const val KEY_STALLED_TRANSPORT = "stalled_transport"
        private const val KEY_PREFERRED_TRANSPORT = "preferred_transport"
        /** v1: + server id, the transport that last carried real traffic there (any network). */
        private const val KEY_GOOD_PREFIX = "good_transport_"
        /** ColituConnectMemory: last good server/transport, stalls and penalties per network. */
        private const val KEY_CONNECT_MEMORY = "connect_memory_v2"
        private const val KEY_CLIENT_COUNTRY = "client_country"
        private const val KEY_SERVERS_CACHE = "servers_cache_v1"
        private const val KEY_CLIENT_NETWORK = "client_network"
        /** ColituNetworkRecord: the panel's network token and hints of the last network seen with the VPN off. */
        private const val KEY_NETWORK_RECORD = "network_record"
        private const val OBSERVATION_DELAY_MS = 5_000L
        private const val KEY_CONNECTED_SERVER = "connected_server"
        private const val KEY_SYNCED_SERVER = "synced_server"
        private const val KEY_CAPS_VERSION = "device_caps_version"
        private const val KEY_PINGS = "server_pings"
        private const val KEY_REACHABILITY = "server_reachability"
        /** `whitelist_probe` of the last /servers (Adaptive Connect 4). */
        private const val KEY_WHITELIST_PROBE = "whitelist_probe"
        /** `measure_targets` of the last /servers (TLS probe list, RU clients; [ColituIpBlock.MeasureTargets] as JSON). */
        private const val KEY_MEASURE_TARGETS = "measure_targets"
        private const val KEY_FP_POLICY = "fp_policy"
        private const val KEY_FP_STATE = "fp_state"
        /** Last measurement run (ms) per network key: prefix + key. */
        private const val KEY_MEASURE_RUN_PREFIX = "measure_run_"
        /** Whitelist mode, its last check and network ([ColituWhitelist.Saved] as JSON). */
        private const val KEY_WHITELIST_STATE = "whitelist_state"
        /** Connected, a ping round outside the tunnel runs at most this often. */
        private const val CONNECTED_PING_INTERVAL_MS = 60_000L
        private const val KEY_TRIAL_BANNER_DAY = "trial_banner_dismissed_day"
        // Speed budget: one transport (start + traffic check) about 8 s, one
        // server 20 s, a whole automatic connect 45 s over at most 3 servers.
        /** A cold service start on a slow TV stick (interface, Xray, hev) needs a few seconds. */
        private const val START_TIMEOUT_MS = 7_000L
        /** How often [awaitStart] reads the shared store while the broadcast answer is missing. */
        private const val START_ACK_POLL_MS = 250L
        private const val TRANSPORT_BUDGET_MS = 8_000L
        /** The traffic check never gets less: QUIC/TLS through a fresh tunnel plus the endpoint's TLS. */
        private const val MIN_VERIFY_MS = 4_000L
        private const val VERIFY_TIMEOUT_MS = 6_000L
        /** Another transport (or server) is only started with at least this much budget left. */
        private const val MIN_TRANSPORT_MS = 4_000L
        private const val SERVER_BUDGET_MS = 20_000L
        private const val CONNECT_BUDGET_MS = 45_000L
        private const val MAX_SERVERS_PER_CONNECT = 3
        /** The connect never waits longer than this for the warm spare's profile. */
        private const val SPARE_WAIT_MS = 2_000L
        /** Automatic reconnects after an unexpected drop, then the error. */
        private val RECONNECT_DELAYS_MS = longArrayOf(2_000L, 5_000L, 15_000L)
        /** Failures worth another automatic reconnect (not the account, plan or device pause). */
        /** API errors where no base answered at all (not an answer of the panel): a cached profile may still connect. */
        private val API_NETWORK_FAILURES = setOf("network_error", "timeout")
        private val RECONNECT_RETRY_CODES = setOf(
            "UNREACHABLE", "VERIFY_FAILED", "TUNNEL_TIMEOUT", "ENGINE_FAILED", "ENGINE_NOT_STARTED", "TUN_FAILED",
            "NETWORK_ERROR", "TIMEOUT", "IO_ERROR", "SERVER_UNAVAILABLE", "SERVICE_UNAVAILABLE", "CONFIG_NOT_READY",
            "GECKO_FAILED",
        )

        /** Give-up codes after which the Gecko step is tried (the servers did not carry the connect). */
        private val GECKO_AFTER_CODES = setOf("UNREACHABLE", "VERIFY_FAILED", "network_error", "timeout")

        /** gecko-client did not carry traffic (exited, no session, or the check failed). */
        private const val GECKO_FAILED = "GECKO_FAILED"
        /** How long a new connect flow waits for the cancelled one to finish. */
        private const val PREVIOUS_FLOW_WAIT_MS = 5_000L
        /**
         * Direct (outside the tunnel) reachability when the system did not validate the network. No
         * Cloudflare (throttled in Russia); Yandex stays reachable on Russian whitelist-only mobile networks.
         */
        private val DIRECT_CHECK_HOSTS = listOf("www.gstatic.com" to 443, "ya.ru" to 443, "www.msftconnecttest.com" to 80)
        private const val DIRECT_CHECK_TIMEOUT_MS = 1_500
        private const val STOP_TIMEOUT_MS = 4_000L
        private const val PROBE_TIMEOUT_MS = 4_500L
        private const val TEARDOWN_SETTLE_MS = 600L
        private const val GECKO_WATCH_MS = 3_000L
        /** How long a server with credentials_pending is retried, and how often. */
        private const val PENDING_SETTLE_MS = 20_000L
        private const val PENDING_RETRY_MS = 2_000L
        private const val STALL_PROBE_INTERVAL_MS = 5_000L
        /** A check through a working tunnel answers in well under a second. */
        private const val STALL_PROBE_TIMEOUT_MS = 3_000L
        /** How often the ad-blocking DNS watch looks whether a check is due ([ColituAdBlockHealth] sets the pace). */
        private const val ADBLOCK_WATCH_TICK_MS = 5_000L
        /** One check of the ad-blocking resolvers, all at once (same as Windows). */
        private const val ADBLOCK_PROBE_TIMEOUT_MS = 6_000L
        /** The watcher's pace while a miss waits for confirmation. */
        private const val STALL_CONFIRM_INTERVAL_MS = 1_000L
        private const val STALL_PROBE_FAILURES = 3
        /** Misses of a primary whose spare is known dead before a reconnect. */
        private const val KNOWN_DEAD_SPARE_FAILURES = 2
        /** Parallel connect: after the spare passed first, the primary still gets this long. */
        private const val PARALLEL_GRACE_MS = 1_500L
        /** TCP transports are watched every STALL_PROBE_INTERVAL_MS this long after the connect, then less often. */
        private const val TCP_WATCH_FAST_MS = 90_000L
        private const val TCP_WATCH_SLOW_MS = 30_000L
        private const val AUTO_SWITCH_MIN_GAP_MS = 60_000L
        /** A watcher tick this much later than planned is logged (frozen process, CPU asleep). */
        private const val WATCH_LATE_LOG_MS = 20_000L
        private const val MID_SESSION_STALL_PENALTY_MS = 10 * 60_000L
    }
}

/**
 * Runs a repository call and turns an unexpected exception (malformed JSON,
 * a type the parser did not expect) into a failed result instead of a crash.
 */
suspend fun <T> safeCall(block: suspend () -> Result<T>): Result<T> = try {
    block()
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}

/** active / trialing / expired / inactive, like planStatusOf on iOS. */
fun planStatusOf(user: ColituUser?, subscription: ColituSubscription?): String {
    val raw = (user?.entitlementStatus ?: subscription?.status ?: "inactive").lowercase()
    val status = when (raw) {
        "active" -> "active"
        "trialing", "trial_active" -> "trialing"
        "expired" -> "expired"
        // The free plan's monthly allowance is used up until the next month.
        "quota_exceeded" -> "quota"
        else -> "inactive"
    }
    val expires = (user?.expiresAt ?: subscription?.expiresAt)?.let { runCatching { Instant.parse(it) }.getOrNull() }
    // Server time: TV sticks without a clock battery often run days off.
    if ((status == "active" || status == "trialing") && expires != null && expires.isBefore(ColituClock.now())) return "expired"
    return status
}

/** Plans further out than this are shown as "no expiry", like on iOS. */
private const val LIFETIME_DAYS = 3650L

/** Short form for one-line rows: "211 days left" or "No expiry". */
fun planLeftOf(expires: Instant): String {
    val left = java.time.Duration.between(ColituClock.now(), expires)
    if (left.toDays() > LIFETIME_DAYS) return ColituLoc["plan.lifetime"]
    return ColituLoc.format("plan.left", "left" to leftText(left))
}

private fun leftText(left: java.time.Duration): String =
    if (left.toDays() >= 1) ColituLoc.count("day", left.toDays().toInt())
    else ColituLoc.count("hour", left.toHours().toInt().coerceAtLeast(1))

fun planNameOf(user: ColituUser?, subscription: ColituSubscription?): String {
    return when (planStatusOf(user, subscription)) {
        "inactive" -> ColituLoc["plan.none"]
        "trialing" -> ColituLoc["plan.trialName"]
        else -> if (isFreePlan(user)) ColituLoc["plan.freeName"] else subscription?.planName?.takeIf { it.isNotBlank() }
            ?: user?.plan?.takeIf { it.isNotBlank() && it != "inactive" }
            ?: "Colitu VPN"
    }
}

/** The free plan (1 GB a month); its entitlement renews every month. */
fun isFreePlan(user: ColituUser?): Boolean = user?.plan.equals("Free", ignoreCase = true)

fun planDetailOf(expires: Instant): String {
    val left = java.time.Duration.between(ColituClock.now(), expires)
    if (left.toDays() > LIFETIME_DAYS) return ColituLoc["plan.lifetime"]
    return "${ColituLoc.format("plan.until", "date" to ColituLoc.date(expires))} · ${ColituLoc.format("plan.left", "left" to leftText(left))}"
}

/**
 * Start order of a server's transports, without Android state so it can be
 * unit tested. "Stalled" transports go last.
 */
internal object ColituTransportOrder {
    enum class WatchAction { Fine, SpareCarries, BothDead }

    /**
     * One mid-session probe round: only a dead normal path (the balancer,
     * i.e. primary and spare both) may lead to a reconnect; a dead primary
     * whose spare still carries the traffic never does.
     */
    /**
     * Deadline of the recovery set's run: what is left of the connect's budget from [begin],
     * at least [minBudgetMs] from [now] (the set is the last resort, never skipped).
     */
    fun recoveryDeadline(begin: Long, now: Long, connectBudgetMs: Long, minBudgetMs: Long): Long =
        maxOf(begin + connectBudgetMs, now + minBudgetMs)

    /**
     * Automatic mode leaves a server whose primary and spare both died while the device is online,
     * unless the spare ran on another server: two servers dying at once is the phone's network.
     */
    fun leaveServerWhenBothDead(automatic: Boolean, online: Boolean, bothPathsDead: Boolean, spareOnOtherServer: Boolean = false): Boolean =
        automatic && online && bothPathsDead && !spareOnOtherServer

    /**
     * After the watcher's verdict the transport gets a stall mark only when the phone is online and it
     * died alone: primary and spare dead together is the server's or the path's fault. Same rule as
     * Windows/Linux (MarkTransportAfterRestart).
     */
    fun markTransportAfterStall(online: Boolean, bothPathsDead: Boolean): Boolean = online && !bothPathsDead

    /** Primary and spare both run over UDP: dying together they say the network throttles UDP, not that a server is down. */
    fun udpPair(primary: String?, spare: String?): Boolean =
        primary in ColituNetworkHintsPolicy.UDP_TRANSPORTS && spare in ColituNetworkHintsPolicy.UDP_TRANSPORTS

    /** UDP transports: no answer to the outside probe proves nothing about the server (Windows/Linux do not measure them). */
    private val UDP_TRANSPORTS = setOf("hysteria2")

    /**
     * Every TCP transport of the server was probed and none answered (outside the tunnel): the server
     * itself is out, not one transport. Hysteria2 does not count.
     */
    fun serverOutage(probed: Map<String, Long>): Boolean {
        val tcp = probed.filterKeys { it !in UDP_TRANSPORTS }
        return tcp.isNotEmpty() && tcp.values.all { it < 0 }
    }

    /**
     * In a server outage round: the TCP transports whose port did not answer are left out, they cannot
     * connect either, so the round gets back to the UDP transport sooner. Unchanged when nothing would
     * be left or nothing is left out.
     */
    fun <T> withoutSilent(items: List<T>, protocol: (T) -> String?, probed: Map<String, Long>): List<T> {
        val kept = items.filter { item -> protocol(item).let { it == null || it in UDP_TRANSPORTS || (probed[it] ?: 0L) >= 0 } }
        return if (kept.isNotEmpty() && kept.size < items.size) kept else items
    }

    /** A streak of [misses] that has started but not yet reached [threshold] (a verdict held back keeps the normal pace). */
    fun confirmingMiss(misses: Int, threshold: Int): Boolean = misses in 1 until threshold

    /** The mid-session watcher's next delay: quick while confirming a miss, else fast or slow. */
    fun watchDelayMs(confirming: Boolean, fast: Boolean, confirmMs: Long, fastMs: Long, slowMs: Long): Long = when {
        confirming -> confirmMs
        fast -> fastMs
        else -> slowMs
    }

    fun watchAction(spareAttached: Boolean, primaryOk: Boolean, normalOk: Boolean): WatchAction = when {
        !normalOk -> WatchAction.BothDead
        spareAttached && !primaryOk -> WatchAction.SpareCarries
        else -> WatchAction.Fine
    }

    /**
     * Before a both-dead verdict leads to a reconnect the spare is probed alone once: when it
     * answers ([spareOk]), the balancer only had not moved over yet and the spare carries.
     * Null: no spare probe was made.
     */
    fun confirmBothDead(action: WatchAction, spareOk: Boolean?): WatchAction =
        if (action == WatchAction.BothDead && spareOk == true) WatchAction.SpareCarries else action

    /** What a confirmed stall leads to. */
    enum class StallMove { Wait, SwitchTransport, NextServer, ReconnectSame }

    /**
     * A confirmed stall never keeps a dead tunnel. With other transports on offer the next one is
     * started (inside [inGap] too: the gap only keeps the transport just left from coming back,
     * see [avoidAfterSwitch]). With [nothingElse] on offer, automatic mode moves to the next server
     * (unless the spare on another server died too: the network, not the server) and a picked
     * server is reconnected once the gap since the last switch has passed.
     */
    fun stallMove(nothingElse: Boolean, automatic: Boolean, inGap: Boolean, spareOnOtherServer: Boolean = false): StallMove = when {
        !nothingElse -> StallMove.SwitchTransport
        automatic && !spareOnOtherServer -> StallMove.NextServer
        inGap -> StallMove.Wait
        else -> StallMove.ReconnectSame
    }

    /**
     * Inside the gap after an automatic switch from [lastFrom] on [lastServer], the transport that
     * was left goes last again so the reconnect does not switch straight back to it.
     */
    fun avoidAfterSwitch(inGap: Boolean, lastFrom: String?, lastServer: String?, server: String, protocol: String): String? =
        lastFrom?.takeIf { inGap && lastServer == server && it != protocol }

    /**
     * The watcher woke [lateMs] after its planned time (frozen app process, CPU asleep) in a miss
     * streak: the old misses and their first-miss time are stale, the streak starts again now.
     */
    fun restartStreakAfterPause(lateMs: Long, thresholdMs: Long, misses: Int): Boolean = lateMs >= thresholdMs && misses > 0

    /** A failed server is penalized on the network only in automatic mode: a picked server is never left. */
    fun penalizeFailedServer(automatic: Boolean): Boolean = automatic

    /**
     * Runs [count] probes at once in their own scope and walks them in order: the index of the
     * first that answers (>= 0) within [timeoutMs], or -1. [onResult] gets every walked result.
     * Returns as soon as it is decided; a probe still blocked in a native call is not awaited.
     */
    suspend fun firstInOrder(count: Int, timeoutMs: Long, probe: (Int) -> Long, onResult: (Int, Long) -> Unit = { _, _ -> }): Int {
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
        try {
            val jobs = (0 until count).map { i -> scope.async { runCatching { probe(i) }.getOrDefault(-1L) } }
            val deadline = System.nanoTime() + timeoutMs * 1_000_000L
            for (i in 0 until count) {
                val left = (deadline - System.nanoTime()) / 1_000_000L
                val delayMs = if (left <= 0) {
                    if (jobs[i].isCompleted) jobs[i].await() else -1L
                } else {
                    withTimeoutOrNull(left) { jobs[i].await() } ?: -1L
                }
                onResult(i, delayMs)
                if (delayMs >= 0) return i
            }
            return -1
        } finally {
            scope.coroutineContext[Job]?.cancel()
        }
    }

    /**
     * The stalled set for one round: [remembered] (memory, mid-session,
     * hints) plus what failed in [thisConnect]. When that leaves at most one
     * of the [offered] transports (and more than one is offered), the marks
     * describe a bad network rather than bad transports: they are ignored
     * for this round and only [thisConnect] counts (default rank order).
     */
    /**
     * Start order of a round whose marks were ignored ([effectiveStalled]):
     * what failed in this round last, what carried traffic on this network
     * lately ([worked]) first, then unmarked transports, then the ignored
     * marks; preference order inside each group.
     */
    fun lockedOrder(configs: List<ColituVpnConfig>, remembered: Set<String>, thisConnect: Set<String>, worked: Set<String>): List<ColituVpnConfig> =
        configs.sortedWith(
            compareBy<ColituVpnConfig> { it.protocolType in thisConnect }
                .thenBy { it.protocolType !in worked }
                .thenBy { it.protocolType in remembered }
                .thenBy { rankOf(it.protocolType, emptySet()) },
        )

    /** [order] with the UDP transports moved behind the rest (in their order) while UDP is [demoted] on the network. */
    fun udpLast(order: List<ColituVpnConfig>, demoted: Boolean): List<ColituVpnConfig> =
        if (demoted) order.sortedBy { it.protocolType in ColituNetworkHintsPolicy.UDP_TRANSPORTS } else order

    fun effectiveStalled(offered: Collection<String>, remembered: Set<String>, thisConnect: Set<String>): Set<String> {
        val all = remembered + thisConnect
        return if (marksIgnored(offered, all)) thisConnect else all
    }

    /**
     * Stall marks that leave at most one of two or more offered transports
     * describe the network, not the transports (shared AC vectors, Go
     * engine.MarksIgnored).
     */
    fun marksIgnored(offered: Collection<String>, stalled: Set<String>): Boolean {
        val distinct = offered.toSet()
        return distinct.size >= 2 && (distinct - stalled).size <= 1
    }

    /** Store key: wall-clock ms until which [protocol] goes last on [serverId] after a mid-session stall. */
    fun midSessionStallKey(serverId: String, protocol: String) = "stall_until_$serverId|$protocol"

    /** Penalty for a transport that already worked on this network: blocks of one transport often last a minute or two. */
    const val PROVEN_STALL_PENALTY_MS = 90_000L

    /**
     * How long a mid-session stall puts a transport last on its server. A
     * transport proven on this network gets [PROVEN_STALL_PENALTY_MS]: when it
     * is the only one that works there (Hysteria2 where DPI freezes every TCP
     * transport), a long penalty kept the tunnel on freezing fallbacks for
     * minutes after a short UDP block (fault lab 2026-10-10). Others get [full].
     */
    fun midSessionPenaltyMs(proven: Boolean, full: Long): Long = if (proven) minOf(PROVEN_STALL_PENALTY_MS, full) else full

    fun stalled(connectTime: String?, midSession: String?): Set<String> = setOfNotNull(connectTime, midSession)

    /** A transport this build does not know goes after every known one (canonical rank 5). */
    const val UNKNOWN_TRANSPORT_RANK = 5

    fun rankOf(protocol: String?, stalled: Set<String>) =
        (XrayMobileAdapter.transportRank[protocol] ?: UNKNOWN_TRANSPORT_RANK) + if (protocol in stalled) 10 else 0

    fun byRank(configs: List<ColituVpnConfig>, stalled: Set<String>) = configs.sortedBy { rankOf(it.protocolType, stalled) }

    /**
     * The transport that last worked first (no probe), unless it is not
     * Hysteria2 and Hysteria2 is on offer and not stalled; null means the
     * probe (or [byRank] without one) decides.
     */
    fun remembered(configs: List<ColituVpnConfig>, lastGood: String?, stalled: Set<String>): List<ColituVpnConfig>? {
        val preferred = configs.firstOrNull { it.protocolType == lastGood && it.protocolType !in stalled } ?: return null
        // Hysteria2 is the fastest transport: a remembered TCP transport must
        // not keep it from being tried again, so the probe decides whenever
        // Hysteria2 is on offer and did not stall last time.
        val hysteriaOffered = configs.any { it.protocolType == "hysteria2" && it.protocolType !in stalled }
        if (preferred.protocolType != "hysteria2" && hysteriaOffered) return null
        return listOf(preferred) + byRank(configs.filter { it !== preferred }, stalled)
    }
}
