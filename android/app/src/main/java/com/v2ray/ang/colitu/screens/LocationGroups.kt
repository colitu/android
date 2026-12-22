package com.v2ray.ang.colitu.screens

import com.v2ray.ang.colitu.data.ColituServer

/** One row of the Locations list: a plain server, or a country with several cities. */
internal sealed interface LocationEntry {
    data class Single(val server: ColituServer) : LocationEntry

    /**
     * A country with two or more servers. [servers] keep the order they came in, so the
     * caller's sort decides the cities' order, except that the panel's recommended ones
     * ([ColituServer.recommended]) come first; [expandedByDefault] is true when the
     * selected server is one of them.
     */
    data class Group(
        val countryCode: String,
        val servers: List<ColituServer>,
        val expandedByDefault: Boolean,
    ) : LocationEntry
}

/**
 * Groups an already filtered and sorted server list by country code. Countries keep
 * the order of their first server (so the sort applies to countries and, inside each
 * group, to cities; recommended servers first in their country). A country with exactly one server, or a server without a country
 * code, stays a [LocationEntry.Single]. With [flat] (a search query) nothing is grouped.
 */
internal fun groupByCountry(
    servers: List<ColituServer>,
    selectedServerId: String?,
    flat: Boolean = false,
): List<LocationEntry> {
    if (flat) return servers.map { LocationEntry.Single(it) }
    val byCountry = LinkedHashMap<String, MutableList<ColituServer>>()
    val order = mutableListOf<Any>()
    for (server in servers) {
        val code = server.countryCode?.trim()?.uppercase().orEmpty()
        if (code.isEmpty()) {
            order += server
            continue
        }
        val list = byCountry[code]
        if (list == null) {
            byCountry[code] = mutableListOf(server)
            order += code
        } else {
            list += server
        }
    }
    return order.map { item ->
        if (item is ColituServer) return@map LocationEntry.Single(item)
        val code = item as String
        val list = byCountry.getValue(code)
        if (list.size == 1) LocationEntry.Single(list[0])
        else LocationEntry.Group(code, recommendedFirst(list), selectedServerId != null && list.any { it.id == selectedServerId })
    }
}

/** The panel's recommended servers first, the rest in the order they came (stable). */
internal fun recommendedFirst(servers: List<ColituServer>): List<ColituServer> =
    servers.sortedBy { if (it.recommended) 0 else 1 }

/** The lowest ping among the group's servers that are online; null when none was measured. */
internal fun bestPing(servers: List<ColituServer>, pingOf: (ColituServer) -> Int?): Int? =
    servers.filter { it.isAvailable }.mapNotNull(pingOf).minOrNull()

/**
 * One end of a multihop route in the app language: the country from its code ("Россия"),
 * else the country found in the panel's label without its number ("Rusya 6" → "Россия"),
 * else the label as a display name. Never a raw code or the panel's Turkish name.
 */
internal fun routeEndName(end: com.v2ray.ang.colitu.data.ColituRouteEndpoint): String {
    val loc = com.v2ray.ang.colitu.l10n.ColituLoc
    end.country?.takeIf { loc.hasCountry(it) }?.let { return loc.countryName(it) }
    val bare = end.label.trim().replace(Regex("\\s*\\d+$"), "")
    loc.countryCodeForName(bare)?.let { return loc.countryName(it) }
    return com.v2ray.ang.colitu.l10n.ColituServerNames.displayName(end.label)
}

/** A multihop route as "Россия → Швейцария" (see [routeEndName]); the panel's name when it has no ends. */
internal fun routeName(route: ColituServer): String {
    val ends = route.route ?: return com.v2ray.ang.colitu.l10n.ColituServerNames.route(route.displayName)
    return "${routeEndName(ends.entry)} → ${routeEndName(ends.exit)}"
}
