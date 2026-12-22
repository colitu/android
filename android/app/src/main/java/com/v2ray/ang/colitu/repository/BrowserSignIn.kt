package com.v2ray.ang.colitu.repository

import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

/** Pure helpers for signing in through the system browser (PKCE, state, URLs). No Android types. */
internal object BrowserSignIn {
    const val REDIRECT_URI = "colitu://signin"
    const val PLATFORM = "android"
    const val TTL_MS = 10 * 60 * 1000L
    private const val SITE = "https://app.colitu.com"
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    private val random = SecureRandom()

    /** base64url without padding. */
    fun b64url(bytes: ByteArray): String {
        val sb = StringBuilder((bytes.size * 4 + 2) / 3)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xff
            val b1 = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xff else 0
            val b2 = if (i + 2 < bytes.size) bytes[i + 2].toInt() and 0xff else 0
            sb.append(ALPHABET[b0 shr 2])
            sb.append(ALPHABET[((b0 and 3) shl 4) or (b1 shr 4)])
            if (i + 1 < bytes.size) sb.append(ALPHABET[((b1 and 15) shl 2) or (b2 shr 6)])
            if (i + 2 < bytes.size) sb.append(ALPHABET[b2 and 63])
            i += 3
        }
        return sb.toString()
    }

    /** 32 random bytes, base64url (43 chars). Used for both verifier and state. */
    fun randomToken(): String = ByteArray(32).also { random.nextBytes(it) }.let(::b64url)

    fun challengeOf(verifier: String): String =
        b64url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

    /** Constant-time comparison of the state from the callback with the one we made. */
    fun stateMatches(expected: String?, actual: String?): Boolean {
        if (expected.isNullOrEmpty() || actual.isNullOrEmpty()) return false
        return MessageDigest.isEqual(expected.toByteArray(Charsets.UTF_8), actual.toByteArray(Charsets.UTF_8))
    }

    fun isCode(code: String?): Boolean = code != null && code.length == 43 && code.all { ALPHABET.indexOf(it) >= 0 }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** "&lang=xx": the site pages speak the app's language, not the browser's. */
    private fun langParam(lang: String) = if (Regex("^[a-z]{2}$").matches(lang)) "&lang=$lang" else ""

    /** "/app-signin?challenge=…" (path + query). */
    fun confirmPath(challenge: String, state: String, lang: String = ""): String =
        "/app-signin?challenge=${enc(challenge)}&redirect_uri=${enc(REDIRECT_URI)}&state=${enc(state)}&platform=$PLATFORM${langParam(lang)}"

    /** The browser URL for [provider] ("google" or "telegram"), or null for an unknown provider. */
    fun startUrl(provider: String, challenge: String, state: String, lang: String = "", invite: String = ""): String? {
        val next = enc(confirmPath(challenge, state, lang))
        // The site attaches the invite to an account it opens; an existing account ignores it.
        val inviteParam = if (invite.isEmpty()) "" else "&invite=${enc(invite)}"
        return when (provider) {
            "google" -> "$SITE/api/v1/web/auth/google/start?next=$next$inviteParam"
            "telegram" -> "$SITE/login?next=$next${langParam(lang)}$inviteParam"
            else -> null
        }
    }

    fun expired(startedAtMs: Long, nowMs: Long): Boolean = nowMs - startedAtMs > TTL_MS || nowMs < startedAtMs
}
