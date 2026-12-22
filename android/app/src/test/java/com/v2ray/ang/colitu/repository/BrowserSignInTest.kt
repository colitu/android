package com.v2ray.ang.colitu.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserSignInTest {
    @Test
    fun pkceVector() {
        assertEquals(
            "ZrR0d9NfsN1hJCZ5IX0yoe8pG4s61drytBKEZRN_vLg",
            BrowserSignIn.challengeOf("colitu-pkce-test-vector-0123456789abcdefghij"),
        )
    }

    @Test
    fun randomTokenShape() {
        val a = BrowserSignIn.randomToken()
        assertEquals(43, a.length)
        assertTrue(a.matches(Regex("^[A-Za-z0-9_-]{43}$")))
        assertNotEquals(a, BrowserSignIn.randomToken())
        assertEquals(43, BrowserSignIn.challengeOf(a).length)
    }

    @Test
    fun stateCheck() {
        val s = BrowserSignIn.randomToken()
        assertTrue(BrowserSignIn.stateMatches(s, s))
        assertFalse(BrowserSignIn.stateMatches(s, BrowserSignIn.randomToken()))
        assertFalse(BrowserSignIn.stateMatches(s, null))
        assertFalse(BrowserSignIn.stateMatches(null, s))
        assertFalse(BrowserSignIn.stateMatches("", ""))
    }

    @Test
    fun codeShape() {
        assertTrue(BrowserSignIn.isCode(BrowserSignIn.randomToken()))
        assertFalse(BrowserSignIn.isCode("short"))
        assertFalse(BrowserSignIn.isCode(null))
        assertFalse(BrowserSignIn.isCode("a".repeat(42) + "+"))
    }

    @Test
    fun urls() {
        assertEquals("colitu://signin", BrowserSignIn.REDIRECT_URI)
        val path = BrowserSignIn.confirmPath("CH", "ST")
        assertEquals("/app-signin?challenge=CH&redirect_uri=colitu%3A%2F%2Fsignin&state=ST&platform=android", path)
        val next = "%2Fapp-signin%3Fchallenge%3DCH%26redirect_uri%3Dcolitu%253A%252F%252Fsignin%26state%3DST%26platform%3Dandroid"
        assertEquals("https://app.colitu.com/api/v1/web/auth/google/start?next=$next", BrowserSignIn.startUrl("google", "CH", "ST"))
        assertEquals("https://app.colitu.com/login?next=$next", BrowserSignIn.startUrl("telegram", "CH", "ST"))
        assertNull(BrowserSignIn.startUrl("other", "CH", "ST"))
    }

    @Test
    fun expiry() {
        assertFalse(BrowserSignIn.expired(1000, 1000 + BrowserSignIn.TTL_MS))
        assertTrue(BrowserSignIn.expired(1000, 1001 + BrowserSignIn.TTL_MS))
    }

    @Test
    fun `an invite code goes with the browser sign-in and is left out when there is none`() {
        val with = BrowserSignIn.startUrl("google", "c", "s", "ru", "ABC123")!!
        assertTrue(with.endsWith("&invite=ABC123"))
        assertTrue(BrowserSignIn.startUrl("telegram", "c", "s", "ru", "ABC123")!!.endsWith("&lang=ru&invite=ABC123"))
        assertFalse(BrowserSignIn.startUrl("google", "c", "s", "ru")!!.contains("invite"))
        // Never inside next=: the confirm page does not read it.
        assertFalse(with.substringAfter("next=").substringBefore("&").contains("invite"))
    }
}
