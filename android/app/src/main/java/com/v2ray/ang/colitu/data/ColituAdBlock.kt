package com.v2ray.ang.colitu.data

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.tencent.mmkv.MMKV
import kotlinx.coroutines.launch

/**
 * Optional ad and tracker blocking. When it is on, every DNS lookup of the
 * device is answered by Colitu's own AdGuard Home servers over DNS-over-HTTPS
 * through the tunnel; ad and tracker domains resolve to 0.0.0.0. The servers
 * keep no query log.
 */
object ColituAdBlock {
    private const val KEY_ENABLED = "ad_block"

    private const val KEY_SERVERS = "ad_block_doh"

    /** Tag of the `dns` block [apply] writes; a config carrying it has ad blocking on. */
    const val DNS_TAG = "colitu-adblock-dns"

    /** At most this many resolvers are kept from the panel. */
    internal const val MAX_SERVERS = 8

    /**
     * Tried in order; the next one answers when one is down. They come from
     * the panel with the signed-in bootstrap ([remember]) and are kept here:
     * Colitu's own nodes, not compiled into the public app, and replaceable
     * without a release.
     */
    val dohServers: List<String> get() = cached().first

    /** False until the panel has named servers; the switch is then not shown. */
    val available: Boolean get() = dohServers.isNotEmpty()

    /** Nodes that run one of the [dohServers]; the server list tags them. */
    val dnsHosts: Set<String> get() = cached().second

    /**
     * Bumped whenever [remember] stores a different list (in this process), so
     * screens can refresh the switch and the server tags.
     */
    val changes = kotlinx.coroutines.flow.MutableStateFlow(0)

    // The stored list, read from MMKV and parsed once per process: the server
    // list asks for [dnsHosts] on every row and every redraw. Only [remember]
    // (UI process) changes the list, and it replaces this copy; the VPN process
    // never reads the list (it decides by the config, [activeIn]).
    @Volatile private var memo: Pair<List<String>, Set<String>>? = null

    private fun cached(): Pair<List<String>, Set<String>> {
        memo?.let { return it }
        val servers = parseServers(store.decodeString(KEY_SERVERS).orEmpty())
        return (servers to hostsOf(servers)).also { memo = it }
    }

    /**
     * Keeps the resolvers of a bootstrap answer (`ad_block.doh`). An answer
     * without the field (an older panel) changes nothing. An empty list is the
     * panel switching ad blocking off (Y20): the stored list is cleared, so
     * [available] turns false and the switch is hidden, like on Windows.
     */
    fun remember(bootstrap: JsonObject) {
        val servers = serversOf(bootstrap) ?: return
        val value = servers.joinToString(",")
        if (store.decodeString(KEY_SERVERS).orEmpty() == value) return
        store.encode(KEY_SERVERS, value)
        memo = servers to hostsOf(servers)
        health.reset()
        changes.value++
    }

    /** Whether the resolvers answer while a tunnel runs (Y20); paused, the next tunnel gets normal DNS. */
    val health = ColituAdBlockHealth()

    /** On, and not paused because its resolvers stopped answering: what the next tunnel is built with. */
    val active: Boolean get() = enabled && !health.paused

    /** An A question for example.com, id 0x434F ("CO"), recursion desired (same as Windows). */
    internal val PROBE_QUERY: ByteArray = byteArrayOf(
        0x43, 0x4F, 0x01, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
        0x07, 'e'.code.toByte(), 'x'.code.toByte(), 'a'.code.toByte(), 'm'.code.toByte(), 'p'.code.toByte(), 'l'.code.toByte(), 'e'.code.toByte(),
        0x03, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(), 0x00, 0x00, 0x01, 0x00, 0x01,
    )

    /** [server] with the probe question as its RFC 8484 `dns` parameter (base64url, no padding). */
    internal fun probeUrl(server: String): String {
        val dns = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(PROBE_QUERY)
        val query = runCatching { java.net.URI(server).rawQuery }.getOrNull()
        return if (query.isNullOrEmpty()) "${server.trimEnd('?')}?dns=$dns" else "$server&dns=$dns"
    }

    /** A DNS answer to [PROBE_QUERY]: same id, response bit set. A captive portal's HTML page is not one. */
    internal fun isProbeAnswer(body: ByteArray): Boolean =
        body.size >= 12 && body[0] == PROBE_QUERY[0] && body[1] == PROBE_QUERY[1] && (body[2].toInt() and 0x80) != 0

    /**
     * Asks every [servers] at once through the tunnel's loopback SOCKS inbound
     * ([proxy]); true as soon as one answers within [timeoutMs]. Nothing of the
     * user's lookups is sent: the question is always example.com.
     */
    suspend fun anyServerAnswers(servers: List<String>, proxy: com.v2ray.ang.colitu.api.LocalProxy, timeoutMs: Long): Boolean =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            if (servers.isEmpty()) return@withContext false
            com.v2ray.ang.colitu.api.ColituSocksAuth.install(proxy)
            val client = okhttp3.OkHttpClient.Builder()
                .proxy(java.net.Proxy(java.net.Proxy.Type.SOCKS, java.net.InetSocketAddress("127.0.0.1", proxy.port)))
                .callTimeout(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                .retryOnConnectionFailure(false)
                .build()
            try {
                kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
                    kotlinx.coroutines.coroutineScope {
                        val first = kotlinx.coroutines.CompletableDeferred<Boolean>()
                        val asks = servers.map { server ->
                            launch {
                                val ok = runCatching {
                                    client.newCall(
                                        okhttp3.Request.Builder().url(probeUrl(server)).header("Accept", "application/dns-message").build(),
                                    ).execute().use { response -> response.isSuccessful && isProbeAnswer(response.body?.bytes() ?: ByteArray(0)) }
                                }.getOrDefault(false)
                                if (ok) first.complete(true)
                            }
                        }
                        launch { asks.forEach { it.join() }; first.complete(false) }
                        val answered = first.await()
                        // The other servers' calls are blocking: cancel them so the scope ends now.
                        client.dispatcher.cancelAll()
                        answered
                    }
                } ?: false
            } finally {
                client.dispatcher.executorService.shutdown()
                client.connectionPool.evictAll()
            }
        }

    /** `ad_block.doh` of a bootstrap answer (valid resolvers only), null when the answer has no such field. */
    internal fun serversOf(bootstrap: JsonObject): List<String>? {
        val list = bootstrap.get("ad_block")?.takeIf { it.isJsonObject }?.asJsonObject
            ?.get("doh")?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
        return parseServers(list.mapNotNull { it.takeIf { e -> e.isJsonPrimitive }?.asString }.joinToString(","))
    }

    /**
     * DoH URLs only (https://host/...), at most [MAX_SERVERS]. A resolver on a
     * private, loopback, link-local or other non-public IP literal is dropped:
     * the config sends local networks direct, so such a resolver would take
     * every lookup out of the tunnel to the local network (as for the panel's
     * dns_policy, [XrayPolicySanitizer.validDnsAddress]).
     */
    internal fun parseServers(value: String): List<String> =
        value.split(',').map { it.trim() }
            .filter { it.startsWith("https://") && XrayPolicySanitizer.validDnsAddress(it) }
            .distinct()
            .take(MAX_SERVERS)

    internal fun hostsOf(servers: List<String>): Set<String> =
        servers.mapNotNullTo(mutableSetOf()) { runCatching { java.net.URI(it).host?.lowercase() }.getOrNull() }

    /**
     * True when [raw] is a config built with ad blocking ([apply] ran with
     * servers). The VPN service decides the tunnel's DNS address by this, so
     * the address always matches the config the core runs, even when the
     * setting or the stored list changed after the config was built.
     */
    fun activeIn(raw: String?): Boolean = runCatching {
        if (raw.isNullOrBlank() || !raw.contains(DNS_TAG)) return false
        val dns = JsonParser.parseString(raw).asJsonObject.get("dns")?.takeIf { it.isJsonObject }?.asJsonObject ?: return false
        dns.get("tag")?.takeIf { it.isJsonPrimitive }?.asString == DNS_TAG &&
            dns.get("servers")?.takeIf { it.isJsonArray }?.asJsonArray?.size()?.let { it > 0 } == true
    }.getOrDefault(false)

    /**
     * [raw] without what [apply] added: the ad-blocking `dns` block, the
     * `dns-out` outbound and every rule that sends to it or names the
     * ad-blocking DNS tag. [ColituDnsRoute.throughTunnel] then gives the
     * config its default resolvers and their rule again. Unchanged when [raw]
     * has no ad blocking.
     */
    fun remove(raw: String): String {
        if (!activeIn(raw)) return raw
        val json = JsonParser.parseString(raw).asJsonObject
        json.remove("dns")
        json.get("outbounds")?.takeIf { it.isJsonArray }?.asJsonArray?.let { outbounds ->
            json.add("outbounds", JsonArray().apply {
                outbounds.filterNot { it.isJsonObject && it.asJsonObject.get("tag")?.takeIf { t -> t.isJsonPrimitive }?.asString == DNS_OUT }.forEach(::add)
            })
        }
        json.get("routing")?.takeIf { it.isJsonObject }?.asJsonObject?.let { routing ->
            routing.get("rules")?.takeIf { it.isJsonArray }?.asJsonArray?.let { rules ->
                routing.add("rules", JsonArray().apply {
                    rules.filterNot { element ->
                        val rule = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@filterNot false
                        rule.get("outboundTag")?.takeIf { it.isJsonPrimitive }?.asString == DNS_OUT ||
                            rule.get("inboundTag")?.takeIf { it.isJsonArray }?.asJsonArray?.any { it.isJsonPrimitive && it.asString == DNS_TAG } == true
                    }.forEach(::add)
                })
            }
        }
        return json.toString()
    }

    private const val DNS_OUT = "dns-out"

    /**
     * A stored runtime profile with ad blocking switched on or off without a
     * reconnect (tile, widget and Always-on start it): the old ad-blocking DNS
     * comes out, the new one goes in when [enabled] and [servers] are given,
     * the warm spare's rules follow and the core's DNS stays in the tunnel.
     */
    fun storedProfile(raw: String, enabled: Boolean, servers: List<String>): String {
        val base = remove(raw)
        val layered = if (enabled && servers.isNotEmpty()) apply(base, on = true, servers = servers) else base
        return ColituDnsRoute.throughTunnel(ColituWarmSpare.reroute(layered))
    }

    // Same store as ColituController; the VPN service reads it in its own process.
    private val store by lazy { MMKV.mmkvWithID("COLITU_SETTINGS", MMKV.MULTI_PROCESS_MODE) }

    var enabled: Boolean
        get() = available && store.decodeBool(KEY_ENABLED, false)
        set(value) {
            store.encode(KEY_ENABLED, value)
        }

    /**
     * [raw] with Xray answering DNS itself: port-53 traffic from the tunnel
     * goes to a `dns` outbound, and Xray resolves through [dohServers] over the
     * proxy. Returns [raw] unchanged when blocking is off or paused ([active]).
     */
    fun apply(raw: String, on: Boolean = active, servers: List<String> = dohServers): String {
        if (!on || servers.isEmpty()) return raw
        val json = JsonParser.parseString(raw).asJsonObject
        json.add("dns", JsonObject().apply {
            add("servers", JsonArray().apply { servers.forEach(::add) })
            addProperty("queryStrategy", "UseIP")
            addProperty("tag", DNS_TAG)
        })
        val outbounds = json.get("outbounds")?.takeIf { it.isJsonArray }?.asJsonArray ?: JsonArray()
        val hasDnsOut = outbounds.any { it.isJsonObject && it.asJsonObject.get("tag")?.asString == "dns-out" }
        if (!hasDnsOut) {
            outbounds.add(JsonObject().apply {
                addProperty("tag", "dns-out")
                addProperty("protocol", "dns")
            })
        }
        json.add("outbounds", outbounds)
        val routing = json.get("routing")?.takeIf { it.isJsonObject }?.asJsonObject ?: JsonObject()
        val rules = JsonArray().apply {
            add(JsonObject().apply {
                addProperty("type", "field")
                addProperty("port", "53")
                addProperty("outboundTag", "dns-out")
            })
            routing.get("rules")?.takeIf { it.isJsonArray }?.asJsonArray
                ?.filterNot { it.isJsonObject && it.asJsonObject.get("outboundTag")?.asString == "dns-out" }
                ?.forEach(::add)
        }
        routing.add("rules", rules)
        json.add("routing", routing)
        return json.toString()
    }
}
