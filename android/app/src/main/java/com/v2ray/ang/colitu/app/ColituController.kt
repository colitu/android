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
    internal val store by lazy { MMKV.mmkvWithID("COLITU_SETTINGS", MMKV.MULTI_PROCESS_MODE) }

    var status by mutableStateOf(VpnStatus.Disconnected)
        internal set
    var phase by mutableStateOf(ConnectPhase.Idle)
        internal set
    var servers by mutableStateOf<List<ColituServer>>(emptyList())
        internal set

    /** Multihop (double VPN) routes; their ids are route ids, never node ids. */
    var routes by mutableStateOf<List<ColituServer>>(emptyList())
        internal set
    /** Rotating exit IP preference; null until known (an older panel has none). */
    var rotation by mutableStateOf<ColituRotationPreference?>(null)
        internal set
    /** Rotation status of the connected node (current exit, next change); null when not rotating. */
    var rotationStatus by mutableStateOf<ColituRotationStatus?>(null)
        internal set
    internal var rotationPollJob: Job? = null

    /**
     * Last measured ping per server id, with the time and network key it was
     * measured on (only a fresh one on this network counts for the ranking).
     * Measured only while the VPN is off (through the tunnel it would be
     * node-to-node) and kept between runs.
     */
    var pings by mutableStateOf(ColituServerRanking.pingsFromJson(store.decodeString(KEY_PINGS)))
        internal set
    private var pingJob: Job? = null
    /** When the last ping round outside the tunnel ran while connected (they are throttled). */
    private var connectedPingAt = 0L

    /** Failed VPN-off rounds per server: what the list and automatic mode hide (Adaptive Connect 4). */
    var reachability by mutableStateOf(ColituReachability.fromJson(store.decodeString(KEY_REACHABILITY)))
        internal set

    internal val vpnOn: Boolean get() = status != VpnStatus.Disconnected

    /**
     * No tunnel is up or on its way, as far as anything here can tell. [vpnOn] alone is not enough:
     * after an app restart with the tunnel up, or a start from the tile or Always-on, the status says
     * Disconnected until the VPN process answers.
     */
    internal fun vpnReallyOff(): Boolean = ColituListGuard.vpnOff(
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
     * The VPN process died without a word (a crash in native code): Android
     * took the interface down, and "Connected" was a lie with the traffic
     * going out unprotected. A drop like any other.
     */
    private fun onTunnelGone() {
        LogUtil.w(AppConfig.TAG, "Colitu: no VPN interface while connected: the VPN process died")
        serviceUp = false
        serviceHeld = false
        status = VpnStatus.Disconnected
        clearSession()
        onUnexpectedDrop(unprotected = true)
    }

    private val tunnelAlive = ColituTunnelAlive()

    /** Tells [tunnelAlive] at once when a VPN interface goes away; asking Android every second instead would cost battery. */
    private val vpnWatch = object : ConnectivityManager.NetworkCallback() {
        override fun onLost(network: Network) = tunnelAlive.lost()
    }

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
    internal val unreachableIds: Set<String>
        get() = reachability.hidden((servers + routes).map { it.id }, keptVisible(), networkKey, System.currentTimeMillis())

    /**
     * Servers and routes the list leaves out: the [unreachableIds], and servers in Russia unless
     * the app speaks Russian or the network is in Russia ([ColituRussianServers]).
     */
    val hiddenServerIds: Set<String>
        get() = unreachableIds + ColituRussianServers.hiddenIds(servers + routes, ColituLoc.language, clientCountry, keptVisible())

    /** Nodes automatic mode may pick from: without the [hiddenServerIds]. */
    internal fun autoCandidates(): List<ColituServer> {
        val hidden = hiddenServerIds
        return if (hidden.isEmpty()) servers else servers.filterNot { it.id in hidden }
    }

    // ── Adaptive Connect 4 (ColituLm, whitelist mode; only with features.ac_engine_4) ──

    /** `whitelist_probe` of the last /servers (kept: under a whitelist the panel may not answer). */
    internal var whitelistProbe: Map<String, List<String>>? = ColituWhitelist.probeFromJson(store.decodeString(KEY_WHITELIST_PROBE))
    /**
     * The network key whitelist mode was detected on; null: off. Kept in MMKV ([KEY_WHITELIST_STATE])
     * with the time of its last check; app start brings it back ([restoreWhitelistMode]).
     */
    var whitelistNetwork by mutableStateOf<String?>(null)
        internal set
    /** The saved whitelist state was looked at (once per process, after the first load). */
    private var whitelistRestored = false
    /** Whitelist mode applies to this network. */
    val whitelistMode: Boolean get() = whitelistNetwork != null && whitelistNetwork == networkKey
    /** Connects that ended in an error in a row (a success resets it); two start a whitelist check. */
    internal var failuresInRow = 0
    /** Whitelist trigger T1: distinct servers whose every transport failed in a connect on this network. */
    internal val whitelistLedger = ColituWhitelist.FailureLedger()
    /** `measure_targets` of the last /servers that sent them (kept; only RU clients get any). */
    internal var measureTargets: ColituIpBlock.MeasureTargets? = ColituIpBlock.targetsFromJson(store.decodeString(KEY_MEASURE_TARGETS))

    // ── Learned uTLS fingerprint per network (FP-SPEC) ──
    /** The panel's `fingerprint_policy`; null from an older panel (the endpoint's own fingerprint stays). */
    internal var fpPolicy: ColituFingerprint.Policy? = runCatching {
        ColituFingerprint.parsePolicy(store.decodeString(KEY_FP_POLICY)?.let { com.google.gson.JsonParser.parseString(it).asJsonObject })
    }.getOrNull()
    internal val fpState = ColituFingerprint.State.fromJson(store.decodeString(KEY_FP_STATE))
    /** The fingerprint each started transport ("serverId|protocol") carries now. */
    internal val fpUsed = mutableMapOf<String, String>()
    internal var fpRetriesThisConnect = 0
    /** Worst TLS probe result of the last round per server: "ok", "tls_rst" or null (unknown). */
    internal val tlsProbeResult = mutableMapOf<String, String?>()

    internal var measureJob: Job? = null
    internal var whitelistCheckJob: Job? = null
    internal var whitelistRecheckJob: Job? = null
    /** The server and transport the model chose for this connect (its transport goes first there). */
    internal var ac4Pick: Pair<String, String>? = null
    /** Transports tried per server in this connect: the device history's evidence. */
    internal val lmTried = mutableMapOf<String, MutableSet<String>>()
    /** Hidden ids last written to the engine journal (a new record only when they change). */
    internal var journaledHidden: Set<String>? = null

    /** Last non-empty client_country / client_network of /servers (empty through the VPN, so never overwritten by that). */
    internal var clientCountry by mutableStateOf(store.decodeString(KEY_CLIENT_COUNTRY))
    internal var clientNetwork by mutableStateOf(store.decodeString(KEY_CLIENT_NETWORK))
    /** wifi / cellular / ethernet / other / none: the link under the VPN. */
    internal var networkLink by mutableStateOf(currentLink())

    /** The panel's token and hinted transports of the last network seen with the VPN off. */
    internal var networkRecord: ColituNetworkRecord? = ColituNetworkRecord.fromJson(store.decodeString(KEY_NETWORK_RECORD))

    /** Memory of one network is never applied on another (see ColituConnectMemory). */
    val networkKey: String get() = ColituServerRanking.networkKey(networkLink, clientNetwork)

    /** What worked and what failed, per network, each with its expiry. */
    internal val memory: ColituConnectMemory by lazy { loadMemory() }
    /** Bumped on every memory write so the ranking (Compose readers) follows. */
    internal var memoryVersion by mutableIntStateOf(0)

    var loading by mutableStateOf(true)
        internal set
    var offline by mutableStateOf(false)
        internal set
    var autoSelection by mutableStateOf(store.decodeBool(KEY_AUTO_SELECTION, true))
        internal set
    var selectedServerId by mutableStateOf(ColituServerRepository.getSelectedServerId())
        internal set
    /** Node whose virtual "Whitelist" row is the selection (stored as "whitelist:<nodeId>"); null for a normal pick. */
    var whitelistRowId by mutableStateOf(ColituWhitelistRow.nodeOf(store.decodeString(KEY_SELECTION_KEY)))
        internal set
    /** Selected as a normal row of its own: not the automatic choice and not the whitelist row. */
    fun isNormalSelection(id: String): Boolean = !autoSelection && selectedServerId == id && whitelistRowId == null
    var connectedServerId by mutableStateOf<String?>(store.decodeString(KEY_CONNECTED_SERVER))
        internal set
    var transport by mutableStateOf<String?>(store.decodeString(KEY_LAST_TRANSPORT))
        internal set
    var error by mutableStateOf<String?>(null)
        internal set
    var toast by mutableStateOf<ColituToastMessage?>(null)
        private set
    var user by mutableStateOf<ColituUser?>(cachedUser())
        internal set
    var subscription by mutableStateOf<ColituSubscription?>(null)
        internal set
    var denial by mutableStateOf<String?>(null)
        internal set
    var autoConnect by mutableStateOf(store.decodeBool(KEY_AUTO_CONNECT, false))
        internal set
    var adBlock by mutableStateOf(ColituAdBlock.enabled)
        internal set
    /** The panel has named ad-blocking resolvers; the switch is shown only then. */
    var adBlockAvailable by mutableStateOf(ColituAdBlock.available)
        private set
    /** Ad blocking is on but paused: its resolvers stopped answering, the tunnel uses normal DNS (Y20). */
    var adBlockPaused by mutableStateOf(false)
        internal set
    /** Advanced mode shows split tunneling, privacy mode, multihop and the rest; Simple hides them (ColituUiMode). */
    var advancedMode by mutableStateOf(ColituUiMode.advanced)
        internal set
    /** Gecko may keep a backup connection over mobile data beside Wi-Fi. */
    var geckoSecondNetwork by mutableStateOf(ColituGeckoStore.secondNetwork)
        private set
    /** Warm spare: a second path inside the core takes over when the first dies (ColituWarmSpare). */
    var warmSpare by mutableStateOf(ColituWarmSpare.enabled)
        internal set
    /** The connection method picked on the home screen, "" = automatic (ColituTransportChoice). */
    var preferredTransport by mutableStateOf(ColituTransportChoice.normalize(store.decodeString(KEY_PREFERRED_TRANSPORT, "")))
        internal set
    /** CSL alpha ("Seamless session") and the testers' switch for alpha nodes in automatic mode. */
    var cslAlpha by mutableStateOf(com.v2ray.ang.colitu.data.ColituCslStore.enabled)
        private set
    var autoAlpha by mutableStateOf(com.v2ray.ang.colitu.data.ColituCslStore.autoAlpha)
        internal set
    /** Only tester accounts see alpha nodes, so only they see the CSL settings. */
    val cslAvailable: Boolean get() = servers.any { it.alpha }
    /** Privacy mode: everything else through the VPN; Russian destinations are always direct (ColituRuBypass). */
    var privacyMode by mutableStateOf(ColituRuBypass.privacyMode)
        internal set
    /** User split tunneling (apps, sites, addresses); independent of privacy mode. */
    var splitTunnel by mutableStateOf(ColituSplitTunnel.settings)
        internal set
    /** 403 DEVICE_OVER_LIMIT: this device is paused (plan allows fewer devices). */
    var devicePause by mutableStateOf<ColituDevicePause?>(null)
        internal set
    /** Plan end and device limit after it, from the bootstrap. */
    var outlook by mutableStateOf<ColituDeviceOutlook?>(null)
        internal set
    private var trialBannerDismissedDay by mutableStateOf(store.decodeString(KEY_TRIAL_BANNER_DAY))
    /** Server country the running profile was built for (see ColituRuBypass.profileCountry). */
    internal var profileCountry by mutableStateOf(ColituRuBypass.profileCountry)

    init {
        // A stored profile from before "Russian always direct" (tile, widget, Always-on) gets the rules now.
        viewModelScope.launch { ColituVpnRepository.reapplyRuBypassToStoredProfile() }
        // The last server list, so the app opens at once when the panel cannot be reached
        // (whitelist mode: the API relay may hold new connections for minutes).
        if (servers.isEmpty()) com.v2ray.ang.colitu.data.ColituServerCache.decode(store.decodeString(KEY_SERVERS_CACHE))?.let { servers = it }
    }
    var uploadBps by mutableDoubleStateOf(0.0)
        internal set
    var downloadBps by mutableDoubleStateOf(0.0)
        internal set
    var connectedSeconds by mutableIntStateOf(0)
        internal set
    internal var connectedAt by mutableLongStateOf(0L)

    /** Unread live-support replies (nav badge). */
    var supportUnread by mutableIntStateOf(0)
        internal set
    /** False when the panel has in-app support switched off. */
    var supportAvailable by mutableStateOf(true)
        internal set
    /** Set by the shell while the support tab is on screen. */
    var supportOpen = false
    internal var supportChecked = false

    internal val _permissionRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val permissionRequests: SharedFlow<Unit> = _permissionRequests
    internal val _sessionEnded = MutableSharedFlow<String?>(extraBufferCapacity = 1)
    val sessionEnded: SharedFlow<String?> = _sessionEnded

    internal var connectJob: Job? = null
    internal var verifyJob: Job? = null

    /** Wakes the mid-session stall watch ([watchTransport]) at once; sent by [onForeground]. */
    internal val watchNudge = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    private var pollJob: Job? = null
    internal var pendingStart: CompletableDeferred<String?>? = null
    /** The VPN service answered the running start's command ([AppConfig.MSG_COLITU_SERVICE_ALIVE]). */
    internal var serviceCommandSeen = false
    /** This connect's service process never started: no other transport or server is tried. */
    internal var engineNotStarted = false
    /** Transports that keep dropping right after they connect on this network (DPI freezes). */
    internal val flaps = ColituFlapGuard()

    /** The active transport died mid-session; a drop soon after the connect, or a second within 15 min, demotes it for 30 min. */
    internal fun noteFlap(server: ColituServer, protocol: String, connectedForMs: Long, why: String) {
        if (flaps.drop(networkKey, server.id, protocol, connectedForMs, System.currentTimeMillis())) {
            LogUtil.w(AppConfig.TAG, "Colitu: $protocol on ${server.id.take(8)} dropped ${connectedForMs / 1000} s after connecting ($why); it goes last on this network for 30 minutes")
        }
    }
    internal var pendingStop: CompletableDeferred<Unit>? = null
    /** Running tunnel checks by id; answers to a finished or older check are ignored. */
    internal val pendingVerifies = java.util.concurrent.ConcurrentHashMap<Long, CompletableDeferred<Long>>()
    internal val pendingIdle = java.util.concurrent.ConcurrentHashMap<Long, CompletableDeferred<Long>>()
    /** Id of the running tunnel check; answers to an older check are ignored. */
    internal var verifyId = 0L
    internal var receiverRegistered = false
    private var initialized = false
    internal var userStopped = false
    /** The user cancelled while the service was still starting. */
    internal var cancelledStart = false
    internal var updateHintShown = false

    /** The tunnel process reports running (it lives in another process). */
    internal var serviceUp = false

    /**
     * The service holds the VPN interface for a switch (core stopped, every
     * packet dropped); the next start replaces it, a stop ends it.
     */
    internal var serviceHeld = false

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
            runCatching {
                connectivity()?.registerNetworkCallback(
                    NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_VPN)
                        .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build(),
                    vpnWatch,
                )
            }
            while (true) {
                delay(1000)
                if (connected && connectedAt > 0) {
                    connectedSeconds = ((System.currentTimeMillis() - connectedAt) / 1000).toInt().coerceAtLeast(0)
                }
                if (tunnelAlive.gone(status == VpnStatus.Connected && connectJob?.isActive != true) { systemVpnUp() }) onTunnelGone()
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

    internal val networkCallback = object : ConnectivityManager.NetworkCallback() {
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
    internal var networkCallbackRegistered = false

    /** Non-VPN networks seen at the last network callback (Network ids). */
    internal var lastUnderlyingIds: Set<String>? = null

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
    internal val stalledThisConnect = mutableSetOf<String>()

    /** Of [stalledThisConnect], those that failed on a fresh profile outside a server outage. */
    internal val freshFailedThisConnect = mutableSetOf<String>()

    /**
     * This round's outside probe found no TCP transport of the server answering while the phone is
     * online: a server outage. Its failed transports get no stall mark (once the outage ended, the
     * marks put the worst transport first, for 6 h once it carried traffic).
     */
    internal var serverOutageThisRound = false

    /** This round's outside probe per transport (delay ms, -1: no answer); empty when not probed. */
    internal var roundProbe: Map<String, Long> = emptyMap()

    /** Transports the server offered on the last fresh profile. */
    internal var offeredTransports: Set<String> = emptySet()

    /** Unexpected drop: automatic reconnects made so far ([RECONNECT_DELAYS_MS], then the error). */
    internal var reconnectAttempt = 0
    /** The running connect is an automatic reconnect: a failure schedules the next one. */
    internal var reconnecting = false
    /** A drop could not be repaired: try again once a network is back (see [onNetworkChanged]). */
    internal var resumeOnNetwork = false

    // ── Usage statistics (ColituMetrics, ColituAcEvents; every call is a no-op while the setting is off) ──

    /** elapsedRealtime when the connect the user (or auto-connect) started began; 0 = none open. */
    internal var metricAttemptAt = 0L
    /** The open attempt is the first of this install. */
    internal var metricFirst = false
    /** elapsedRealtime of the failure the running recovery repairs; 0 = none. */
    internal var metricRecoveryAt = 0L
    /** The transport that failed when the recovery switches transport, else null. */
    internal var metricRecoveryFrom: String? = null
    /** The last successful transport switch: from, to, elapsedRealtime. */
    internal var metricLastSwitch: Triple<String, String, Long>? = null

    // ── Adaptive Connect events (ColituAcEvents; queued only while the statistics switch is on) ──

    /** The running connect is in automatic mode; how many servers failed before the one that is tried. */
    internal var acAuto = true
    /** What ordered this automatic connect ([ColituAcEvents.connect]); null: a manual one. */
    internal var acEngine: String? = null
    internal var acFallbacks = 0
    internal var acTransportFallback = false
    /** The node and transport tried last (what a failed connect names). */
    internal var acNode: String? = null
    internal var acProtocol: String? = null
    /** The tunnel that is up (node, transport, elapsedRealtime of the connect), for a drop. */
    internal var acConnected: Triple<String, String, Long>? = null
    internal var acRecoveryNode: String? = null
    internal var acRecoveryProtocol: String? = null
    internal var acRecoveryDetectMs: Long? = null
    internal var acRecoverySpare = false

    internal val connectGate = com.v2ray.ang.colitu.data.ColituConnectGate()
    internal val whitelistPacer = com.v2ray.ang.colitu.data.ColituWhitelistPacer()

    /** Transports tried since the last report: node, result and the network token of that moment. */
    internal val observations = mutableListOf<Triple<String, ColituObservation, String?>>()

    internal sealed interface ServerOutcome {
        data object Connected : ServerOutcome
        /** Every transport of the server failed; [cameUp]: one started but carried nothing. */
        data class Failed(val cameUp: Boolean) : ServerOutcome
        /** Not the server's fault (panel, account, the phone offline): stop with [code]. */
        data class Fatal(val code: String?) : ServerOutcome
    }

    internal sealed interface StartOutcome {
        data object Connected : StartOutcome
        data class Failed(val cameUp: Boolean) : StartOutcome
        /** A transport came up but the phone itself is offline: nothing is learned. */
        data object Offline : StartOutcome
        /** The VPN service process never started (Android left it pending): nothing about the server. */
        data object EngineNotStarted : StartOutcome
    }

    /** Every transport of a manually chosen server failed: Home offers "Try the fastest server". */
    var offerFastest by mutableStateOf(false)
        internal set

    /** A ColituGecko picked by hand failed: the home notice offers "Connect automatically" (the pick changes only on that tap). */
    var offerAutoProtocol by mutableStateOf(false)
        internal set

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
     * Where the warm spare comes from: [server] itself ([fetch] null, its own
     * transports) or, in automatic mode, the next ranked server, whose
     * transports are [cached] right away and [fetch]ed beside the primary.
     */
    internal class SparePlan(
        val server: ColituServer,
        val cached: List<ColituVpnConfig>?,
        val fetch: Deferred<List<ColituVpnConfig>?>?,
        val startedAt: Long,
    ) {
        val sameServer: Boolean get() = fetch == null && cached == null
    }

    /** Why the last plan has no spare at all (logged at the core start). */
    internal var spareNone: String? = null

    /** The Gecko step ran in this connect (automatic connects try it once). */
    internal var geckoTried = false

    /** elapsedRealtime of the last automatic mid-session transport switch. */
    internal var lastAutoSwitchAt = 0L

    /** Server id and transport left by the last automatic mid-session reconnect. */
    internal var lastAutoSwitchFrom: Pair<String, String>? = null

    /** The warm spare of the running tunnel (its server and transport), null without one. */
    internal var attachedSpare: Pair<ColituServer, String>? = null

    /** The running primary profile and its server's other transports (for a new spare). */
    internal var connectedConfig: ColituVpnConfig? = null
    internal var connectedCandidates: List<ColituVpnConfig> = emptyList()

    /** Spares that died during this connect (server id to transport): never chosen again in it. */
    internal val deadSpares = mutableSetOf<Pair<String, String>>()

    /** Which path a tunnel check takes. */
    internal enum class VerifyPath { Normal, Primary, Spare }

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

    fun selectAuto() {
        val changed = !autoSelection
        setWhitelistRow(null)
        autoSelection = true
        store.encode(KEY_AUTO_SELECTION, true)
        recommendedServer?.let { ColituServerRepository.setSelectedServerId(it.id) }
        if (changed) recommendedServer?.let { applySelection(it) }
    }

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

    /** Gecko's backup connection over mobile data; gecko-client learns of it at its start, so only a live Gecko connection is rebuilt. */
    fun setGeckoSecondNetworkEnabled(value: Boolean) {
        if (geckoSecondNetwork == value) return
        geckoSecondNetwork = value
        ColituGeckoStore.secondNetwork = value
        if (connected && transport == ColituGeckoRules.PROTOCOL) {
            showToast("${ColituLoc["settings.geckoSecond"]} · ${ColituLoc["settings.saved"]}", error = false)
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

    internal val receiver = object : BroadcastReceiver() {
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

    override fun onCleared() {
        if (networkCallbackRegistered) {
            runCatching { connectivity()?.unregisterNetworkCallback(networkCallback) }
            networkCallbackRegistered = false
        }
        runCatching { connectivity()?.unregisterNetworkCallback(vpnWatch) }
        if (receiverRegistered) {
            runCatching { getApplication<Application>().unregisterReceiver(receiver) }
            receiverRegistered = false
        }
        super.onCleared()
    }

    companion object {
        private const val KEY_AUTO_SELECTION = "auto_selection"
        internal const val KEY_SELECTION_KEY = "whitelist_row_selection"
        private const val KEY_AUTO_CONNECT = "auto_connect"
        internal const val KEY_LAST_TRANSPORT = "last_transport"
        /** v1 (global, no expiry); removed on the first load of [KEY_CONNECT_MEMORY]. */
        internal const val KEY_STALLED_TRANSPORT = "stalled_transport"
        internal const val KEY_PREFERRED_TRANSPORT = "preferred_transport"
        /** v1: + server id, the transport that last carried real traffic there (any network). */
        internal const val KEY_GOOD_PREFIX = "good_transport_"
        /** ColituConnectMemory: last good server/transport, stalls and penalties per network. */
        internal const val KEY_CONNECT_MEMORY = "connect_memory_v2"
        private const val KEY_CLIENT_COUNTRY = "client_country"
        internal const val KEY_SERVERS_CACHE = "servers_cache_v1"
        internal const val KEY_CLIENT_NETWORK = "client_network"
        /** ColituNetworkRecord: the panel's network token and hints of the last network seen with the VPN off. */
        private const val KEY_NETWORK_RECORD = "network_record"
        internal const val OBSERVATION_DELAY_MS = 5_000L
        internal const val KEY_CONNECTED_SERVER = "connected_server"
        internal const val KEY_SYNCED_SERVER = "synced_server"
        private const val KEY_CAPS_VERSION = "device_caps_version"
        private const val KEY_PINGS = "server_pings"
        private const val KEY_REACHABILITY = "server_reachability"
        /** `whitelist_probe` of the last /servers (Adaptive Connect 4). */
        private const val KEY_WHITELIST_PROBE = "whitelist_probe"
        /** `measure_targets` of the last /servers (TLS probe list, RU clients; [ColituIpBlock.MeasureTargets] as JSON). */
        internal const val KEY_MEASURE_TARGETS = "measure_targets"
        internal const val KEY_FP_POLICY = "fp_policy"
        internal const val KEY_FP_STATE = "fp_state"
        /** Last measurement run (ms) per network key: prefix + key. */
        internal const val KEY_MEASURE_RUN_PREFIX = "measure_run_"
        /** Whitelist mode, its last check and network ([ColituWhitelist.Saved] as JSON). */
        internal const val KEY_WHITELIST_STATE = "whitelist_state"
        /** Connected, a ping round outside the tunnel runs at most this often. */
        private const val CONNECTED_PING_INTERVAL_MS = 60_000L
        private const val KEY_TRIAL_BANNER_DAY = "trial_banner_dismissed_day"
        // Speed budget: one transport (start + traffic check) about 8 s, one
        // server 20 s, a whole automatic connect 45 s over at most 3 servers.
        /** A cold service start on a slow TV stick (interface, Xray, hev) needs a few seconds. */
        internal const val START_TIMEOUT_MS = 7_000L
        /** How often [awaitStart] reads the shared store while the broadcast answer is missing. */
        internal const val START_ACK_POLL_MS = 250L
        internal const val TRANSPORT_BUDGET_MS = 8_000L
        /** The traffic check never gets less: QUIC/TLS through a fresh tunnel plus the endpoint's TLS. */
        internal const val MIN_VERIFY_MS = 4_000L
        internal const val VERIFY_TIMEOUT_MS = 6_000L
        /** Another transport (or server) is only started with at least this much budget left. */
        internal const val MIN_TRANSPORT_MS = 4_000L
        internal const val SERVER_BUDGET_MS = 20_000L
        internal const val CONNECT_BUDGET_MS = 45_000L
        internal const val MAX_SERVERS_PER_CONNECT = 3
        /** The connect never waits longer than this for the warm spare's profile. */
        internal const val SPARE_WAIT_MS = 2_000L
        /** Automatic reconnects after an unexpected drop, then the error. */
        internal val RECONNECT_DELAYS_MS = longArrayOf(2_000L, 5_000L, 15_000L)
        /** Failures worth another automatic reconnect (not the account, plan or device pause). */
        /** API errors where no base answered at all (not an answer of the panel): a cached profile may still connect. */
        internal val API_NETWORK_FAILURES = setOf("network_error", "timeout")
        internal val RECONNECT_RETRY_CODES = setOf(
            "UNREACHABLE", "VERIFY_FAILED", "TUNNEL_TIMEOUT", "ENGINE_FAILED", "ENGINE_NOT_STARTED", "TUN_FAILED",
            "NETWORK_ERROR", "TIMEOUT", "IO_ERROR", "SERVER_UNAVAILABLE", "SERVICE_UNAVAILABLE", "CONFIG_NOT_READY",
            "GECKO_FAILED",
        )

        /** Give-up codes after which the Gecko step is tried (the servers did not carry the connect). */
        internal val GECKO_AFTER_CODES = setOf("UNREACHABLE", "VERIFY_FAILED", "network_error", "timeout")

        /** gecko-client did not carry traffic (exited, no session, or the check failed). */
        internal const val GECKO_FAILED = "GECKO_FAILED"
        /** How long a new connect flow waits for the cancelled one to finish. */
        internal const val PREVIOUS_FLOW_WAIT_MS = 5_000L
        /**
         * Direct (outside the tunnel) reachability when the system did not validate the network. No
         * Cloudflare (throttled in Russia); Yandex stays reachable on Russian whitelist-only mobile networks.
         */
        internal val DIRECT_CHECK_HOSTS = listOf("www.gstatic.com" to 443, "ya.ru" to 443, "www.msftconnecttest.com" to 80)
        internal const val DIRECT_CHECK_TIMEOUT_MS = 1_500
        internal const val STOP_TIMEOUT_MS = 4_000L
        internal const val PROBE_TIMEOUT_MS = 4_500L
        internal const val TEARDOWN_SETTLE_MS = 600L
        internal const val GECKO_WATCH_MS = 3_000L
        /** How long a server with credentials_pending is retried, and how often. */
        internal const val PENDING_SETTLE_MS = 20_000L
        internal const val PENDING_RETRY_MS = 2_000L
        internal const val STALL_PROBE_INTERVAL_MS = 5_000L
        /** A check through a working tunnel answers in well under a second. */
        internal const val STALL_PROBE_TIMEOUT_MS = 3_000L
        /** How often the ad-blocking DNS watch looks whether a check is due ([ColituAdBlockHealth] sets the pace). */
        internal const val ADBLOCK_WATCH_TICK_MS = 5_000L
        /** One check of the ad-blocking resolvers, all at once (same as Windows). */
        internal const val ADBLOCK_PROBE_TIMEOUT_MS = 6_000L
        /** The watcher's pace while a miss waits for confirmation. */
        internal const val STALL_CONFIRM_INTERVAL_MS = 1_000L
        internal const val STALL_PROBE_FAILURES = 3
        /** Misses of a primary whose spare is known dead before a reconnect. */
        internal const val KNOWN_DEAD_SPARE_FAILURES = 2
        /** Parallel connect: after the spare passed first, the primary still gets this long. */
        internal const val PARALLEL_GRACE_MS = 1_500L
        /** TCP transports are watched every STALL_PROBE_INTERVAL_MS this long after the connect, then less often. */
        internal const val TCP_WATCH_FAST_MS = 90_000L
        internal const val TCP_WATCH_SLOW_MS = 30_000L
        internal const val AUTO_SWITCH_MIN_GAP_MS = 60_000L
        /** A watcher tick this much later than planned is logged (frozen process, CPU asleep). */
        internal const val WATCH_LATE_LOG_MS = 20_000L
        internal const val MID_SESSION_STALL_PENALTY_MS = 10 * 60_000L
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
