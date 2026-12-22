package com.v2ray.ang.colitu.api

import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * Reading answers of "passive" API calls: calls made with the stored access
 * token as it is, from the VPN process (`:RunSoLibV2RayDaemon`).
 *
 * That process never owns the session. Rotating the refresh token there would
 * invalidate the one the main process holds and sign the user out, so a
 * passive call must never refresh, retry through the authenticator, clear the
 * tokens or raise an auth event. A 401/403 (or no token at all) is just an
 * error result that the caller drops silently. Pure: no Android types, no
 * access to [ColituTokenManager] or [ColituAuthEvents].
 */
internal object ColituPassiveCall {
    const val GECKO_SIGNATURE_HEADER = "X-Gecko-Config-Signature"

    fun result(code: Int, body: String?, signature: String? = null): ColituApiClient.ApiResult<JsonObject> {
        if (code !in 200..299) {
            return ColituApiClient.ApiResult.Error(code, "api_error", isAuthError = code == 401 || code == 403)
        }
        if (code == 204 || body.isNullOrBlank()) return ColituApiClient.ApiResult.Success(JsonObject(), code)
        val parsed = runCatching { JsonParser.parseString(body).takeIf { it.isJsonObject }?.asJsonObject }.getOrNull()
            ?: return ColituApiClient.ApiResult.Error(code, "parse_error")
        return ColituApiClient.ApiResult.Success(parsed, code, rawBody = if (signature != null) body else null, signature = signature)
    }

    /**
     * The access token the panel last refused. It is not sent again: the main
     * process renews it, and until it has, every further call would only come
     * back 401 (a phone asked once a minute for as long as Gecko ran).
     */
    class RefusedToken {
        @Volatile private var refused: String? = null

        fun mayUse(token: String): Boolean = token != refused

        fun answered(token: String, code: Int) {
            if (code == 401) refused = token
        }
    }

    val noToken = ColituApiClient.ApiResult.Error(401, "no_token", isAuthError = true)
}
