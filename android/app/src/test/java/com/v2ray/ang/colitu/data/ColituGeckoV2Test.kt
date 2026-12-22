package com.v2ray.ang.colitu.data

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.v2ray.ang.colitu.api.ColituApiClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

/** ColituGecko 2: device key, network memory, second network. */
class ColituGeckoV2Test {
    private val socks = ColituCslAccount(41000, "user41000", "pass-0123456789abcdef")
    private val signature = "01" + "a".repeat(128)
    private val body = """{"v":1,"issued":1763190000,"anchors":[{"id":"a1"}]}"""
    private val seed = "5".repeat(64)
    private val public = "01" + "c".repeat(64)
    private val key = ColituGeckoDeviceKey(seed, public)
    private fun signed() = ColituGeckoRules.sign(body.toByteArray(), signature)!!
    private fun json(line: String): JsonObject = JsonParser.parseString(line.trim()).asJsonObject
    private fun ip(vararg text: String) = text.map { InetAddress.getByName(it) }

    @Test
    fun deviceKey_readsWhatGeckoClientWrites_andNothingElse() {
        val made = ColituGeckoDeviceKey.parse("""{"public":"$public","seed":"$seed"}""")!!
        assertEquals(seed, made.seed)
        assertEquals(public, ColituGeckoDeviceKey.parse(made.toJson())!!.public)
        listOf(null, "", "null", "[]", "{}", "Usage of gecko-client:", """{"seed":"$seed"}""", """{"seed":"abc","public":"$public"}""", """{"seed":"$seed","public":"02${"c".repeat(64)}"}""")
            .forEach { assertNull("$it", ColituGeckoDeviceKey.parse(it)) }
        assertFalse(made.toString().contains(seed.take(8)))
    }

    @Test
    fun request_namesOnlyThePublicKey() {
        assertEquals(emptyMap<String, String>(), ColituGeckoRules.requestHeaders(null))
        assertEquals(mapOf("X-Gecko-Device-Key" to public), ColituGeckoRules.requestHeaders(key))
    }

    @Test
    fun storedConfig_remembersTheKeyItsTicketsAreBoundTo() {
        val answer = ColituApiClient.ApiResult.Success(json(body), rawBody = body, signature = signature)
        val bound = ColituGeckoConfigResult.fromApi(answer, public).config!!
        assertEquals(public, bound.deviceKey)
        val back = ColituGeckoStore.unpack(ColituGeckoStore.pack(bound))!!
        assertEquals(public, back.deviceKey)
        assertEquals(signature, back.signature)
        assertEquals(body, String(back.body))
        // What 3.2.8 stored (two lines) still opens, as tickets bound to no key.
        assertNull(ColituGeckoStore.unpack(ColituGeckoStore.pack(signed()))!!.deviceKey)
        assertNull(ColituGeckoConfigResult.fromApi(answer).config!!.deviceKey)
    }

    @Test
    fun firstLine_carriesKeyNetworkAndMemory() {
        val line = ColituGeckoRules.secrets(
            ColituGeckoLaunch(socks), signed(), deviceKey = key,
            networks = ColituGeckoNetworkState("wifi|a"), memory = """{"v":1,"key":"k","networks":{}}""",
        )
        assertEquals(1, line.count { it == '\n' })
        val first = json(line)
        assertEquals(seed, first.get("device_key").asString)
        assertEquals("wifi|a", first.get("network").asString)
        assertEquals("k", first.getAsJsonObject("memory").get("key").asString)
        assertFalse("mobile data is not used unless the user allowed it", first.has("second"))
        assertFalse(json(ColituGeckoRules.secrets(ColituGeckoLaunch(socks), signed(), memory = "not json")).has("memory"))
    }

    @Test
    fun secondNetwork_isAnnouncedOnTheFirstLineEvenWhileThereIsNone() {
        val none = json(ColituGeckoRules.secrets(ColituGeckoLaunch(socks), signed(), networks = ColituGeckoNetworkState("wifi|a"), maySecond = true))
        assertTrue(none.has("second") && none.get("second").isJsonNull)
        val one = json(
            ColituGeckoRules.secrets(ColituGeckoLaunch(socks), signed(), networks = ColituGeckoNetworkState("wifi|a", "cellular|25001", "@x"), maySecond = true),
        ).getAsJsonObject("second")
        assertEquals("cellular|25001", one.get("network").asString)
        assertEquals("@x", one.get("binder").asString)
    }

    @Test
    fun laterLines_onlyWhatChanged() {
        val wifi = ColituGeckoNetworkState("wifi|a")
        val both = ColituGeckoNetworkState("wifi|a", "cellular|25001", "@x")
        assertNull(ColituGeckoNetworkRules.line(wifi, wifi, maySecond = true))
        assertNull("not allowed: never sent", ColituGeckoNetworkRules.line(wifi, both, maySecond = false))
        assertEquals(setOf("second"), json(ColituGeckoNetworkRules.line(wifi, both, maySecond = true)!!).keySet())
        val gone = json(ColituGeckoNetworkRules.line(both, wifi, maySecond = true)!!)
        assertTrue(gone.has("second") && gone.get("second").isJsonNull)
        assertEquals("""{"network":"cellular|25001"}""", ColituGeckoNetworkRules.line(wifi, ColituGeckoNetworkState("cellular|25001"), maySecond = false)!!.trim())
        assertNull("no network at all is not a new one", ColituGeckoNetworkRules.line(wifi, ColituGeckoNetworkState(), maySecond = false))
    }

    @Test
    fun networkName_sameWhenBack_differentElsewhere_andNoDeviceAddress() {
        fun home(address: String) = ColituGeckoNetworkRules.name("wifi", "25001", ip("192.168.1.1"), ip("192.168.1.1", "8.8.8.8"), null, ip("192.168.1.23", address))
        val name = home("2a02:2698:1111:1::5")
        assertEquals("another address of the same provider", name, home("2a02:2698:2222:9::7"))
        assertNotEquals(name, home("2a00:1370:1111:1::5"))
        assertFalse(name.contains("192.168.1.23") || name.contains("1111"))
        assertNotEquals(name, ColituGeckoNetworkRules.name("wifi", "25001", ip("10.0.0.1"), ip("10.0.0.1"), null, ip("10.0.0.7")))
        assertEquals("cellular|25001", ColituGeckoNetworkRules.name("cellular", "25001", ip("10.1.1.1"), ip("10.2.2.2"), null, ip("10.3.3.3")))
        assertEquals("cellular|", ColituGeckoNetworkRules.name("cellular", null, emptyList(), emptyList(), null, emptyList()))
    }

    @Test
    fun events_memoryAndSecondNetwork() {
        val memory = ColituGeckoRules.parseEvent("""gecko-client: event {"event":"memory","memory":{"v":1,"networks":{"ab":1}}}""")!!
        assertEquals("""{"v":1,"networks":{"ab":1}}""", memory.memory)
        assertFalse("never described", memory.describe().contains("ab"))
        assertNull(ColituGeckoRules.parseEvent("""gecko-client: event {"event":"memory","memory":"x"}"""))
        assertNull(ColituGeckoRules.parseEvent("""gecko-client: event {"event":"memory","memory":{"x":"${"y".repeat(ColituGeckoRules.MAX_MEMORY_CHARS)}"}}"""))
        assertEquals(true, ColituGeckoRules.parseEvent("""gecko-client: event {"event":"second_network","active":true}""")!!.active)
    }
}
