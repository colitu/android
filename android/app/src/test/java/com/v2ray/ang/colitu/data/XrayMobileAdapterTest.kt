package com.v2ray.ang.colitu.data

import com.google.gson.JsonParser
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class XrayMobileAdapterTest {
    private val now = Instant.parse("2026-09-11T10:00:00Z")

    @Test
    fun rendersRealityProfileWithoutLeakingEnvelopeFields() {
        val result = XrayMobileAdapter.render(envelope(), now)
        val runtime = JsonParser.parseString(requireNotNull(result.rawConfig)).asJsonObject
        val outbound = runtime.getAsJsonArray("outbounds")[0].asJsonObject
        assertEquals("vless", outbound.get("protocol").asString)
        assertEquals("reality", outbound.getAsJsonObject("streamSettings").get("security").asString)
        assertEquals(42L, result.revision)
        assertFalse(requireNotNull(result.rawConfig).contains("offline_grace_until"))
    }

    @Test
    fun readsTheServerCountry() {
        assertEquals(null, XrayMobileAdapter.render(envelope(), now).serverCountry)
        val russian = envelope().apply { getAsJsonObject("server").addProperty("country", "ru") }
        assertEquals("RU", XrayMobileAdapter.render(russian, now).serverCountry)
    }

    @Test
    fun rejectsExpiredOfflineGrace() {
        try {
            XrayMobileAdapter.render(envelope(), Instant.parse("2026-09-13T10:00:01Z"))
            fail("expired profile was accepted")
        } catch (expected: IllegalArgumentException) {
            assertEquals("CONFIG_EXPIRED", expected.message)
        }
    }

    @Test
    fun preservesBackendDnsAndRoutingPolicies() {
        val source = envelope()
        val profile = source.getAsJsonObject("profile").getAsJsonObject("payload")
        val dns = JsonParser.parseString("""{"servers":["https://dns.example.test/dns-query"]}""").asJsonObject
        val routing = JsonParser.parseString("""{"domainStrategy":"AsIs","rules":[{"type":"field","domain":["example.test"],"outboundTag":"proxy"}]}""").asJsonObject
        profile.add("dns_policy", dns)
        profile.add("routing_policy", routing)
        val runtime = JsonParser.parseString(XrayMobileAdapter.render(source, now).rawConfig).asJsonObject
        assertEquals(dns, runtime.getAsJsonObject("dns"))
        assertEquals(routing, runtime.getAsJsonObject("routing"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonpositiveRevision() {
        XrayMobileAdapter.render(envelope().apply { addProperty("revision", 0) }, now)
    }

    @Test
    fun acceptsUnsignedRevisionAboveLongMax() {
        // The panel sends the first 8 bytes of a SHA-256 as uint64; half of
        // all revisions are above Long.MAX_VALUE and used to be rejected.
        val source = JsonParser.parseString(
            envelope().toString().replace("\"revision\":42", "\"revision\":13345678901234567890"),
        ).asJsonObject
        val result = XrayMobileAdapter.render(source, now)
        assertTrue(result.revision != 0L)
        assertEquals("13345678901234567890", java.lang.Long.toUnsignedString(result.revision))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsRevisionWiderThan64Bits() {
        XrayMobileAdapter.render(
            JsonParser.parseString(envelope().toString().replace("\"revision\":42", "\"revision\":18446744073709551616")).asJsonObject,
            now,
        )
    }

    @Test
    fun localSocksInboundAlwaysRequiresTheSessionAccount() {
        val raw = requireNotNull(XrayMobileAdapter.render(envelope(), now).rawConfig)
        val placeholder = JsonParser.parseString(raw).asJsonObject.getAsJsonArray("inbounds")[0].asJsonObject
        assertEquals("password", placeholder.getAsJsonObject("settings").get("auth").asString)
        assertEquals("127.0.0.1", placeholder.get("listen").asString)

        val proxy = com.v2ray.ang.colitu.api.LocalProxy(34567, "user-a", "secret-b")
        val runtime = JsonParser.parseString(XrayMobileAdapter.withLocalProxy(raw, proxy)).asJsonObject
        val inbounds = runtime.getAsJsonArray("inbounds")
        assertEquals(1, inbounds.size())
        val socks = inbounds[0].asJsonObject
        assertEquals(34567, socks.get("port").asInt)
        val settings = socks.getAsJsonObject("settings")
        assertEquals("password", settings.get("auth").asString)
        val account = settings.getAsJsonArray("accounts")[0].asJsonObject
        assertEquals("user-a", account.get("user").asString)
        assertEquals("secret-b", account.get("pass").asString)
    }

    @Test
    fun renewedLocalProxyReplacesPortAndAccountButKeepsSniffing() {
        val raw = requireNotNull(XrayMobileAdapter.render(envelope(), now).rawConfig)
        val first = JsonParser.parseString(
            XrayMobileAdapter.withLocalProxy(raw, com.v2ray.ang.colitu.api.LocalProxy(34567, "user-a", "secret-b")),
        ).asJsonObject
        first.getAsJsonArray("inbounds")[0].asJsonObject.add("sniffing", JsonParser.parseString("""{"enabled":true}"""))

        val renewed = JsonParser.parseString(
            XrayMobileAdapter.withLocalProxy(first.toString(), com.v2ray.ang.colitu.api.LocalProxy(45678, "user-c", "secret-d")),
        ).asJsonObject
        val inbounds = renewed.getAsJsonArray("inbounds")
        assertEquals(1, inbounds.size())
        val socks = inbounds[0].asJsonObject
        assertEquals(45678, socks.get("port").asInt)
        assertEquals("user-c", socks.getAsJsonObject("settings").getAsJsonArray("accounts")[0].asJsonObject.get("user").asString)
        assertTrue(socks.getAsJsonObject("sniffing").get("enabled").asBoolean)
    }

    @Test
    fun runtimeHasNoAccessLog() {
        val log = JsonParser.parseString(XrayMobileAdapter.render(envelope(), now).rawConfig).asJsonObject.getAsJsonObject("log")
        assertEquals("none", log.get("access").asString)
    }

    @Test
    fun visionFlowOnlyOnRawTcp() {
        val tcp = JsonParser.parseString(XrayMobileAdapter.render(envelope(), now).rawConfig).asJsonObject
        val tcpUser = tcp.getAsJsonArray("outbounds")[0].asJsonObject.getAsJsonObject("settings")
            .getAsJsonArray("vnext")[0].asJsonObject.getAsJsonArray("users")[0].asJsonObject
        assertEquals("xtls-rprx-vision", tcpUser.get("flow").asString)

        val source = envelope()
        source.getAsJsonObject("profile").getAsJsonObject("payload").getAsJsonObject("transport").addProperty("type", "grpc")
        val grpc = JsonParser.parseString(XrayMobileAdapter.render(source, now).rawConfig).asJsonObject
        val grpcUser = grpc.getAsJsonArray("outbounds")[0].asJsonObject.getAsJsonObject("settings")
            .getAsJsonArray("vnext")[0].asJsonObject.getAsJsonArray("users")[0].asJsonObject
        assertFalse(grpcUser.has("flow"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvertedLifetime() {
        XrayMobileAdapter.render(envelope().apply { addProperty("expires_at", "2026-09-14T00:00:00Z") }, now)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsProtocolSecurityMismatch() {
        XrayMobileAdapter.render(envelope().also {
            it.getAsJsonObject("profile").getAsJsonObject("payload")
                .getAsJsonObject("security").addProperty("type", "tls")
        }, now)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnsupportedTransport() {
        XrayMobileAdapter.render(envelope().also {
            it.getAsJsonObject("profile").getAsJsonObject("payload")
                .getAsJsonObject("transport").addProperty("type", "quic")
        }, now)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPublicEndpointHostLiteral() {
        XrayMobileAdapter.render(envelope().also {
            it.getAsJsonObject("profile").getAsJsonObject("payload")
                .getAsJsonObject("endpoint").addProperty("host", "192.168.1.10")
        }, now)
    }

    @Test
    fun keepsPublicEndpointHostLiteral() {
        val config = XrayMobileAdapter.render(envelope().also {
            it.getAsJsonObject("profile").getAsJsonObject("payload")
                .getAsJsonObject("endpoint").addProperty("host", "203.0.113.9")
        }, now)
        assertTrue(config.rawConfig!!.contains("203.0.113.9"))
    }

    @Test
    fun rendersEveryCandidateTransportWithHysteria2AsNativeQuic() {
        val source = envelope()
        source.add("candidates", JsonParser.parseString(
            """[
              {"protocol":"hysteria2","profile":{"format":"xray-mobile-v1","payload":{
                "schema_version":1,"protocol":"hysteria2",
                "endpoint":{"host":"hy.example.test","port":8443},
                "credentials":{"password":"fixture-password"},
                "transport":{"type":"hysteria"},
                "security":{"type":"tls","server_name":"hy.example.test"}}}},
              {"protocol":"vless-reality","profile":{"format":"xray-mobile-v1","payload":{"schema_version":1,"protocol":"vless-reality"}}},
              {"protocol":"tuic","profile":{"format":"xray-mobile-v1","payload":{"schema_version":1,"protocol":"tuic"}}}
            ]""",
        ))
        val configs = XrayMobileAdapter.renderCandidates(source, now)
        assertEquals(listOf("vless-reality", "hysteria2"), configs.map { it.protocolType })

        val runtime = JsonParser.parseString(requireNotNull(configs[1].rawConfig)).asJsonObject
        val outbound = runtime.getAsJsonArray("outbounds")[0].asJsonObject
        assertEquals("proxy", outbound.get("tag").asString)
        assertEquals("hysteria", outbound.get("protocol").asString)
        assertEquals("hy.example.test", outbound.getAsJsonObject("settings").get("address").asString)
        val stream = outbound.getAsJsonObject("streamSettings")
        assertEquals("hysteria", stream.get("network").asString)
        assertEquals("tls", stream.get("security").asString)
        assertEquals("fixture-password", stream.getAsJsonObject("hysteriaSettings").get("auth").asString)
        assertEquals("hy.example.test", stream.getAsJsonObject("tlsSettings").get("serverName").asString)
        // Counters for the live speed on the home screen.
        assertTrue(runtime.getAsJsonObject("policy").getAsJsonObject("system").get("statsOutboundDownlink").asBoolean)
    }

    @Test
    fun hysteria2IsPreferredOverTcpTransports() {
        val rank = XrayMobileAdapter.transportRank
        assertTrue(rank.getValue("hysteria2") < rank.getValue("vless-reality"))
        assertTrue(rank.getValue("vless-reality") < rank.getValue("vless-xhttp"))
        assertTrue(rank.getValue("vless-xhttp") < rank.getValue("trojan"))
        assertTrue(rank.getValue("trojan") < rank.getValue("shadowsocks"))
    }

    @Test
    fun rendersVlessXhttpWithRealityAndNoVisionFlow() {
        val source = envelope()
        val payload = source.getAsJsonObject("profile").getAsJsonObject("payload")
        payload.addProperty("protocol", "vless-xhttp")
        payload.add("transport", JsonParser.parseString("""{"type":"xhttp","path":"/fixture-path","mode":"auto"}"""))
        val result = XrayMobileAdapter.render(source, now)
        assertEquals("vless-xhttp", result.protocolType)
        val outbound = JsonParser.parseString(requireNotNull(result.rawConfig)).asJsonObject.getAsJsonArray("outbounds")[0].asJsonObject
        assertEquals("vless", outbound.get("protocol").asString)
        val stream = outbound.getAsJsonObject("streamSettings")
        assertEquals("xhttp", stream.get("network").asString)
        assertEquals("reality", stream.get("security").asString)
        assertEquals("/fixture-path", stream.getAsJsonObject("xhttpSettings").get("path").asString)
        assertEquals("auto", stream.getAsJsonObject("xhttpSettings").get("mode").asString)
        val user = outbound.getAsJsonObject("settings").getAsJsonArray("vnext")[0].asJsonObject.getAsJsonArray("users")[0].asJsonObject
        assertFalse(user.has("flow"))
    }

    private fun wsSource(transport: String, security: String): com.google.gson.JsonObject {
        val source = envelope()
        val payload = source.getAsJsonObject("profile").getAsJsonObject("payload")
        payload.addProperty("protocol", "vless-ws")
        payload.getAsJsonObject("endpoint").addProperty("host", "relay.example.test")
        payload.add("transport", JsonParser.parseString(transport))
        payload.add("security", JsonParser.parseString(security))
        return source
    }

    @Test
    fun rendersVlessWsWithTlsAndNoFlow() {
        val source = wsSource(
            """{"type":"ws","path":"/service/telemetry/fixture/","host":"cdn.example.test"}""",
            """{"type":"tls","server_name":"relay.example.test","fingerprint":"firefox","alpn":["http/1.1"]}""",
        )
        val result = XrayMobileAdapter.render(source, now)
        assertEquals("vless-ws", result.protocolType)
        val outbound = JsonParser.parseString(requireNotNull(result.rawConfig)).asJsonObject.getAsJsonArray("outbounds")[0].asJsonObject
        assertEquals("vless", outbound.get("protocol").asString)
        val stream = outbound.getAsJsonObject("streamSettings")
        assertEquals("ws", stream.get("network").asString)
        assertEquals("tls", stream.get("security").asString)
        assertEquals("/service/telemetry/fixture/", stream.getAsJsonObject("wsSettings").get("path").asString)
        assertEquals("cdn.example.test", stream.getAsJsonObject("wsSettings").get("host").asString)
        val tls = stream.getAsJsonObject("tlsSettings")
        assertEquals("relay.example.test", tls.get("serverName").asString)
        assertEquals("firefox", tls.get("fingerprint").asString)
        assertEquals(1, tls.getAsJsonArray("alpn").size())
        assertEquals("http/1.1", tls.getAsJsonArray("alpn")[0].asString)
        val user = outbound.getAsJsonObject("settings").getAsJsonArray("vnext")[0].asJsonObject.getAsJsonArray("users")[0].asJsonObject
        assertFalse(user.has("flow"))
    }

    @Test
    fun vlessWsFallsBackToDefaultsAndRanksLast() {
        val source = wsSource("""{"type":"ws","path":"/p/"}""", """{"type":"tls"}""")
        val result = XrayMobileAdapter.render(source, now)
        val stream = JsonParser.parseString(requireNotNull(result.rawConfig)).asJsonObject
            .getAsJsonArray("outbounds")[0].asJsonObject.getAsJsonObject("streamSettings")
        assertEquals("relay.example.test", stream.getAsJsonObject("wsSettings").get("host").asString)
        val tls = stream.getAsJsonObject("tlsSettings")
        assertEquals("relay.example.test", tls.get("serverName").asString)
        assertEquals("firefox", tls.get("fingerprint").asString)
        assertEquals("http/1.1", tls.getAsJsonArray("alpn")[0].asString)
        assertEquals(XrayMobileAdapter.transportRank.values.max(), XrayMobileAdapter.transportRank.getValue("vless-reality-relay"))
        assertTrue(XrayMobileAdapter.transportRank.getValue("trojan") < XrayMobileAdapter.transportRank.getValue("vless-ws"))
        assertFalse("vless-ws" in ColituTransportChoice.METHODS)
    }

    @Test(expected = IllegalArgumentException::class)
    fun vlessWsRejectsPathWithoutLeadingSlash() {
        XrayMobileAdapter.render(wsSource("""{"type":"ws","path":"p/"}""", """{"type":"tls"}"""), now)
    }

    @Test
    fun xhttpXmuxPassesOnlyKnownKeysWithSafeValues() {
        val source = envelope()
        val payload = source.getAsJsonObject("profile").getAsJsonObject("payload")
        payload.addProperty("protocol", "vless-xhttp")
        payload.add("transport", JsonParser.parseString(
            """{"type":"xhttp","path":"/p","mode":"auto","xmux":{"maxConnections":1,"maxConcurrency":"16-32","hMaxReusableSecs":"x; drop","evil":5}}"""))
        val outbound = JsonParser.parseString(requireNotNull(XrayMobileAdapter.render(source, now).rawConfig)).asJsonObject
            .getAsJsonArray("outbounds")[0].asJsonObject
        val xmux = outbound.getAsJsonObject("streamSettings").getAsJsonObject("xhttpSettings")
            .getAsJsonObject("extra").getAsJsonObject("xmux")
        assertEquals(1, xmux.get("maxConnections").asInt)
        assertEquals("16-32", xmux.get("maxConcurrency").asString)
        assertFalse(xmux.has("hMaxReusableSecs"))
        assertFalse(xmux.has("evil"))
    }

    @Test
    fun xmuxTestSpecParsesNumbersAndRanges() {
        val spec = requireNotNull(XrayMobileAdapter.xmuxTestSpec("maxConnections=1; maxConcurrency=16-32;broken"))
        assertEquals(1, spec.get("maxConnections").asInt)
        assertEquals("16-32", spec.get("maxConcurrency").asString)
        assertEquals(null, XrayMobileAdapter.xmuxTestSpec(""))
    }

    @Test
    fun xhttpWithoutXmuxKeepsTheDefaults() {
        val source = envelope()
        val payload = source.getAsJsonObject("profile").getAsJsonObject("payload")
        payload.addProperty("protocol", "vless-xhttp")
        payload.add("transport", JsonParser.parseString("""{"type":"xhttp","path":"/p","mode":"auto"}"""))
        val outbound = JsonParser.parseString(requireNotNull(XrayMobileAdapter.render(source, now).rawConfig)).asJsonObject
            .getAsJsonArray("outbounds")[0].asJsonObject
        assertFalse(outbound.getAsJsonObject("streamSettings").getAsJsonObject("xhttpSettings").has("extra"))
    }

    // A missing field is reported like every other missing profile field.
    @Test(expected = IllegalStateException::class)
    fun rejectsVlessXhttpWithoutPath() {
        val source = envelope()
        val payload = source.getAsJsonObject("profile").getAsJsonObject("payload")
        payload.addProperty("protocol", "vless-xhttp")
        payload.add("transport", JsonParser.parseString("""{"type":"xhttp"}"""))
        XrayMobileAdapter.render(source, now)
    }

    @Test
    fun screensShowColituNamesInsteadOfProtocolNames() {
        for (protocol in XrayMobileAdapter.transportRank.keys) {
            val name = XrayMobileAdapter.transportName(protocol)
            assertTrue("$protocol has no name", name.isNotBlank() && !name.startsWith("transport."))
            for (technical in listOf("Hysteria", "VLESS", "Reality", "XHTTP", "Trojan", "Shadowsocks")) {
                assertFalse("$protocol shows $technical", name.contains(technical, ignoreCase = true))
            }
        }
        assertEquals("", XrayMobileAdapter.transportName(null))
    }

    @Test
    fun hysteria2PortHoppingGoesIntoFinalmaskAndKeepsEndpointPort() {
        val outbound = hysteria2Outbound("""{"type":"hysteria","hop_ports":"20000-40000","hop_interval":30}""")
        assertEquals(8443, outbound.getAsJsonObject("settings").get("port").asInt)
        val stream = outbound.getAsJsonObject("streamSettings")
        val finalmask = stream.getAsJsonObject("finalmask")
        val mask = finalmask.getAsJsonArray("udp").single().asJsonObject
        assertEquals("udphop", mask.get("type").asString)
        val hop = mask.getAsJsonObject("settings")
        assertEquals("20000-40000", hop.get("remotePorts").asString)
        assertEquals("intervalLocal,intervalRemote", hop.get("mode").asString)
        assertEquals(30, hop.get("interval").asInt)
        // Both older shapes are ignored by Xray 26.10 without an error and must not be emitted.
        assertFalse(finalmask.has("quicParams"))
        assertFalse(stream.getAsJsonObject("hysteriaSettings").has("udphop"))
    }

    @Test
    fun hysteria2HopIntervalDefaultsWhenMissing() {
        val outbound = hysteria2Outbound("""{"type":"hysteria","hop_ports":"20000-40000"}""")
        val hop = outbound.getAsJsonObject("streamSettings").getAsJsonObject("finalmask")
            .getAsJsonArray("udp").single().asJsonObject.getAsJsonObject("settings")
        assertEquals(30, hop.get("interval").asInt)
    }

    @Test
    fun hysteria2WithoutOrWithMalformedHopPortsIsUnchanged() {
        val plain = hysteria2Outbound("""{"type":"hysteria"}""").toString()
        assertFalse(plain.contains("finalmask"))
        for (bad in listOf("\"\"", "\"20000\"", "\"200-400\"", "\"20000-400000\"", "\"40000-20000\"", "\"70000-80000\"", "\"a-b\"", "20000", "null")) {
            val outbound = hysteria2Outbound("""{"type":"hysteria","hop_ports":$bad,"hop_interval":30}""")
            assertEquals("hop_ports=$bad", plain, outbound.toString())
        }
    }

    private fun hysteria2Outbound(transport: String): com.google.gson.JsonObject {
        val source = envelope()
        val payload = source.getAsJsonObject("profile").getAsJsonObject("payload")
        payload.addProperty("protocol", "hysteria2")
        payload.add("endpoint", JsonParser.parseString("""{"host":"hy.example.test","port":8443}"""))
        payload.add("credentials", JsonParser.parseString("""{"password":"fixture-password"}"""))
        payload.add("transport", JsonParser.parseString(transport))
        payload.add("security", JsonParser.parseString("""{"type":"tls","server_name":"hy.example.test"}"""))
        val result = XrayMobileAdapter.render(source, now)
        return JsonParser.parseString(requireNotNull(result.rawConfig)).asJsonObject.getAsJsonArray("outbounds")[0].asJsonObject
    }

    private fun envelope() = JsonParser.parseString(
        """{
          "revision":42,
          "expires_at":"2026-09-12T10:00:00Z",
          "offline_grace_until":"2026-09-13T10:00:00Z",
          "server":{"id":"server-1"},
          "profile":{"format":"xray-mobile-v1","payload":{
            "schema_version":1,"protocol":"vless-reality",
            "endpoint":{"host":"vpn.example.test","port":443},
            "credentials":{"uuid":"11111111-1111-4111-8111-111111111111"},
            "transport":{"type":"tcp"},
            "security":{"type":"reality","server_name":"cdn.example.test","public_key":"public","short_id":"abcd","fingerprint":"chrome"}
          }}
        }""",
    ).asJsonObject

    @Test
    fun rendersVlessRealityRelayLikeRealityWithProfileFingerprint() {
        val source = envelope()
        val payload = source.getAsJsonObject("profile").getAsJsonObject("payload")
        payload.addProperty("protocol", "vless-reality-relay")
        payload.getAsJsonObject("endpoint").addProperty("host", "relay.example.test")
        payload.add("transport", JsonParser.parseString("""{"type":"tcp"}"""))
        payload.add("security", JsonParser.parseString("""{"type":"reality","server_name":"exit.example.test","public_key":"pk","short_id":"ab","fingerprint":"firefox"}"""))
        val result = XrayMobileAdapter.render(source, now)
        assertEquals("vless-reality-relay", result.protocolType)
        val outbound = JsonParser.parseString(requireNotNull(result.rawConfig)).asJsonObject.getAsJsonArray("outbounds")[0].asJsonObject
        val stream = outbound.getAsJsonObject("streamSettings")
        assertEquals("tcp", stream.get("network").asString)
        assertEquals("reality", stream.get("security").asString)
        val reality = stream.getAsJsonObject("realitySettings")
        assertEquals("exit.example.test", reality.get("serverName").asString)
        assertEquals("firefox", reality.get("fingerprint").asString)
        val user = outbound.getAsJsonObject("settings").getAsJsonArray("vnext")[0].asJsonObject.getAsJsonArray("users")[0].asJsonObject
        assertEquals("xtls-rprx-vision", user.get("flow").asString)
        assertFalse(ColituMultihop.isVless("vless-reality-relay"))
    }

    @Test
    fun whitelistRelayUsesFlowlessTwinWithMux() {
        val source = envelope()
        val payload = source.getAsJsonObject("profile").getAsJsonObject("payload")
        payload.addProperty("protocol", "vless-reality-relay")
        payload.getAsJsonObject("endpoint").addProperty("host", "192.0.2.10")
        payload.add("transport", JsonParser.parseString("""{"type":"tcp"}"""))
        payload.add("security", JsonParser.parseString("""{"type":"reality","server_name":"wl.example.test","public_key":"pk","short_id":"ab","fingerprint":"chrome"}"""))
        val saved = XrayMobileAdapter.whitelistMuxNames
        XrayMobileAdapter.whitelistMuxNames = XrayMobileAdapter.muxNames(" WL.example.test , other.example.test")
        val result = try { XrayMobileAdapter.render(source, now) } finally { XrayMobileAdapter.whitelistMuxNames = saved }
        val outbound = JsonParser.parseString(requireNotNull(result.rawConfig)).asJsonObject.getAsJsonArray("outbounds")[0].asJsonObject
        val reality = outbound.getAsJsonObject("streamSettings").getAsJsonObject("realitySettings")
        assertEquals("wl.example.test", reality.get("serverName").asString)
        val user = outbound.getAsJsonObject("settings").getAsJsonArray("vnext")[0].asJsonObject.getAsJsonArray("users")[0].asJsonObject
        assertFalse(user.has("flow"))
        // Same derivation as the exit (colitu-wlmux-sync): UUID v3 of "colitu-wlmux:" + id.
        assertEquals(XrayMobileAdapter.whitelistMuxId("11111111-1111-4111-8111-111111111111"), user.get("id").asString)
        assertEquals("45bddc7c-8f94-3550-bceb-dcb56b57d5cf", XrayMobileAdapter.whitelistMuxId("22222222-2222-4222-8222-222222222222"))
        val mux = outbound.getAsJsonObject("mux")
        assertTrue(mux.get("enabled").asBoolean)
        assertEquals(8, mux.get("concurrency").asInt)
        assertEquals("pk", reality.get("publicKey").asString)
    }

    @Test
    fun relayNotNamedForMuxKeepsVision() {
        val source = envelope()
        val payload = source.getAsJsonObject("profile").getAsJsonObject("payload")
        payload.addProperty("protocol", "vless-reality-relay")
        payload.add("transport", JsonParser.parseString("""{"type":"tcp"}"""))
        payload.add("security", JsonParser.parseString("""{"type":"reality","server_name":"plain.example.test","public_key":"pk","short_id":"ab","fingerprint":"chrome"}"""))
        val saved = XrayMobileAdapter.whitelistMuxNames
        XrayMobileAdapter.whitelistMuxNames = XrayMobileAdapter.muxNames("wl.example.test")
        val result = try { XrayMobileAdapter.render(source, now) } finally { XrayMobileAdapter.whitelistMuxNames = saved }
        val outbound = JsonParser.parseString(requireNotNull(result.rawConfig)).asJsonObject.getAsJsonArray("outbounds")[0].asJsonObject
        val user = outbound.getAsJsonObject("settings").getAsJsonArray("vnext")[0].asJsonObject.getAsJsonArray("users")[0].asJsonObject
        assertEquals("xtls-rprx-vision", user.get("flow").asString)
        assertEquals("11111111-1111-4111-8111-111111111111", user.get("id").asString)
        assertFalse(outbound.has("mux"))
        assertTrue(XrayMobileAdapter.muxNames(" , ").isEmpty())
    }
}
