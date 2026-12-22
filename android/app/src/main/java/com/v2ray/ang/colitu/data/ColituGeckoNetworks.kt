package com.v2ray.ang.colitu.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.system.Os
import android.telephony.TelephonyManager
import android.util.Log
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import java.net.Inet6Address
import java.net.InetAddress
import java.security.SecureRandom

/** The device's networks as gecko-client is told about them; [secondBinder] is null while there is no second one. */
data class ColituGeckoNetworkState(val network: String = "", val second: String? = null, val secondBinder: String? = null) {
    /** A name can hold the home network's resolvers: never logged. */
    override fun toString() = "networks (second ${second != null})"
}

object ColituGeckoNetworkRules {
    /**
     * A name for a network that is the same whenever the device is back on
     * it, made of what every app may read (the Wi-Fi's own name would need
     * the location permission). gecko-client keeps a keyed hash of it only.
     * Two networks that look alike share one memory, which does no harm: the
     * memory only puts entries that failed behind the others.
     */
    fun name(kind: String, operator: String?, gateways: List<InetAddress>, dns: List<InetAddress>, domains: String?, addresses: List<InetAddress>): String {
        if (kind == "cellular") return "cellular|${operator.orEmpty()}"
        fun list(of: List<InetAddress>) = of.mapNotNull { it.hostAddress?.substringBefore('%') }.distinct().sorted().joinToString(",")
        // The provider's part of a global IPv6 address (/32); the rest of the prefix changes with some providers every day.
        val provider = addresses.filterIsInstance<Inet6Address>()
            .filter { (it.address[0].toInt() and 0xe0) == 0x20 }
            .map { a -> a.address.take(4).joinToString("") { "%02x".format(it) } }
            .distinct().sorted().joinToString(",")
        return listOf(kind, list(gateways), list(dns), domains.orEmpty(), provider).joinToString("|")
    }

    /** The `second` value: an object, or null for "none now". */
    private fun second(state: ColituGeckoNetworkState) =
        if (state.second == null || state.secondBinder == null) JsonNull.INSTANCE
        else JsonObject().apply {
            addProperty("network", state.second)
            addProperty("binder", state.secondBinder)
        }

    /**
     * Puts the networks on a line to gecko-client: `network` when known, and
     * `second` only when the user allowed one ([maySecond]); it then has to be
     * on the first line even while there is none.
     */
    fun addTo(line: JsonObject, state: ColituGeckoNetworkState, maySecond: Boolean) {
        if (state.network.isNotEmpty()) line.addProperty("network", state.network)
        if (maySecond) line.add("second", second(state))
    }

    /** The line for a change from [before] to [after]; null when gecko-client has nothing to learn. */
    fun line(before: ColituGeckoNetworkState, after: ColituGeckoNetworkState, maySecond: Boolean): String? {
        val network = after.network.isNotEmpty() && after.network != before.network
        val second = maySecond && (after.second != before.second || after.secondBinder != before.secondBinder)
        if (!network && !second) return null
        return JsonObject().apply {
            if (network) addProperty("network", after.network)
            if (second) add("second", second(after))
        }.toString() + "\n"
    }
}

/**
 * Follows the device's networks for one run of gecko-client: the name of the
 * default one (its memory of blocked entries is per network) and, when the
 * user allowed it ([maySecond]), mobile data beside Wi-Fi as a second network
 * on which gecko-client keeps a backup connection. gecko-client cannot bind a
 * socket to a network itself; it passes the socket to [binderName] and
 * [Network.bindSocket] does it here.
 */
class ColituGeckoNetworks(context: Context, private val maySecond: Boolean, private val onChange: (before: ColituGeckoNetworkState, after: ColituGeckoNetworkState) -> Unit) {
    private val app = context.applicationContext
    private val cm = app.getSystemService(ConnectivityManager::class.java)
    private val thread = HandlerThread("colitu-gecko-networks").apply { start() }
    private val handler = Handler(thread.looper)
    private val binderName = "colitu.gecko." + ByteArray(16).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
    private var server: LocalServerSocket? = null
    @Volatile private var stopped = false
    @Volatile private var cellular: Network? = null

    /** What gecko-client was told last. */
    @Volatile var state = ColituGeckoNetworkState()
        private set

    private val recompute = Runnable {
        if (stopped) return@Runnable
        val before = state
        val after = read()
        if (after == before) return@Runnable
        state = after
        runCatching { onChange(before, after) }
    }

    private val watch = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = changed()
        override fun onLost(network: Network) = changed()
        override fun onLinkPropertiesChanged(network: Network, linkProperties: android.net.LinkProperties) = changed()
    }

    private val cellularWatch = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            // Abroad the backup would cost the user money.
            val roaming = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && !networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING)
            cellular = network.takeUnless { roaming }
            changed()
        }

        override fun onLost(network: Network) {
            cellular = null
            changed()
        }
    }

    /** Several callbacks come for one change of network: they are read once, a moment later. */
    private fun changed() {
        handler.removeCallbacks(recompute)
        handler.postDelayed(recompute, SETTLE_MS)
    }

    /** Starts following; the networks of this moment, for gecko-client's first line. */
    fun start(): ColituGeckoNetworkState {
        state = read()
        runCatching {
            cm.registerNetworkCallback(
                NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build(),
                watch,
            )
        }
        if (maySecond) {
            runCatching {
                server = LocalServerSocket(binderName).also(::serve)
                // Asked for, not only listened to: Android switches mobile data off while Wi-Fi is the default.
                cm.requestNetwork(
                    NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),
                    cellularWatch,
                )
            }.onFailure { Log.w(TAG, "Colitu: Gecko: no second network (${it.javaClass.simpleName})") }
        }
        return state
    }

    fun stop() {
        if (stopped) return
        stopped = true
        runCatching { cm.unregisterNetworkCallback(watch) }
        if (maySecond) runCatching { cm.unregisterNetworkCallback(cellularWatch) }
        cellular = null
        // Closing the server does not end a waiting accept(); one more connection does.
        if (server != null) runCatching { LocalSocket().use { it.connect(LocalSocketAddress(binderName)) } }
        thread.quitSafely()
    }

    private fun read(): ColituGeckoNetworkState = runCatching {
        val default = defaultNetwork() ?: return state.copy(second = null, secondBinder = null)
        val backup = cellular?.takeIf { it != default && server != null }
        ColituGeckoNetworkState(nameOf(default), backup?.let(::nameOf), backup?.let { "@$binderName" })
    }.getOrDefault(state)

    /** The app is outside its own VPN, so its active network is the phone's. */
    private fun defaultNetwork(): Network? {
        fun outside(network: Network) = cm.getNetworkCapabilities(network)?.let {
            !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } == true
        cm.activeNetwork?.takeIf(::outside)?.let { return it }
        @Suppress("DEPRECATION")
        return cm.allNetworks.firstOrNull(::outside)
    }

    private fun nameOf(network: Network): String {
        val caps = cm.getNetworkCapabilities(network)
        val kind = when {
            caps == null -> "other"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
            else -> "other"
        }
        val link = cm.getLinkProperties(network)
        return ColituGeckoNetworkRules.name(
            kind,
            operator = runCatching { app.getSystemService(TelephonyManager::class.java)?.networkOperator }.getOrNull(),
            gateways = link?.routes.orEmpty().filter { it.isDefaultRoute }.mapNotNull { it.gateway },
            dns = link?.dnsServers.orEmpty(),
            domains = link?.domains,
            addresses = link?.linkAddresses.orEmpty().map { it.address },
        )
    }

    private fun serve(server: LocalServerSocket) {
        Thread({
            while (!stopped) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                runCatching { socket.use(::bind) }
            }
            runCatching { server.close() }
        }, "colitu-gecko-binder").apply { isDaemon = true }.start()
    }

    /** One socket of gecko-client: bound to mobile data, answered with one byte (0: done). */
    private fun bind(socket: LocalSocket) {
        // The name is in a namespace all apps share; only this app's own processes are served.
        if (stopped || socket.peerCredentials.uid != Process.myUid()) return
        socket.soTimeout = BIND_TIMEOUT_MS
        if (socket.inputStream.read() < 0) return
        val descriptors = socket.ancillaryFileDescriptors.orEmpty()
        val done = descriptors.isNotEmpty() && runCatching {
            val network = checkNotNull(cellular)
            descriptors.forEach(network::bindSocket)
        }.isSuccess
        descriptors.forEach { runCatching { Os.close(it) } }
        socket.outputStream.write(if (done) 0 else 1)
    }

    private companion object {
        const val TAG = "ColituGecko"
        const val SETTLE_MS = 300L
        const val BIND_TIMEOUT_MS = 2_000
    }
}
