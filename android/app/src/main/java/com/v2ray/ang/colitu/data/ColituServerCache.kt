package com.v2ray.ang.colitu.data

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

/** The last server list as JSON, shown at start until the panel answers. */
object ColituServerCache {
    private val gson = Gson()
    private val type = object : TypeToken<List<ColituServer>>() {}.type

    fun encode(servers: List<ColituServer>): String? =
        if (servers.isEmpty()) null else runCatching { gson.toJson(servers, type) }.getOrNull()

    fun decode(raw: String?): List<ColituServer>? {
        if (raw.isNullOrBlank()) return null
        return runCatching { gson.fromJson<List<ColituServer>>(raw, type) }.getOrNull()
            // A field Gson left null in a non-null Kotlin property must not reach the screens.
            ?.filter { runCatching { it.id.isNotEmpty() && it.displayName.isNotEmpty() }.getOrDefault(false) }
            ?.takeIf { it.isNotEmpty() }
    }
}
