package com.v2ray.ang.colitu.screens

import android.os.SystemClock
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.v2ray.ang.colitu.app.ColituController
import com.v2ray.ang.colitu.data.ColituQuickServers
import com.v2ray.ang.colitu.data.ColituServer
import com.v2ray.ang.colitu.data.ColituWhitelistRow
import com.v2ray.ang.colitu.design.ColituButton
import com.v2ray.ang.colitu.design.ColituRadius
import com.v2ray.ang.colitu.design.pressable
import androidx.compose.foundation.verticalScroll
import com.v2ray.ang.colitu.design.CText
import com.v2ray.ang.colitu.design.ColituColors
import com.v2ray.ang.colitu.design.ColituField
import com.v2ray.ang.colitu.design.ColituFlag
import com.v2ray.ang.colitu.design.ColituIcon
import com.v2ray.ang.colitu.design.ColituIcons
import com.v2ray.ang.colitu.design.ColituPanel
import com.v2ray.ang.colitu.design.ColituRoundIcon
import com.v2ray.ang.colitu.design.ColituText
import com.v2ray.ang.colitu.design.ColituTv
import com.v2ray.ang.colitu.design.focusRing
import com.v2ray.ang.colitu.design.rowFocus
import com.v2ray.ang.colitu.l10n.ColituLoc
import com.v2ray.ang.colitu.l10n.ColituServerNames
import java.util.Locale
import kotlinx.coroutines.delay

/**
 * Use-case categories from the panel ("all" plus ai, streaming, gaming,
 * speed, privacy, torrent). The panel adds streaming/ai itself when a node's
 * service checks pass; older panels only sent services, so those still count.
 */
private val categories = listOf("all", "ai", "streaming", "gaming", "speed", "privacy", "torrent")

private enum class SortBy { Ping, Name, Load }

private fun ColituServer.inCategory(category: String): Boolean = when (category) {
    "all" -> true
    "streaming" -> "streaming" in categories || opensStreaming
    "ai" -> "ai" in categories || opensAi
    else -> category in categories
}

private fun fold(value: String) = value.lowercase()
    .replace('ı', 'i').replace('ğ', 'g').replace('ü', 'u')
    .replace('ş', 's').replace('ö', 'o').replace('ç', 'c')

private fun loadPercent(server: ColituServer): Int? = when (server.load) {
    "low" -> 25
    "medium" -> 55
    "high" -> 85
    else -> null
}

private fun categoryIcon(category: String): ImageVector = when (category) {
    "all" -> ColituIcons.Grid
    "ai" -> ColituIcons.Robot
    "streaming" -> ColituIcons.Film
    "gaming" -> ColituIcons.Gamepad
    "speed" -> ColituIcons.Bolt
    "privacy" -> ColituIcons.Shield
    "torrent" -> ColituIcons.Download
    "adblock" -> ColituIcons.EyeSlash
    else -> ColituIcons.Globe
}

// ── Metrics and motion ─────────────────────────────────────────────────────
// The same numbers as the iOS list (lib/pages/colitu/shell/locations_tab.dart); keep the two in step.

private val CardRadius = 24.dp
private val FieldRadius = 18.dp

/** Border of the selected or connected row: a soft violet line, no fill. */
private val SelectedBorder = Color(0x999F8CFF)

/** Border of the recommended card: the accent-on-dark violet, kept faint. */
private val RecommendedBorder = Color(0x4D9B8CFF)

private const val ExpandMs = 250
private const val BorderMs = 220
private const val StaggerStepMs = 35
private const val StaggerRows = 8

/** Rows composed this long after the tab opened (scrolled into view later) appear without the fade. */
private const val RevealWindowMs = 600L

private val EaseOutCubic = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)
private val EaseInCubic = CubicBezierEasing(0.32f, 0f, 0.67f, 0f)

private val NameStyle = TextStyle(
    fontFamily = ColituText.label.fontFamily,
    fontSize = 17.sp,
    fontWeight = FontWeight.SemiBold,
    letterSpacing = (-0.2).sp,
    color = ColituColors.text,
    lineHeight = 21.sp,
)
private val SubStyle = TextStyle(
    fontFamily = ColituText.label.fontFamily,
    fontSize = 14.sp,
    fontWeight = FontWeight.Normal,
    color = ColituColors.muted,
    lineHeight = 18.sp,
)
private val ConnectedStyle = SubStyle.copy(color = ColituColors.lilac, fontWeight = FontWeight.SemiBold)
private val KickerStyle = TextStyle(
    fontFamily = ColituText.label.fontFamily,
    fontSize = 12.sp,
    fontWeight = FontWeight.SemiBold,
    letterSpacing = 1.9.sp,
    color = ColituColors.muted,
    lineHeight = 14.5.sp,
)

/** True when the system animator duration scale is 0 ("Remove animations"): nothing moves. */
private val LocalStill = staticCompositionLocalOf { false }

@Composable
private fun rememberStill(): Boolean {
    val context = LocalContext.current
    return remember {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
}

/** Upper case that keeps the Turkish dotted capital İ. */
private fun upper(text: String): String =
    if (ColituLoc.language == "tr") text.uppercase(Locale.forLanguageTag("tr")) else text.uppercase()

/** Lazy list keys must be unique; a server id the panel repeats gets a suffix instead of a crash. */
private class Keys {
    private val seen = HashMap<String, Int>()
    fun of(base: String): String {
        val n = seen[base] ?: 0
        seen[base] = n + 1
        return if (n == 0) base else "$base#$n"
    }
}

/**
 * Server list: title, search, filter pills (All, AI, Streaming, Whitelist, Multihop: only
 * those the list has), one fixed "Auto-select (fastest)" card, favourites and recent servers
 * as small pills, then every server in ONE dark card with hairline rows: round flag, country
 * on one line, "● 56 ms" and the favourite star. A country with several cities opens its
 * cities inside the card. Recommended countries carry a small tag and come first. The list is
 * lazy: a long server list never composes all rows at once.
 */
@Composable
fun LocationsTab(c: ColituController, onOpenPlan: () -> Unit) {
    val loc = ColituLoc
    var query by rememberSaveable { mutableStateOf("") }
    var chosenFilter by rememberSaveable { mutableStateOf("all") }
    var chosenSort by rememberSaveable { mutableStateOf(SortBy.Ping) }
    // Simple mode: one list by ping, no categories, sort menu or multihop routes (the whitelist filter stays).
    val advanced = c.advancedMode
    val filter = when {
        advanced -> chosenFilter
        chosenFilter == FILTER_WHITELIST -> FILTER_WHITELIST
        else -> "all"
    }
    val sort = if (advanced) chosenSort else SortBy.Ping
    LaunchedEffect(Unit) { c.measurePings() }
    val q = fold(query.trim())
    // Cities of one country tie on the title, so they sort by city inside a group.
    val byName = compareBy<ColituServer> { c.titleOf(it) }.thenBy { ColituServerNames.city(it.city) }.thenBy { it.displayName }
    val order = when (sort) {
        SortBy.Ping -> compareBy<ColituServer> { c.pingOf(it) ?: Int.MAX_VALUE }.then(byName)
        SortBy.Load -> compareBy<ColituServer> { loadPercent(it) ?: Int.MAX_VALUE }.then(byName)
        SortBy.Name -> byName
    }
    // Unreachable with the VPN off (two failed rounds): left out, see ColituReachability.
    val hidden = c.hiddenServerIds
    val serverFilter = filter.takeIf { it != FILTER_WHITELIST && it != FILTER_MULTIHOP }
    val items = if (serverFilter == null) emptyList() else c.servers
        .filter { server ->
            server.id !in hidden && server.inCategory(serverFilter) && (q.isEmpty() || fold("${c.titleOf(server)} ${ColituServerNames.city(server.city)} ${server.displayName} ${server.city.orEmpty()} ${server.countryCode.orEmpty()}").contains(q))
        }
        .sortedWith(compareBy<ColituServer> { if (it.isAvailable) 0 else 1 }.then(order))
    // RU only: a "Whitelist" row per whitelist server (found by the search by country, city in any app
    // language and "whitelist" words; not hidden by local unreachability, they dial the relay).
    val allWhitelist = ColituWhitelistRow.rows(c.servers, c.lastClientCountry)
    // Owner rule (2026-12-21): the whitelist rows always lead the "All" list, not only under their filter.
    val whitelistRows = when {
        filter == FILTER_WHITELIST || filter == "all" -> if (q.isEmpty()) allWhitelist else allWhitelist.filter { ColituWhitelistRow.matches(it, query) }
        else -> emptyList()
    }
    // Multihop routes have no use-case categories: their own filter, and the search under "All".
    // The flag and name of the exit and the entry both count for the search.
    val routeItems = if (!advanced || !(filter == FILTER_MULTIHOP || (filter == "all" && q.isNotEmpty()))) emptyList() else c.routes
        .filter { route ->
            route.id !in hidden && (q.isEmpty() || fold("${route.displayName} ${routeName(route)} ${ColituServerNames.route(route.displayName)} ${route.route?.entry?.label.orEmpty()} ${route.route?.exit?.label.orEmpty()} ${route.route?.entry?.country.orEmpty()} ${route.route?.exit?.country.orEmpty()}").contains(q))
        }
        .sortedWith(order)
    // A search shows matches flat; otherwise a country with several servers becomes one accordion row.
    val grouped = groupByCountry(items, if (c.autoSelection || c.whitelistRowId != null) null else c.selectedServerId, flat = q.isNotEmpty())
    // Recommended countries (the panel's flag, or the automatic choice) carry a tag and come first.
    val autoId = c.recommendedServer?.id
    val recommendedOf: (LocationEntry) -> Boolean = { entry ->
        when (entry) {
            is LocationEntry.Single -> entry.server.recommended || entry.server.id == autoId
            is LocationEntry.Group -> entry.servers.any { it.recommended || it.id == autoId }
        }
    }
    val entries = if (q.isEmpty()) grouped.sortedBy { if (recommendedOf(it)) 0 else 1 } else grouped
    val pills = buildList {
        add("all")
        if (advanced) categories.drop(1).filter { it in PrimaryCategories }.forEach { if (it == filter || c.servers.any { s -> s.inCategory(it) }) add(it) }
        if (allWhitelist.isNotEmpty() || filter == FILTER_WHITELIST) add(FILTER_WHITELIST)
        if (advanced && (c.routes.isNotEmpty() || filter == FILTER_MULTIHOP)) add(FILTER_MULTIHOP)
        if (advanced) categories.drop(1).filterNot { it in PrimaryCategories }.forEach { if (it == filter || c.servers.any { s -> s.inCategory(it) }) add(it) }
    }
    val openedAt = remember { SystemClock.uptimeMillis() }
    val still = rememberStill()
    val quick = quickListsOf(c)

    val content: LazyListScope.() -> Unit = {
        item(key = "title", contentType = "title") {
            Column {
                // Long translations shrink instead of being cut off.
                BasicText(
                    loc["locations.title"],
                    Modifier.fillMaxWidth(),
                    style = ColituText.h1,
                    maxLines = 1,
                    softWrap = false,
                    autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = 30.sp),
                )
                Spacer(Modifier.height(16.dp))
            }
        }
        item(key = "search", contentType = "search") {
            ColituField(
                value = query,
                onChange = { query = it },
                label = null,
                hint = loc["locations.search"] + "…",
                accessibilityLabel = loc["locations.search"],
                prefix = ColituIcons.Search,
                fill = ColituColors.surface,
                radius = FieldRadius,
                verticalPadding = 14.dp,
                suffix = if (query.isEmpty()) null else ({
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).press({ query = "" }, radius = 20.dp),
                        contentAlignment = Alignment.Center,
                    ) { ColituIcon(ColituIcons.XCircleOutline, ColituColors.muted, 18.dp, description = loc["locations.clear"]) }
                }),
            )
        }
        if (pills.size > 1) item(key = "chips", contentType = "chips") {
            Column {
                Spacer(Modifier.height(12.dp))
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    pills.forEach { value ->
                        FilterChip(filterLabel(value), filterIcon(value), filter == value) { chosenFilter = value }
                        Spacer(Modifier.width(8.dp))
                    }
                }
            }
        }
        item(key = "auto", contentType = "auto") {
            Column {
                Spacer(Modifier.height(16.dp))
                AutoCard(c)
            }
        }
        // Favourites and recently used servers (this device only), while nothing is searched.
        if (q.isEmpty()) {
            if (quick.favorites.isNotEmpty()) item(key = "fav", contentType = "pills") {
                // A favourite stays when it is unreachable, dimmed.
                QuickPillRow(c, loc["quick.favorites"], quick.favorites, hidden)
            }
            if (quick.recent.isNotEmpty()) item(key = "recent", contentType = "pills") {
                QuickPillRow(c, loc["quick.recent"], quick.recent, emptySet())
            }
        }
        if (!c.planActive && (!PLAY_POLICY || ColituStore.playBilling)) item(key = "promo", contentType = "promo") {
            Column {
                Spacer(Modifier.height(18.dp))
                ColituPanel(padding = PaddingValues(14.dp), radius = GroupRadius, onClick = onOpenPlan) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ColituRoundIcon(ColituIcons.Globe, size = 40.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            CText(loc["locations.promo"], ColituText.label, maxLines = 2)
                            Spacer(Modifier.height(2.dp))
                            CText(loc["locations.promoSub"], ColituText.small, maxLines = 2)
                        }
                        Spacer(Modifier.width(10.dp))
                        ColituIcon(ColituIcons.ChevronRight, ColituColors.muted, 16.dp)
                    }
                }
            }
        }
        item(key = "sec-list", contentType = "section") {
            Column {
                Spacer(Modifier.height(22.dp))
                SectionHeader(
                    when (filter) {
                        FILTER_WHITELIST -> loc["transport.vless-ws"]
                        FILTER_MULTIHOP -> loc["multihop.section"]
                        else -> loc["locations.allServers"]
                    },
                ) {
                    if (advanced && filter != FILTER_WHITELIST) SortButton(sort) { chosenSort = it }
                }
                if (filter == FILTER_MULTIHOP) {
                    CText(loc["multihop.filterHint"], ColituText.small, Modifier.padding(start = 4.dp, end = 4.dp, bottom = 10.dp), maxLines = 2)
                }
            }
        }
        val total = whitelistRows.size + entries.size + routeItems.size
        when {
            c.servers.isEmpty() && c.routes.isEmpty() -> item(key = "empty", contentType = "empty") {
                EmptyText(if (c.planRequired) loc["plan.noneHint"] else loc["server.none"])
            }
            total == 0 -> item(key = "empty", contentType = "empty") {
                EmptyText(if (filter != "all" && q.isEmpty()) loc["cat.empty"] else loc["locations.empty"])
            }
            else -> {
                val keys = Keys()
                var row = 0
                whitelistRows.forEach { server ->
                    val index = row++
                    item(key = keys.of("wl-" + server.id), contentType = "whitelist") {
                        WhitelistRow(c, server, Modifier.rowReveal(index, openedAt).groupSegment(index == 0, index == total - 1))
                    }
                }
                entries.forEach { entry ->
                    val index = row++
                    val tagged = q.isEmpty() && recommendedOf(entry)
                    when (entry) {
                        is LocationEntry.Single -> item(key = keys.of("s-" + entry.server.id), contentType = "server") {
                            ServerRow(c, entry.server, tagged, Modifier.rowReveal(index, openedAt).groupSegment(index == 0, index == total - 1))
                        }
                        is LocationEntry.Group -> item(key = keys.of("g-" + entry.countryCode), contentType = "group") {
                            CountryRow(c, entry, tagged, Modifier.rowReveal(index, openedAt).groupSegment(index == 0, index == total - 1))
                        }
                    }
                }
                routeItems.forEach { route ->
                    val index = row++
                    item(key = keys.of("r-" + route.id), contentType = "route") {
                        RouteRow(c, route, Modifier.rowReveal(index, openedAt).groupSegment(index == 0, index == total - 1))
                    }
                }
            }
        }
    }

    CompositionLocalProvider(LocalStill provides still) {
        if (ColituTv.isTv) {
            // TV pages sit next to the side menu; no status bar or floating tab bar.
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    Modifier.widthIn(max = 900.dp).fillMaxSize(),
                    contentPadding = PaddingValues(start = 24.dp, top = 28.dp, end = 24.dp, bottom = 32.dp),
                    content = content,
                )
            }
        } else {
            val density = LocalDensity.current
            val topInset = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
            val bottomInset = with(density) { WindowInsets.navigationBars.getBottom(this).toDp() }
            // The bottom room keeps the floating navigation bar off the last row.
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, top = topInset + 8.dp, end = 20.dp, bottom = 116.dp + bottomInset),
                content = content,
            )
        }
    }
}

/** Filter pills that are not panel categories. */
private const val FILTER_WHITELIST = "whitelist"
private const val FILTER_MULTIHOP = "multihop"

/** Categories shown before Whitelist and Multihop; the rest follow them. */
private val PrimaryCategories = setOf("ai", "streaming")

private fun filterLabel(value: String): String = when (value) {
    "all" -> ColituLoc["locations.all"]
    FILTER_WHITELIST -> ColituLoc["transport.vless-ws"]
    FILTER_MULTIHOP -> ColituLoc["multihop.section"]
    else -> ColituLoc["cat.$value"]
}

private fun filterIcon(value: String): ImageVector = when (value) {
    FILTER_WHITELIST -> ColituIcons.ShieldCheck
    FILTER_MULTIHOP -> ColituIcons.Route
    else -> categoryIcon(value)
}

/** Favourites and recently used servers that are still in the list (a removed server never shows). */
internal class QuickLists(val favorites: List<ColituServer>, val recent: List<ColituServer>)

/** Simple mode has no multihop routes, so only nodes count there. Unreachable ones leave the recent list only. */
internal fun quickListsOf(c: ColituController): QuickLists {
    val pool = if (c.advancedMode) c.allServers else c.servers
    val hidden = c.hiddenServerIds
    val favorites = ColituQuickServers.resolve(ColituQuickServers.favoriteIds, pool)
    val recent = ColituQuickServers.recentWithoutFavorites(ColituQuickServers.resolve(ColituQuickServers.recentIds, pool), favorites)
        .filterNot { it.id in hidden }
    return QuickLists(favorites, recent)
}

// ── Motion helpers ─────────────────────────────────────────────────────────

/**
 * The first rows fade in one after another and lift 10 dp (35 ms apart, 250 ms each); later
 * rows share the last delay. Rows that only appear when scrolled to, and every row when the
 * system animations are off, show at once.
 */
@Composable
private fun Modifier.rowReveal(index: Int, openedAt: Long): Modifier {
    val still = LocalStill.current
    val animate = remember { !still && SystemClock.uptimeMillis() - openedAt < RevealWindowMs }
    if (!animate) return this
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(StaggerStepMs.toLong() * minOf(index, StaggerRows))
        progress.animateTo(1f, tween(250, easing = EaseOutCubic))
    }
    // Fade only: the rows are pieces of one card, a lift would break its edge.
    return graphicsLayer { alpha = progress.value }
}

/** Shrinks to 0.98 while pressed and springs back on release; a TV-focused card grows a little. */
@Composable
private fun Modifier.pressScale(interaction: MutableInteractionSource): Modifier {
    val still = LocalStill.current
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val target = when {
        pressed -> 0.98f
        focused && ColituTv.isTv -> 1.03f
        else -> 1f
    }
    val scale by animateFloatAsState(
        target,
        when {
            still -> snap()
            pressed -> tween(110, easing = EaseOutCubic)
            else -> spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow)
        },
        label = "press",
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** Tap target with the press scale and the TV focus ring. */
@Composable
private fun Modifier.press(onClick: (() -> Unit)?, radius: Dp = CardRadius, role: Role = Role.Button): Modifier {
    if (onClick == null) return this
    val interaction = remember { MutableInteractionSource() }
    return pressScale(interaction)
        .focusRing(interaction, radius)
        .clickable(interactionSource = interaction, indication = null, role = role, onClick = onClick)
}

/**
 * One piece of the single server card: rows are separate lazy items, so each draws its part of
 * the card (rounded only at the first and last row, the hairline edge on the sides, a hairline
 * under the row before it). Together they read as one dark card, like ColituGroup.
 */
private fun Modifier.groupSegment(first: Boolean, last: Boolean): Modifier {
    val r = GroupRadius
    val shape = RoundedCornerShape(
        topStart = if (first) r else 0.dp,
        topEnd = if (first) r else 0.dp,
        bottomStart = if (last) r else 0.dp,
        bottomEnd = if (last) r else 0.dp,
    )
    return this
        .clip(shape)
        .background(ColituColors.surface)
        .drawWithContent {
            drawContent()
            val stroke = 1.dp.toPx()
            val radius = r.toPx()
            // A rounded outline that runs past the open ends; the clip keeps only this row's part.
            val top = if (first) stroke / 2 else -radius * 2
            val bottom = if (last) size.height - stroke / 2 else size.height + radius * 2
            drawRoundRect(
                ColituColors.line,
                topLeft = Offset(stroke / 2, top),
                size = Size(size.width - stroke, bottom - top),
                cornerRadius = CornerRadius(radius - stroke / 2),
                style = Stroke(stroke),
            )
            if (!first) drawLine(ColituColors.line, Offset(DividerIndent.toPx(), stroke / 2), Offset(size.width, stroke / 2), stroke)
        }
}

/** Tap target for a row inside the card: a soft fill while pressed (no scale) and the TV focus ring. */
@Composable
private fun Modifier.rowPress(onClick: (() -> Unit)?): Modifier {
    if (onClick == null) return this
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    return this
        .then(if (pressed) Modifier.background(ColituColors.glass10) else Modifier)
        .rowFocus(interaction)
        .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
}

// ── Header controls ────────────────────────────────────────────────────────

@Composable
private fun EmptyText(text: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 30.dp), contentAlignment = Alignment.Center) {
        CText(text, ColituText.muted)
    }
}

/** Quiet small-caps section label with an optional control on the right. */
@Composable
private fun SectionHeader(title: String, trailing: (@Composable () -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 12.dp).heightIn(min = 28.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(upper(title), Modifier.weight(1f), style = KickerStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        trailing?.invoke()
    }
}

/**
 * The fixed "⚡ Auto-select" card above the list: the fastest server, picked automatically.
 * Its line says where that is now and how good the path is ("● Finland · 28 ms").
 */
@Composable
private fun AutoCard(c: ColituController) {
    val loc = ColituLoc
    val active = c.connectsAutomatically
    val pick = c.recommendedServer
    val ms = pick?.let { c.pingOf(it) }
    val line = listOfNotNull(loc["locations.fastest"], pick?.let { c.titleOf(it) }, ms?.let { "$it ${ColituLoc["unit.ms"]}" }).joinToString(" · ")
    val shape = RoundedCornerShape(GroupRadius)
    val still = LocalStill.current
    val edge by animateColorAsState(
        if (active) SelectedBorder else ColituColors.line,
        if (still) snap() else tween(BorderMs, easing = EaseOutCubic),
        label = "autoEdge",
    )
    Row(
        Modifier
            .semantics { selected = active }
            .press({ c.selectAuto() }, radius = GroupRadius)
            .fillMaxWidth()
            .clip(shape)
            .background(if (active) SelectedFill else ColituColors.surface)
            .border(if (active) 1.5.dp else 1.dp, edge, shape)
            .heightIn(min = 64.dp)
            .padding(start = 12.dp, top = 10.dp, end = 14.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ColituRoundIcon(ColituIcons.Bolt, size = 40.dp, accent = true)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            NameLine(loc["locations.auto"])
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(pingColor(ms) ?: ColituColors.dim))
                Spacer(Modifier.width(7.dp))
                BasicText(line, style = SubStyle.copy(fontSize = 13.sp, fontFeatureSettings = "tnum"), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(10.dp))
        ColituIcon(
            if (active) ColituIcons.Check else ColituIcons.ChevronRight,
            if (active) ColituColors.lilac else ColituColors.muted,
            16.dp,
        )
    }
}

/** A titled row of small server pills (favourites or recent) that scrolls sideways. */
@Composable
private fun QuickPillRow(c: ColituController, title: String, servers: List<ColituServer>, dimmedIds: Set<String>) {
    Column {
        Spacer(Modifier.height(18.dp))
        SectionHeader(title)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            servers.forEach { server ->
                androidx.compose.runtime.key(server.id) { 
                    val dimmed = server.id in dimmedIds
                    // Hidden from the list below, so its star is out of reach there: remove it here.
                    QuickPill(c, server, dimmed, onRemove = if (dimmed) ({ ColituQuickServers.toggleFavorite(server.id) }) else null)
                }
            }
        }
    }
}

/** "[flag] Варшава · 52 ms": one tap does what tapping the server in the list does. */
@Composable
private fun QuickPill(c: ColituController, server: ColituServer, dimmed: Boolean, onRemove: (() -> Unit)? = null) {
    val loc = ColituLoc
    val shape = RoundedCornerShape(50)
    val chosen = !c.autoSelection && c.selectedServerId == server.id && c.whitelistRowId == null
    val selectable = server.route != null || server.isAvailable
    val city = ColituServerNames.city(server.city)
    val label = when {
        server.route != null -> routeName(server)
        city.isNotBlank() -> city
        else -> c.titleOf(server)
    }
    val full = if (server.route == null && city.isNotBlank() && city != c.titleOf(server)) "${c.titleOf(server)}, $city" else label
    val ms = if (selectable) c.pingOf(server) else null
    Row(
        Modifier
            .semantics {
                contentDescription = loc.format("quick.pick", "server" to full)
                selected = chosen
            }
            .press(if (selectable) ({ c.selectServer(server) }) else null, radius = 20.dp)
            .alpha(if (selectable && !dimmed) 1f else 0.5f)
            .heightIn(min = 40.dp)
            .clip(shape)
            .background(if (chosen) SelectedFill else ColituColors.surface)
            .border(if (chosen) 1.5.dp else 1.dp, if (chosen) SelectedBorder else ColituColors.line, shape)
            .padding(start = 6.dp, top = 6.dp, end = 14.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (server.route != null) {
            ColituFlag(server.route.entry.country, 18.dp)
            Spacer(Modifier.width(2.dp))
            ColituFlag(server.route.exit.country, 18.dp)
        } else {
            ColituFlag(server.countryCode, 22.dp)
        }
        Spacer(Modifier.width(8.dp))
        BasicText(label, style = NameStyle.copy(fontSize = 14.sp, lineHeight = 18.sp), maxLines = 1)
        if (ms != null) {
            BasicText(" · ", style = SubStyle.copy(fontSize = 13.sp), maxLines = 1)
            BasicText("$ms ${ColituLoc["unit.ms"]}", style = SubStyle.copy(fontSize = 13.sp, color = pingColor(ms) ?: ColituColors.muted, fontFeatureSettings = "tnum"), maxLines = 1)
        }
        if (onRemove != null) {
            Spacer(Modifier.width(6.dp))
            Box(Modifier.size(28.dp).press(onRemove, radius = 14.dp), contentAlignment = Alignment.Center) {
                ColituIcon(ColituIcons.XMark, ColituColors.muted, 12.dp, description = loc["quick.remove"])
            }
        }
    }
}

/** Category filter: calm 44 dp chip with the field's 18 radius, violet outline when chosen. */
@Composable
private fun FilterChip(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(FieldRadius)
    val still = LocalStill.current
    val spec: AnimationSpec<Color> = if (still) snap() else tween(BorderMs, easing = EaseOutCubic)
    val bg by animateColorAsState(if (selected) Color(0x1F9F8CFF) else ColituColors.surface, spec, label = "chipBg")
    val edge by animateColorAsState(if (selected) SelectedBorder else ColituColors.line, spec, label = "chipEdge")
    Row(
        Modifier
            // Named and marked chosen for a screen reader, also when the strip cuts the chip off.
            .semantics {
                contentDescription = label
                this.selected = selected
            }
            .press(onClick, radius = FieldRadius)
            .height(44.dp)
            .clip(shape)
            .background(bg)
            .border(if (selected) 1.5.dp else 1.dp, edge, shape)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ColituIcon(icon, if (selected) ColituColors.lilac else ColituColors.muted, 18.dp)
        Spacer(Modifier.width(8.dp))
        CText(label, ColituText.label, size = 14.sp, weight = if (selected) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun SortButton(sort: SortBy, onChange: (SortBy) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .press({ open = !open }, radius = 14.dp)
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ColituIcon(ColituIcons.Sort, ColituColors.muted, 16.dp)
            Spacer(Modifier.width(6.dp))
            CText(ColituLoc["locations.sort.${sort.name.lowercase()}"], ColituText.small, color = ColituColors.text, size = 13.sp, maxLines = 1)
            Spacer(Modifier.width(4.dp))
            ColituIcon(ColituIcons.ChevronDown, ColituColors.muted, 12.dp)
        }
        if (open) {
            val offsetY = with(LocalDensity.current) { 40.dp.roundToPx() }
            Popup(
                alignment = Alignment.TopEnd,
                offset = androidx.compose.ui.unit.IntOffset(0, offsetY),
                onDismissRequest = { open = false },
                // Focusable so a TV remote can move into the menu and Back closes it.
                properties = PopupProperties(focusable = true),
            ) {
                Column(
                    Modifier
                        .width(IntrinsicSize.Max)
                        .widthIn(min = 170.dp)
                        .clip(RoundedCornerShape(FieldRadius))
                        .background(ColituColors.surface2)
                        .border(1.dp, ColituColors.lineStrong, RoundedCornerShape(FieldRadius))
                        .padding(vertical = 6.dp),
                ) {
                    SortBy.entries.forEach { option ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .press({ onChange(option); open = false }, radius = 12.dp)
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CText(
                                ColituLoc["locations.sort.${option.name.lowercase()}"],
                                ColituText.label,
                                Modifier.weight(1f),
                                size = 14.sp,
                                color = if (option == sort) ColituColors.lilac else ColituColors.text,
                            )
                            if (option == sort) ColituIcon(ColituIcons.Check, ColituColors.lilac, 16.dp)
                        }
                    }
                }
            }
        }
    }
}

// ── Rows ───────────────────────────────────────────────────────────────────

/** Flag size in the list: small enough that a country name never wraps. */
private val RowFlag = 28.dp
private val RowFlagGap = 12.dp
private val RowStart = 14.dp

/** Hairlines start at the text column, as in [com.v2ray.ang.colitu.design.ColituGroupDivider]. */
private val DividerIndent = RowStart + RowFlag + RowFlagGap

private val GroupRadius = ColituRadius.md

/** Fill of the chosen or connected row inside the card. */
private val SelectedFill = Color(0x1A9F8CFF)

/** One line: the country, never wrapped; long names shrink a little, then end in "…". */
@Composable
private fun NameLine(text: String, modifier: Modifier = Modifier, size: Float = 16f) {
    BasicText(
        text,
        modifier,
        style = NameStyle.copy(fontSize = size.sp, lineHeight = (size + 4).sp),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = (size - 3).sp, maxFontSize = size.sp),
    )
}

/** The common row: flag, name and one muted line, then [trailing] (ping, star). */
@Composable
private fun ListRow(
    modifier: Modifier,
    active: Boolean,
    enabled: Boolean,
    onClick: (() -> Unit)?,
    leading: @Composable () -> Unit,
    title: String,
    subtitle: String,
    connected: Boolean,
    badge: (@Composable () -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier
            .fillMaxWidth()
            .semantics { selected = active }
            .then(if (active) Modifier.background(SelectedFill) else Modifier)
            .rowPress(onClick)
            .alpha(if (enabled) 1f else 0.5f)
            .heightIn(min = 60.dp)
            .padding(start = RowStart, top = 8.dp, end = 2.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Spacer(Modifier.width(RowFlagGap))
        Column(Modifier.weight(1f)) {
            NameLine(title)
            if (connected || subtitle.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                SubLine(subtitle, connected, null)
            }
            // The badge gets its own short line, so neither the name nor the city line is ever cut.
            if (badge != null && !connected) {
                Spacer(Modifier.height(4.dp))
                badge()
            }
        }
        Spacer(Modifier.width(8.dp))
        trailing()
    }
}

/** The muted second line; "Connected" in violet goes first when it applies, the badge last (never cut). */
@Composable
private fun SubLine(text: String, connected: Boolean, badge: (@Composable () -> Unit)? = null) {
    val city = if (connected && badge != null) "" else text
    val shownBadge = if (connected) null else badge
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (connected) {
            BasicText(ColituLoc["server.connected"], style = ConnectedStyle, maxLines = 1)
            if (city.isNotEmpty()) BasicText(" · ", style = SubStyle, maxLines = 1)
        }
        if (city.isNotEmpty()) {
            // Weighted, so it is measured after the badge: the badge keeps its full width.
            BasicText(city, Modifier.weight(1f, fill = false), style = SubStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (shownBadge != null) {
            if (city.isNotEmpty() || connected) Spacer(Modifier.width(8.dp))
            shownBadge()
        }
    }
}

@Composable
private fun Offline() {
    CText(ColituLoc["server.offline"], ColituText.small, maxLines = 1)
}

/** A country with one server. */
@Composable
private fun ServerRow(c: ColituController, server: ColituServer, recommended: Boolean, modifier: Modifier) {
    val loc = ColituLoc
    val selected = c.isNormalSelection(server.id)
    val connected = c.connected && c.connectedServerId == server.id && !(c.transport in ColituWhitelistRow.PROTOCOLS && c.whitelistRowId == server.id)
    val selectable = server.isAvailable
    // Panel names (Turkish) in the app language; recomposes on a language switch.
    val country = server.countryCode?.let { loc.countryName(it) }?.takeIf { it.isNotBlank() }
        ?: ColituServerNames.displayName(server.displayName, countryCode = server.countryCode)
    val city = ColituServerNames.city(server.city)
    val subtitle = if (city.isNotEmpty() && !city.equals(country, ignoreCase = true)) city else ""
    ListRow(
        modifier,
        active = selected || connected,
        enabled = selectable,
        onClick = if (selectable) ({ c.selectServer(server) }) else null,
        leading = { ColituFlag(server.countryCode, RowFlag) },
        title = country,
        subtitle = subtitle,
        connected = connected,
        badge = if (recommended) ({ RecommendedBadge() }) else badgeFor(server),
    ) {
        if (selectable) Ping(c.pingOf(server), unreachable(c, server)) else Offline()
        FavoriteButton(server.id)
    }
}

/** The virtual "Whitelist" row (RU): the node's own flag and no ping; picking it connects with vless-ws only. */
@Composable
private fun WhitelistRow(c: ColituController, server: ColituServer, modifier: Modifier) {
    val loc = ColituLoc
    val selected = !c.autoSelection && c.whitelistRowId == server.id
    val connected = c.connected && c.connectedServerId == server.id && c.transport in ColituWhitelistRow.PROTOCOLS && c.whitelistRowId == server.id
    var info by remember { mutableStateOf(false) }
    if (info) WhitelistInfoSheet { info = false }
    // Several servers each get a row: the country and city tell them apart.
    val country = server.countryCode?.let { loc.countryName(it) }?.takeIf { it.isNotBlank() }
        ?: ColituServerNames.displayName(server.displayName, countryCode = server.countryCode)
    val city = ColituServerNames.city(server.city)
    val where = if (city.isNotEmpty() && !city.equals(country, ignoreCase = true)) "$country, $city" else country
    ListRow(
        modifier,
        active = selected || connected,
        enabled = true,
        onClick = { c.selectWhitelistRow(server) },
        leading = { ColituFlag(server.countryCode, RowFlag) },
        title = loc["transport.vless-ws"],
        subtitle = where,
        connected = connected,
    ) {
        WhitelistInfoButton { info = true }
    }
}

/**
 * A country with several servers: the row (flag, country, how many locations, best ping, a
 * thin chevron) opens and closes the city rows under it, inside the same card. Both the row
 * and the cities are ordinary focusable targets, so a TV remote opens it with OK and walks
 * into the cities with Down.
 */
@Composable
private fun CountryRow(c: ColituController, group: LocationEntry.Group, recommended: Boolean, modifier: Modifier) {
    val loc = ColituLoc
    val still = LocalStill.current
    var expanded by rememberSaveable { mutableStateOf(group.expandedByDefault) }
    val name = loc.countryName(group.countryCode).takeIf { it.isNotBlank() }
        ?: ColituServerNames.displayName(group.servers.first().displayName, countryCode = group.countryCode)
    val hasSelected = group.servers.any { c.isNormalSelection(it.id) }
    val hasConnected = c.connected && group.servers.any { it.id == c.connectedServerId }
    val best = bestPing(group.servers) { c.pingOf(it) }
    val anyOnline = group.servers.any { it.isAvailable }
    val turn by animateFloatAsState(
        if (expanded) 180f else 0f,
        if (still) snap() else tween(ExpandMs, easing = EaseOutCubic),
        label = "chevron",
    )
    Column(modifier.fillMaxWidth()) {
        ListRow(
            Modifier,
            // Open, the chosen city carries the fill instead of the country.
            active = !expanded && (hasSelected || hasConnected),
            enabled = anyOnline,
            onClick = { expanded = !expanded },
            leading = { ColituFlag(group.countryCode, RowFlag) },
            title = name,
            subtitle = loc.count("locationCount", group.servers.size),
            connected = !expanded && hasConnected,
            badge = if (recommended) ({ RecommendedBadge() }) else null,
        ) {
            if (anyOnline) Ping(best, group.servers.filter { it.isAvailable }.all { unreachable(c, it) }) else Offline()
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                ColituIcon(ColituIcons.ChevronDown, ColituColors.muted, 16.dp, Modifier.graphicsLayer { rotationZ = turn })
            }
        }
        AnimatedVisibility(
            visible = expanded,
            enter = if (still) EnterTransition.None
            else expandVertically(tween(ExpandMs, easing = EaseOutCubic), expandFrom = Alignment.Top) + fadeIn(tween(ExpandMs, easing = EaseOutCubic)),
            exit = if (still) ExitTransition.None
            else shrinkVertically(tween(ExpandMs, easing = EaseInCubic), shrinkTowards = Alignment.Top) + fadeOut(tween(ExpandMs, easing = EaseInCubic)),
        ) {
            Column(Modifier.fillMaxWidth()) {
                group.servers.forEach { server ->
                    androidx.compose.runtime.key(server.id) {
                        Box(Modifier.padding(start = DividerIndent).fillMaxWidth().height(1.dp).background(ColituColors.line))
                        CityRow(c, server)
                    }
                }
            }
        }
    }
}

/**
 * One city inside an open country: city, up to three small service tags (only those that
 * fit), ping, a check when it is the chosen one, and the star. Tapping selects it.
 */
@Composable
private fun CityRow(c: ColituController, server: ColituServer) {
    val loc = ColituLoc
    val still = LocalStill.current
    val selected = c.isNormalSelection(server.id)
    val connected = c.connected && c.connectedServerId == server.id
    val active = selected || connected
    val selectable = server.isAvailable
    val label = ColituServerNames.city(server.city)
        .ifEmpty { ColituServerNames.displayName(server.displayName, countryCode = server.countryCode) }
    val tags = tagsOf(server)
    val checkAlpha by animateFloatAsState(
        if (active) 1f else 0f,
        if (still) snap() else tween(BorderMs, easing = EaseOutCubic),
        label = "cityCheck",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .semantics { this.selected = active }
            .then(if (active) Modifier.background(SelectedFill) else Modifier)
            .rowPress(if (selectable) ({ c.selectServer(server) }) else null)
            .alpha(if (selectable) 1f else 0.5f)
            .heightIn(min = 54.dp)
            .padding(start = DividerIndent, top = 6.dp, end = 2.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                NameLine(label, Modifier.weight(1f, fill = false), size = 15f)
                if (connected) {
                    Spacer(Modifier.width(8.dp))
                    BasicText(loc["server.connected"], style = ConnectedStyle.copy(fontSize = 12.5.sp), maxLines = 1)
                } else if (server.recommended) {
                    Spacer(Modifier.width(8.dp))
                    RecommendedBadge()
                }
            }
            if (tags.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                TagLine(tags)
            }
        }
        Spacer(Modifier.width(8.dp))
        if (selectable) Ping(c.pingOf(server), unreachable(c, server)) else Offline()
        Spacer(Modifier.width(6.dp))
        Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            if (checkAlpha > 0f) ColituIcon(ColituIcons.Check, ColituColors.lilac, 17.dp, Modifier.alpha(checkAlpha))
        }
        FavoriteButton(server.id)
    }
}

/**
 * A multihop route: the entry and exit flags, "Россия → Швейцария" in the app language and the
 * ping to the entry (an estimate: the exit adds a hop).
 */
@Composable
private fun RouteRow(c: ColituController, route: ColituServer, modifier: Modifier) {
    val ends = route.route ?: return
    val selected = !c.autoSelection && c.selectedServerId == route.id
    val connected = c.connected && c.connectedServerId == route.id
    ListRow(
        modifier,
        active = selected || connected,
        enabled = true,
        onClick = { c.selectServer(route) },
        leading = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ColituFlag(ends.entry.country, RouteFlag)
                Spacer(Modifier.width(2.dp))
                ColituFlag(ends.exit.country, RouteFlag)
            }
        },
        title = routeName(route),
        subtitle = ColituLoc["multihop.ping.short"],
        connected = connected,
    ) {
        Ping(c.pingOf(route), unreachable(c, route))
        FavoriteButton(route.id)
    }
}

/** Flag size of the two ends of a route row. */
private val RouteFlag = 20.dp

/** Muted circled "i" on the Whitelist row: opens the explainer; 48 dp target, the tap never reaches the row. */
@Composable
private fun WhitelistInfoButton(onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).press(onClick, radius = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        ColituIcon(ColituIcons.Info, ColituColors.muted, 20.dp, description = ColituLoc["whitelist.info.title"])
    }
}

/** "What is the whitelist?": a short in-app sheet at the bottom (no link: the site does not open under a whitelist). */
@Composable
internal fun WhitelistInfoSheet(onClose: () -> Unit) {
    val loc = ColituLoc
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxSize().pressable(onClose, scale = 1f, focusRing = false), contentAlignment = Alignment.BottomCenter) {
            ColituPanel(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp).pressable(null),
                padding = PaddingValues(start = 20.dp, top = 22.dp, end = 20.dp, bottom = 20.dp),
                radius = ColituRadius.lg,
            ) {
                Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                    CText(loc["whitelist.info.title"], ColituText.h2, maxLines = 3)
                    Spacer(Modifier.height(10.dp))
                    CText(loc["whitelist.info.lead"], ColituText.muted)
                    Spacer(Modifier.height(16.dp))
                    WhitelistInfoRow(ColituIcons.Antenna, loc["whitelist.info.when"])
                    Spacer(Modifier.height(14.dp))
                    WhitelistInfoRow(ColituIcons.Route, loc["whitelist.info.how"])
                    Spacer(Modifier.height(14.dp))
                    WhitelistInfoRow(ColituIcons.Clock, loc["whitelist.info.note"])
                    Spacer(Modifier.height(20.dp))
                    ColituButton(loc["whitelist.info.ok"], onClose)
                }
            }
        }
    }
}

/** An icon and a sentence whose lead-in ("When:") is bold. */
@Composable
private fun WhitelistInfoRow(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    val cut = text.indexOf(':')
    val styled = androidx.compose.ui.text.buildAnnotatedString {
        if (cut > 0) {
            pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, color = ColituColors.text))
            append(text.substring(0, cut + 1))
            pop()
            append(text.substring(cut + 1))
        } else append(text)
    }
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) { ColituIcon(icon, ColituColors.violet, 20.dp) }
        Spacer(Modifier.width(10.dp))
        BasicText(styled, Modifier.weight(1f).padding(top = 4.dp), style = ColituText.muted)
    }
}

/**
 * A ping was tried with the VPN off and failed while the network worked (no entry at all
 * means not measured yet; with the VPN on, or when the network failed, the row shows "—").
 */
private fun unreachable(c: ColituController, server: ColituServer): Boolean = c.pingFailed(server)

/**
 * Star on every server row: adds or removes a favourite (stored on this device).
 * 48 dp target; a screen reader says "Add to favourites" or "Remove from favourites".
 */
@Composable
private fun FavoriteButton(id: String) {
    val favorite = ColituQuickServers.isFavorite(id)
    val label = ColituLoc[if (favorite) "quick.removeFavorite" else "quick.addFavorite"]
    Box(
        Modifier
            .padding(start = 4.dp)
            .size(48.dp)
            .clip(CircleShape)
            .press({ ColituQuickServers.toggleFavorite(id) }, radius = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        ColituIcon(
            if (favorite) ColituIcons.Star else ColituIcons.StarOutline,
            if (favorite) ColituColors.warning else ColituColors.muted,
            20.dp,
            description = label,
        )
    }
}

/**
 * The one small badge a row may carry: the panel's "Önerilen", else ad-free YouTube, else the
 * ad blocker when the node has it.
 */
private fun badgeFor(server: ColituServer): (@Composable () -> Unit)? = when {
    server.recommended -> ({ RecommendedBadge() })
    "youtube_adfree" in server.services -> ({ MiniBadge { ServiceMark("youtube_adfree", 12.dp) } })
    server.hostsAdBlockDns -> ({ MiniBadge { ColituIcon(ColituIcons.EyeSlash, ColituColors.muted, 12.dp) } })
    else -> null
}

/** Small text pill for the panel's recommended servers ("Önerilen"). */
@Composable
private fun RecommendedBadge() {
    Box(
        Modifier
            .clip(CircleShape)
            .background(ColituColors.surface2)
            .border(1.dp, RecommendedBorder, CircleShape)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(ColituLoc["server.recommendedBadge"], style = SubStyle.copy(fontSize = 11.sp, lineHeight = 14.sp), maxLines = 1)
    }
}

/** Icon-only round badge so the country name keeps its room. */
@Composable
private fun MiniBadge(mark: @Composable () -> Unit) {
    Box(
        Modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(ColituColors.surface2)
            .border(1.dp, ColituColors.line, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(12.dp), contentAlignment = Alignment.Center) { mark() }
    }
}

// ── Tags ───────────────────────────────────────────────────────────────────

private data class Tag(val label: String, val service: String? = null, val category: String? = null)

/** Services the panel verified on this node first, then the use cases they do not already cover. */
private fun tagsOf(server: ColituServer): List<Tag> {
    val out = mutableListOf<Tag>()
    val serviceTags = ColituServer.SERVICE_NAMES.filterKeys { it in server.services }.map { (key, name) ->
        Tag(if (key == "youtube_adfree") ColituLoc["service.youtube_adfree"] else name, service = key)
    }
    // Ad-free YouTube and the ad-block DNS come first, so they are the ones that fit.
    out += serviceTags.filter { it.service == "youtube_adfree" }
    if (server.hostsAdBlockDns) out += Tag(ColituLoc["cat.adblock"], category = "adblock")
    out += serviceTags.filter { it.service != "youtube_adfree" }
    val hasAi = server.services.any { it in ColituServer.REQUIRED_AI_SERVICES }
    val hasStreaming = server.services.any { it in ColituServer.STREAMING_SERVICES }
    categories.drop(1).forEach { category ->
        if (category !in server.categories) return@forEach
        if (category == "ai" && hasAi) return@forEach
        if (category == "streaming" && hasStreaming) return@forEach
        out += Tag(ColituLoc["cat.$category"], category = category)
    }
    return out
}

private val TagStyle = TextStyle(
    fontFamily = ColituText.label.fontFamily,
    fontSize = 12.sp,
    lineHeight = 14.5.sp,
    fontWeight = FontWeight.Medium,
    color = ColituColors.muted,
)
private val TagIcon = 13.dp
private val TagIconGap = 5.dp
private val TagSpacing = 12.dp

/** Tags an open city row may show; the rest stay hidden. */
private const val MaxTags = 3

/** Slack per tag so rounding never squeezes a label into an ellipsis. */
private val TagSlack = 6.dp

/** One quiet line of at most three tags, as many as fit whole; no "+N", nothing cut. */
@Composable
private fun TagLine(tags: List<Tag>) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val max = with(density) { maxWidth.toPx() }
        val fixed = with(density) { (TagSlack + TagIcon + TagIconGap).toPx() }
        val spacing = with(density) { TagSpacing.toPx() }
        var used = 0f
        var count = 0
        for (i in tags.indices) {
            if (i >= MaxTags) break
            val width = fixed + measurer.measure(tags[i].label, TagStyle).size.width
            val next = used + (if (i == 0) 0f else spacing) + width
            if (next > max && i > 0) break
            used = next
            count = i + 1
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            for (i in 0 until count) {
                if (i > 0) Spacer(Modifier.width(TagSpacing))
                // A single tag wider than the row ellipsizes; several always fit whole (measured above).
                TagView(tags[i], if (count == 1) Modifier.weight(1f, fill = false) else Modifier)
            }
        }
    }
}

@Composable
private fun TagView(tag: Tag, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(TagIcon), contentAlignment = Alignment.Center) {
            if (tag.service != null) ServiceMark(tag.service, TagIcon)
            else ColituIcon(categoryIcon(tag.category.orEmpty()), ColituColors.muted, TagIcon - 1.dp)
        }
        Spacer(Modifier.width(TagIconGap))
        BasicText(tag.label, style = TagStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ── Ping ───────────────────────────────────────────────────────────────────

/** "● 56 ms": a green, amber or red dot and the number, in calm tones; a new value cross-fades in. */
@Composable
private fun Ping(ms: Int?, unreachable: Boolean = false) {
    val still = LocalStill.current
    if (ms == null && unreachable) {
        // A failed ping says so in words, not only with a grey dot.
        BasicText(ColituLoc["server.unreachable"], style = PingTextStyle, maxLines = 1)
        return
    }
    AnimatedContent(
        targetState = ms,
        transitionSpec = {
            if (still) EnterTransition.None togetherWith ExitTransition.None
            else fadeIn(tween(220)) togetherWith fadeOut(tween(220))
        },
        contentAlignment = Alignment.CenterEnd,
        label = "ping",
    ) { value -> PingView(value) }
}

private val PingTextStyle = TextStyle(
    fontFamily = ColituText.label.fontFamily,
    fontSize = 13.sp,
    lineHeight = 17.sp,
    fontWeight = FontWeight.Medium,
    color = ColituColors.muted,
    fontFeatureSettings = "tnum",
)

@Composable
private fun PingView(ms: Int?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(pingColor(ms)?.copy(alpha = 0.9f) ?: ColituColors.lineStrong))
        Spacer(Modifier.width(6.dp))
        BasicText(if (ms == null) "—" else "$ms ${ColituLoc["unit.ms"]}", style = PingTextStyle, maxLines = 1)
    }
}

// ── Service marks ──────────────────────────────────────────────────────────

/** Small marks for the services a node opens, drawn here rather than shipped as logo files. */
@Composable
private fun ServiceMark(service: String, size: Dp) {
    when (service) {
        "netflix" -> BasicText(
            "N",
            style = TextStyle(fontSize = (size.value * 1.05f).sp, fontWeight = FontWeight.Black, color = Color(0xFFE50914), fontFamily = ColituText.label.fontFamily),
        )
        "claude" -> BasicText(
            "A\\",
            style = TextStyle(fontSize = (size.value * 0.92f).sp, fontWeight = FontWeight.ExtraBold, color = ColituColors.text, letterSpacing = (-1).sp, fontFamily = ColituText.label.fontFamily),
        )
        "gemini" -> Canvas(Modifier.size(size)) {
            val w = this.size.width
            val c = w / 2
            val path = Path().apply {
                moveTo(c, 0f)
                quadraticTo(c, c, w, c)
                quadraticTo(c, c, c, w)
                quadraticTo(c, c, 0f, c)
                quadraticTo(c, c, c, 0f)
                close()
            }
            drawPath(path, Brush.linearGradient(listOf(Color(0xFF4796E3), Color(0xFF9177C7)), start = Offset(0f, w), end = Offset(w, 0f)))
        }
        "youtube_premium", "youtube_adfree" -> Canvas(Modifier.size(size)) {
            val w = this.size.width
            drawRoundRect(Color(0xFFFF0033), topLeft = Offset(0f, w * 0.18f), size = Size(w, w * 0.64f), cornerRadius = CornerRadius(w * 0.18f))
            val play = Path().apply {
                moveTo(w * 0.40f, w * 0.34f)
                lineTo(w * 0.66f, w * 0.5f)
                lineTo(w * 0.40f, w * 0.66f)
                close()
            }
            drawPath(play, Color.White)
        }
        "chatgpt" -> Canvas(Modifier.size(size)) {
            val w = this.size.width
            val stroke = Stroke(width = w * 0.09f)
            for (i in 0 until 6) {
                rotate(i * 60f, pivot = Offset(w / 2, w / 2)) {
                    drawRoundRect(
                        ColituColors.text,
                        topLeft = Offset(w / 2 - w * 0.15f, w / 2 - w * 0.16f - w * 0.28f),
                        size = Size(w * 0.30f, w * 0.56f),
                        cornerRadius = CornerRadius(w * 0.15f),
                        style = stroke,
                    )
                }
            }
        }
        else -> ColituIcon(ColituIcons.SealCheck, ColituColors.text, size)
    }
}
