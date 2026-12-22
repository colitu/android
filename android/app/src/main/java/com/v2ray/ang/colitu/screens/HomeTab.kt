package com.v2ray.ang.colitu.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.IntrinsicSize
import com.v2ray.ang.colitu.design.colituGlow
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import com.v2ray.ang.colitu.data.ColituQuickServers
import com.v2ray.ang.colitu.data.ColituServer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.colitu.api.ColituClock
import com.v2ray.ang.colitu.app.ColituController
import com.v2ray.ang.colitu.app.ConnectPhase
import com.v2ray.ang.colitu.app.VpnStatus
import com.v2ray.ang.colitu.app.isFreePlan
import com.v2ray.ang.colitu.app.planLeftOf
import com.v2ray.ang.colitu.app.planNameOf
import com.v2ray.ang.colitu.app.safeCall
import com.v2ray.ang.colitu.data.ColituInviteCard
import com.v2ray.ang.colitu.data.ColituMultihop
import com.v2ray.ang.colitu.data.ColituRotation
import com.v2ray.ang.colitu.data.ColituReferral
import com.v2ray.ang.colitu.data.ColituRotationStatus
import com.v2ray.ang.colitu.data.ColituUpsell
import com.v2ray.ang.colitu.design.BadgeTone
import com.v2ray.ang.colitu.design.CText
import com.v2ray.ang.colitu.design.ColituBadge
import com.v2ray.ang.colitu.design.ColituButton
import com.v2ray.ang.colitu.design.ColituButtonKind
import com.v2ray.ang.colitu.design.ColituColors
import com.v2ray.ang.colitu.design.ColituFlag
import com.v2ray.ang.colitu.design.ColituIcon
import com.v2ray.ang.colitu.design.ColituIcons
import com.v2ray.ang.colitu.design.ColituLinkButton
import com.v2ray.ang.colitu.design.ColituNotice
import com.v2ray.ang.colitu.design.ColituPanel
import com.v2ray.ang.colitu.design.ColituPowerButton
import com.v2ray.ang.colitu.design.ColituProgress
import com.v2ray.ang.colitu.design.ColituPulseDot
import com.v2ray.ang.colitu.design.ColituRadius
import com.v2ray.ang.colitu.design.ColituRoundIcon
import com.v2ray.ang.colitu.design.ColituSpinner
import com.v2ray.ang.colitu.design.ColituText
import com.v2ray.ang.colitu.design.ColituTv
import com.v2ray.ang.colitu.design.PowerState
import com.v2ray.ang.colitu.design.pressable
import com.v2ray.ang.colitu.design.reveal
import com.v2ray.ang.colitu.l10n.ColituLoc
import com.v2ray.ang.colitu.l10n.ColituServerNames
import com.v2ray.ang.colitu.repository.ColituReferralRepository
import kotlinx.coroutines.delay
import java.time.Duration

/**
 * Connection screen, kept to one screen above the tab bar like on iOS: the
 * particle power button (its state says connected or not), live speed
 * tiles, the location card and a one-row plan card.
 */
@Composable
fun HomeTab(
    c: ColituController,
    onToggle: () -> Unit,
    onChangeLocation: () -> Unit,
    onOpenPlan: () -> Unit,
    onOpenPrivacy: () -> Unit = {},
    onOpenSplit: () -> Unit = {},
    onOpenAdvanced: () -> Unit = {},
    onOpenReferral: () -> Unit = {},
    onOpenPassport: () -> Unit = {},
) {
    val loc = ColituLoc
    val advanced = c.advancedMode
    // The invite card appears only on installs that have connected at least once.
    LaunchedEffect(c.connected) { if (c.connected) ColituInviteCard.markEligible() }
    if (c.loading && c.servers.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ColituSpinner() }
        return
    }
    val on = c.connected
    val connecting = c.status == VpnStatus.Connecting
    val disconnecting = c.status == VpnStatus.Disconnecting
    val planRequired = c.planRequired && !on

    val hint = when {
        on -> loc["home.tapOff"]
        connecting -> phaseText(c.phase)
        disconnecting -> loc["status.disconnecting"]
        planRequired -> loc["home.sub.noplan"]
        else -> loc["home.tap"]
    }

    c.devicePause?.let { pause ->
        // Paused over the device limit: nothing to connect until this device
        // is made the active one (or the plan allows more).
        ShellScroll {
            Spacer(Modifier.height(8.dp))
            PausedDevicePanel(c, pause, onOpenPlan)
            Spacer(Modifier.height(12.dp))
            PlanRow(c, onOpenPlan, Modifier)
        }
        return
    }

    if (ColituTv.isTv) {
        TvHome(c, on, connecting, disconnecting, if (on) loc["tv.pressOff"] else if (hint == loc["home.tap"]) loc["tv.press"] else hint, onToggle, onChangeLocation, onOpenPlan, onOpenPrivacy, onOpenAdvanced)
        return
    }

    // Small phones get a smaller button so the whole page still fits.
    val powerSize = if (LocalConfiguration.current.screenHeightDp < 700) 240.dp else 280.dp

    // A paid plan needs no card on Home: a small badge at the top opens the plan.
    // Free, expired and missing plans keep the card (it carries the upgrade), and so
    // does a plan with a traffic limit (the card is where the used amount shows).
    val planCard = !(c.planActive && !isFreePlan(c.user)) || (c.user?.trafficLimitBytes ?: 0L) > 0L

    ShellScroll {
        if (planCard) {
            Spacer(Modifier.height(4.dp))
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { PlanBadge(c, onOpenPlan) }
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            ColituPowerButton(
                state = when {
                    on -> PowerState.On
                    c.busy -> PowerState.Busy
                    else -> PowerState.Off
                },
                onClick = if (disconnecting) null else onToggle,
                size = powerSize,
                description = if (on) loc["home.disconnect"] else loc["home.connect"],
                content = if (on) ({ SessionClock(c.connectedSeconds) }) else null,
            )
        }
        AnimatedContent(
            targetState = hint,
            transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
            label = "hint",
            modifier = Modifier.fillMaxWidth(),
        ) { text ->
            CText(
                text,
                ColituText.muted,
                Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                color = if (connecting) ColituColors.lilac else ColituColors.muted,
                align = TextAlign.Center,
                maxLines = 2,
            )
        }
        if (advanced) {
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                ProtocolChip(c, on)
            }
        }
        if (!advanced && c.advancedSettingsOn) {
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                ColituLinkButton(loc["mode.advancedSettingsOn"], onOpenAdvanced, icon = ColituIcons.Info)
            }
        }
        if (advanced && c.splitTunnel.active) {
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                SplitTunnelChip(c.splitTunnel, onOpenSplit)
            }
        }
        c.trialEndBanner?.let { outlook ->
            Spacer(Modifier.height(12.dp))
            val entitlement = c.user?.entitlementStatus ?: c.planStatus
            TrialEndBanner(
                outlook,
                onDismiss = { c.dismissTrialBanner() },
                onOpenPlan = onOpenPlan,
                trial = entitlement.equals("trialing", true) || entitlement.equals("trial_active", true),
            )
        }
        ColituNoticeSlot()
        SpeedLine(c)
        Spacer(Modifier.height(4.dp))
        c.error?.let {
            Spacer(Modifier.height(12.dp))
            ColituNotice(it)
            if (c.offerFastest) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    ColituLinkButton(loc["home.tryFastest"], { c.tryFastest() }, icon = ColituIcons.Bolt)
                }
            }
        }
        if (c.offline) {
            Spacer(Modifier.height(12.dp))
            ColituNotice(loc["home.offline"], error = false)
        }
        Spacer(Modifier.height(12.dp))
        LocationCard(c, onChangeLocation, Modifier.reveal(120), quickPicks = true)
        if (planCard) {
            Spacer(Modifier.height(12.dp))
            PlanRow(c, onOpenPlan, Modifier.reveal(160))
        }
        Spacer(Modifier.height(12.dp))
        QuickSettingsCard(c, onOpenSplit, Modifier.reveal(170))
        Spacer(Modifier.height(12.dp))
        if (com.v2ray.ang.colitu.data.ColituPassport.enabled) PassportCard(onOpenPassport, c.planActive, Modifier.reveal(180), onClose = { leavePassport() })
        InviteCard(c, onOpenReferral)
        if (!advanced) {
            Spacer(Modifier.height(10.dp))
            AdvancedModeButton(c, Modifier.fillMaxWidth())
        }
    }
}

/**
 * Compact invite card under the plan row: Telegram, WhatsApp and the system
 * share sheet in one tap. Shown after the first successful connection, hidden
 * for 14 days once closed, and never when the invite call failed, invites are
 * off, the link is not https colitu.com, or the device is paused.
 */
@Composable
private fun InviteCard(c: ColituController, onOpenReferral: () -> Unit) {
    val loc = ColituLoc
    val context = LocalContext.current
    var dismissed by remember { mutableStateOf(false) }
    val show = ColituInviteCard.visible() && !dismissed && c.devicePause == null && c.user != null
    var referral by remember { mutableStateOf<ColituReferral?>(null) }
    LaunchedEffect(show) {
        if (show && referral == null) {
            safeCall { ColituReferralRepository.cachedOrFetch() }.onSuccess { referral = it }
        }
    }
    val data = referral?.takeIf { it.linkUsable } ?: return
    if (!show) return
    Spacer(Modifier.height(12.dp))
    ColituPanel(
        Modifier.reveal(200),
        padding = PaddingValues(start = 14.dp, top = 10.dp, end = 4.dp, bottom = 10.dp),
        radius = ColituRadius.md,
        onClick = onOpenReferral,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            QuietIcon(ColituIcons.Gift, 36.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                CText(loc["referral.title"], ColituText.label, maxLines = 2)
                Spacer(Modifier.height(2.dp))
                CText(inviteRewardText(data), ColituText.small, maxLines = 2)
            }
            Spacer(Modifier.width(8.dp))
            // One share button: the system sheet lists Telegram, WhatsApp and the rest.
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .pressable({ shareReferralSystem(context, data) }, focusRadius = 22.dp)
                    .background(ColituColors.surface2)
                    .border(1.dp, ColituColors.lineStrong, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                ColituIcon(ColituIcons.Send, ColituColors.lilac, 18.dp, description = loc["referral.share"])
            }
            Box(
                Modifier.size(40.dp).clip(CircleShape).pressable({
                    ColituInviteCard.dismiss()
                    dismissed = true
                }),
                contentAlignment = Alignment.Center,
            ) {
                ColituIcon(ColituIcons.XMark, ColituColors.dim, 16.dp, description = loc["referral.close"])
            }
        }
    }
}

/** Quiet round icon for secondary cards: grey well, muted glyph (the lavender disc is for primary items). */
@Composable
private fun QuietIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, size: androidx.compose.ui.unit.Dp) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(ColituColors.surface2)
            .border(1.dp, ColituColors.line, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        ColituIcon(icon, ColituColors.muted, size * 0.46f)
    }
}

/** Small "★ Special" pill at the top of Home for a paid plan; opens plan management. */
@Composable
private fun PlanBadge(c: ColituController, onOpenPlan: () -> Unit) {
    val loc = ColituLoc
    val name = planNameOf(c.user, c.subscription)
    val short = name.removePrefix("Colitu").trim().ifEmpty { name }
    val shape = RoundedCornerShape(50)
    Row(
        Modifier
            .semantics { contentDescription = "$name. ${loc["plan.manage"]}" }
            .pressable(onOpenPlan, focusRadius = 18.dp)
            .heightIn(min = 34.dp)
            .clip(shape)
            .background(Color(0x1A9F8CFF))
            .border(1.dp, Color(0x4D9F8CFF), shape)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.clearAndSetSemantics {}, verticalAlignment = Alignment.CenterVertically) {
            ColituIcon(ColituIcons.Star, ColituColors.lilac, 13.dp)
            Spacer(Modifier.width(6.dp))
            CText(short, ColituText.label, color = ColituColors.text, size = 13.sp, weight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/**
 * Live speed while connected: one thin line "↑ 12 KB/s · ↓ 340 KB/s" that
 * fades in on connect and away on disconnect (no tiles while nothing moves).
 */
@Composable
private fun SpeedLine(c: ColituController) {
    val loc = ColituLoc
    AnimatedVisibility(
        visible = c.connected,
        enter = fadeIn(tween(320)) + expandVertically(tween(320)),
        exit = fadeOut(tween(200)) + shrinkVertically(tween(200)),
    ) {
        val up = loc.speed(c.uploadBps)
        val down = loc.speed(c.downloadBps)
        val style = ColituText.small.copy(fontSize = 13.sp, fontFeatureSettings = "tnum")
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 10.dp)
                .clearAndSetSemantics { contentDescription = "${loc["home.upload"]} $up, ${loc["home.download"]} $down" },
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ColituIcon(ColituIcons.ArrowUp, ColituColors.muted, 12.dp)
            Spacer(Modifier.width(4.dp))
            CText(up, style, color = ColituColors.text, maxLines = 1)
            CText("  ·  ", style, color = ColituColors.dim, maxLines = 1)
            ColituIcon(ColituIcons.ArrowDown, ColituColors.muted, 12.dp)
            Spacer(Modifier.width(4.dp))
            CText(down, style, color = ColituColors.text, maxLines = 1)
        }
    }
}

/** Simple mode's one tap to Advanced mode: on right away, the new items appear here. */
@Composable
private fun AdvancedModeButton(c: ColituController, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.Center) {
        ColituLinkButton(ColituLoc["mode.advanced"], { c.setAdvancedMode(true, fromHome = true) }, icon = ColituIcons.Grid)
    }
}

@Composable
private fun phaseText(phase: ConnectPhase): String = when (phase) {
    ConnectPhase.Preparing -> ColituLoc["home.phase.preparing"]
    ConnectPhase.Probing -> ColituLoc["home.phase.probing"]
    ConnectPhase.Starting -> ColituLoc["home.phase.starting"]
    ConnectPhase.Verifying -> ColituLoc["home.phase.verifying"]
    ConnectPhase.Switching -> ColituLoc["home.phase.switching"]
    ConnectPhase.SwitchingServer -> ColituLoc["home.phase.switchingServer"]
    ConnectPhase.Reconnecting -> ColituLoc["home.phase.reconnecting"]
    ConnectPhase.Idle -> ColituLoc["home.sub.connecting"]
}

/** Session clock inside the power button. */
@Composable
private fun SessionClock(seconds: Int) {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    CText(
        "%02d:%02d:%02d".format(h, m, s),
        ColituText.h2.copy(fontSize = 24.sp, fontFeatureSettings = "tnum"),
        color = Color.White,
        maxLines = 1,
    )
}

@Composable
private fun StatTile(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, value: String, active: Boolean, modifier: Modifier) {
    val parts = value.split(' ')
    // Narrow phones (360 dp wide) cannot fit "19,5 MB/s" next to a 40 dp icon,
    // so the tile tightens up instead of cutting the unit.
    val compact = LocalConfiguration.current.screenWidthDp < 400
    ColituPanel(
        modifier,
        padding = PaddingValues(if (compact) 12.dp else 14.dp),
        radius = ColituRadius.md,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ColituRoundIcon(icon, size = if (compact) 32.dp else 40.dp)
            Spacer(Modifier.width(if (compact) 8.dp else 12.dp))
            Column {
                CText(label, ColituText.small, maxLines = 1)
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    CText(
                        parts.first(),
                        ColituText.h2.copy(fontSize = if (compact) 18.sp else 20.sp, fontFeatureSettings = "tnum"),
                        color = if (active) ColituColors.text else ColituColors.muted,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(3.dp))
                    CText(
                        if (parts.size > 1) parts.last() else "",
                        ColituText.small.copy(fontSize = if (compact) 10.5.sp else 11.5.sp),
                        Modifier.padding(bottom = 2.dp),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * The server card: the top part is one tap target that opens Locations; under
 * a hairline the quick city pills (favourites, then recent). A screen reader
 * hears "Server: Fastest, Finland. Tap to change." for the top part.
 */
@Composable
private fun LocationCard(c: ColituController, onChange: () -> Unit, modifier: Modifier, quickPicks: Boolean = false) {
    // Connected over ColituGecko: no server, the panel's anchors pick the exit.
    val gecko = c.connected && c.transport == com.v2ray.ang.colitu.data.ColituGeckoRules.PROTOCOL
    ColituPanel(modifier, padding = PaddingValues(0.dp), radius = ColituRadius.md) {
        Column {
            if (gecko) GeckoServerHeader(c, onChange) else ServerHeader(c, onChange)
            if (quickPicks) QuickPicks(c)
        }
    }
}

/** Ping colour: green, amber, red; null without a measurement. */
internal fun pingColor(ms: Int?): Color? = when {
    ms == null -> null
    ms < 60 -> ColituColors.success
    ms < 150 -> ColituColors.warning
    else -> ColituColors.danger
}

@Composable
private fun ServerHeader(c: ColituController, onChange: () -> Unit) {
    val loc = ColituLoc
    val server = if (c.connected) c.connectedServer ?: c.effectiveServer else c.effectiveServer
    val auto = c.connectsAutomatically
    val title = when {
        auto -> loc["home.fastest"]
        server?.route != null -> routeName(server)
        else -> c.titleOf(server)
    }
    // "● Finland · 28 ms": where the tunnel goes and how good the path is.
    val place = when {
        server == null -> loc["home.autoPicked"]
        auto -> c.titleOf(server)
        server.route != null -> loc["multihop.ping.short"]
        else -> ColituServerNames.city(server.city)
    }
    val ms = server?.let { c.pingOf(it) }
    val status = listOfNotNull(place.takeIf { it.isNotBlank() }, ms?.let { "$it ${ColituLoc["unit.ms"]}" }).joinToString(" · ")
        .ifEmpty { c.titleOf(server) }
    val dot = pingColor(ms) ?: if (c.connected) ColituColors.success else ColituColors.dim
    val spoken = if (auto) {
        listOfNotNull(loc["home.fastestShort"], server?.let { c.titleOf(it) }).joinToString(", ")
    } else {
        listOfNotNull(title, server?.takeIf { it.route == null }?.let { ColituServerNames.city(it.city).takeIf { city -> city.isNotBlank() } })
            .joinToString(", ")
    }
    val description = loc.format("home.serverCard", "server" to spoken)
    Column(
        Modifier
            .fillMaxWidth()
            .semantics { contentDescription = description }
            .pressable(onChange, 0.98f, focusRadius = ColituRadius.md)
            .padding(start = 14.dp, top = 14.dp, end = 14.dp, bottom = 14.dp),
    ) {
        Column(Modifier.clearAndSetSemantics {}) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (auto) ColituRoundIcon(ColituIcons.Bolt, size = 44.dp, accent = true)
                else if (server?.route != null) ColituFlag(server.route.exit.country, 44.dp)
                else ColituFlag(server?.countryCode, 44.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    CText(title, ColituText.label, maxLines = 2)
                    Spacer(Modifier.height(3.dp))
                    StatusDotLine(dot, status)
                }
            }
            ConnectionPathLines(c)
        }
    }
}

/** The server card's top while ColituGecko carries the connection: the animated word and "automatic exit". */
@Composable
private fun GeckoServerHeader(c: ColituController, onChange: () -> Unit) {
    val loc = ColituLoc
    val description = loc.format("home.serverCard", "server" to "${loc["transport.gecko"]}, ${loc["gecko.autoExit"]}")
    Column(
        Modifier
            .fillMaxWidth()
            .semantics { contentDescription = description }
            .pressable(onChange, 0.98f, focusRadius = ColituRadius.md)
            .padding(14.dp),
    ) {
        Column(Modifier.clearAndSetSemantics {}) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ColituRoundIcon(ColituIcons.Bolt, size = 44.dp, accent = true)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    com.v2ray.ang.colitu.design.ColituGeckoLabel(ColituText.label, showDot = true)
                    Spacer(Modifier.height(3.dp))
                    StatusDotLine(ColituColors.success, loc["gecko.autoExit"])
                }
            }
            ConnectionPathLines(c)
        }
    }
}

/** A small coloured dot and one muted line. */
@Composable
private fun StatusDotLine(dot: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(7.dp))
        CText(text, ColituText.small.copy(fontFeatureSettings = "tnum"), maxLines = 1)
    }
}

/**
 * Up to three shortcuts inside the server card, under a hairline: favourites
 * first, then the servers used last (this device only), as small pills that
 * scroll sideways. One tap does what tapping the server in Locations does.
 * Nothing is shown while both lists are empty.
 */
@Composable
private fun QuickPicks(c: ColituController) {
    val lists = quickListsOf(c)
    val picks = ColituQuickServers.picks(lists.favorites, lists.recent)
    if (picks.isEmpty()) return
    Box(Modifier.padding(horizontal = 14.dp).fillMaxWidth().height(1.dp).background(ColituColors.line))
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(start = 12.dp, top = 10.dp, end = 12.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        picks.forEach { server ->
            androidx.compose.runtime.key(server.id) { QuickPick(c, server) }
        }
    }
}

@Composable
private fun QuickPick(c: ColituController, server: ColituServer) {
    val loc = ColituLoc
    val shape = RoundedCornerShape(50)
    val chosen = c.isNormalSelection(server.id)
    val city = ColituServerNames.city(server.city)
    val label = when {
        server.route != null -> routeName(server)
        city.isNotBlank() -> city
        else -> c.titleOf(server)
    }
    val full = if (server.route == null && city.isNotBlank() && city != c.titleOf(server)) "${c.titleOf(server)}, $city" else label
    Row(
        Modifier
            .semantics {
                contentDescription = loc.format("quick.pick", "server" to full)
                selected = chosen
            }
            .pressable({ c.selectServer(server) }, focusRadius = 18.dp)
            .heightIn(min = 36.dp)
            .clip(shape)
            .background(if (chosen) Color(0x1F9F8CFF) else ColituColors.surface2)
            .border(1.dp, if (chosen) ColituColors.violet else ColituColors.line, shape)
            .padding(start = 6.dp, top = 5.dp, end = 12.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ColituFlag(server.route?.exit?.country ?: server.countryCode, 20.dp)
        Spacer(Modifier.width(7.dp))
        CText(label, ColituText.label, size = 13.sp, maxLines = 1)
    }
}

/**
 * Kill switch, split tunneling and always-on protection one tap from home: a
 * row of three mini tiles (lavender glow when on, dim when off). Each tile
 * calls the same handler as its row on the Account tab.
 */
@Composable
private fun QuickSettingsCard(c: ColituController, onOpenSplit: () -> Unit, modifier: Modifier) {
    val loc = ColituLoc
    val context = LocalContext.current
    val lockdown = rememberLockdownState()
    ColituPanel(
        modifier,
        padding = PaddingValues(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 12.dp),
        radius = ColituRadius.md,
    ) {
        Column {
            CText(
                loc["home.quickSettings"],
                ColituText.small,
                Modifier.padding(start = 4.dp, bottom = 10.dp).semantics { heading() },
                weight = FontWeight.SemiBold,
                maxLines = 1,
            )
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickSettingTile(ColituIcons.XOctagon, loc["kill.title"], lockdown?.let { it.alwaysOn && it.lockdown }, Modifier.weight(1f).fillMaxHeight()) { openVpnSettings(context) }
                QuickSettingTile(ColituIcons.Antenna, loc["home.qs.split"], c.splitTunnel.active, Modifier.weight(1f).fillMaxHeight(), onOpenSplit)
                QuickSettingTile(ColituIcons.ShieldHalf, loc["settings.alwaysOn"], lockdown?.alwaysOn, Modifier.weight(1f).fillMaxHeight()) { openVpnSettings(context) }
            }
        }
    }
}

/** One mini tile: icon over a short name; [on] null means the state is not known (shown dim, no state read out). */
@Composable
private fun QuickSettingTile(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, on: Boolean?, modifier: Modifier, onClick: () -> Unit) {
    val loc = ColituLoc
    val active = on == true
    val shape = RoundedCornerShape(16.dp)
    val bg by animateColorAsState(if (active) Color(0x269F8CFF) else ColituColors.surface2, tween(220), label = "qsBg")
    val edge by animateColorAsState(if (active) Color(0x809F8CFF) else ColituColors.line, tween(220), label = "qsEdge")
    val spoken = if (on == null) title else "$title, ${loc[if (on) "kill.badgeOn" else "kill.badgeOff"]}"
    Column(
        modifier
            .semantics { contentDescription = spoken }
            .pressable(onClick, 0.96f, focusRadius = 16.dp)
            .colituGlow(if (active) Color(0x4D9F8CFF) else Color.Transparent, 16.dp, shape, offsetY = 4.dp)
            .clip(shape)
            .background(bg)
            .border(1.dp, edge, shape)
            .padding(horizontal = 6.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.clearAndSetSemantics {}, horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(34.dp).clip(CircleShape).background(if (active) Color(0x339F8CFF) else ColituColors.glass10),
                contentAlignment = Alignment.Center,
            ) {
                ColituIcon(icon, if (active) ColituColors.lilac else ColituColors.dim, 18.dp)
            }
            Spacer(Modifier.height(8.dp))
            CText(
                title,
                ColituText.small,
                color = if (active) ColituColors.text else ColituColors.muted,
                size = 12.5.sp,
                weight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                align = TextAlign.Center,
                maxLines = 2,
            )
        }
    }
}

/**
 * What the running tunnel does beyond "connected": over a multihop route the
 * entry and exit countries; on a rotating node the current exit with the
 * countdown to the next change (or the note that the transport cannot rotate).
 */
@Composable
private fun ConnectionPathLines(c: ColituController) {
    val loc = ColituLoc
    if (!c.connected) return
    val route = c.connectedServer?.route
    if (route != null) {
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            ColituFlag(route.entry.country, 22.dp)
            Spacer(Modifier.width(4.dp))
            ColituIcon(ColituIcons.ArrowRight, ColituColors.muted, 12.dp)
            Spacer(Modifier.width(4.dp))
            ColituFlag(route.exit.country, 22.dp)
            Spacer(Modifier.width(10.dp))
            CText(
                loc.format("multihop.home", "entry" to routeEndName(route.entry), "exit" to routeEndName(route.exit)),
                ColituText.small,
                Modifier.weight(1f),
                color = ColituColors.text,
                maxLines = 2,
            )
        }
        return
    }
    if (!c.rotationActive) return
    val status = c.rotationStatus
    if (c.transport != null && !ColituMultihop.isVless(c.transport)) {
        Spacer(Modifier.height(10.dp))
        CText(loc["rotation.needsVless"], ColituText.small, maxLines = 2)
    } else if (status != null && status.active) {
        RotationLine(status)
    }
}

/** Current exit and a ticking countdown to the panel's next change. */
@Composable
private fun RotationLine(status: ColituRotationStatus) {
    val loc = ColituLoc
    val exit = status.currentExit ?: return
    val next = status.nextChangeAt ?: return
    var now by remember { mutableStateOf(ColituClock.now()) }
    LaunchedEffect(next) {
        while (true) {
            delay(1_000)
            now = ColituClock.now()
        }
    }
    val left = Duration.between(now, next)
    val exitLabel = ColituServerNames.displayName(exit.label, countryCode = exit.country)
    val name = if (exit.country != null && exit.label != exit.country) "$exitLabel (${exit.country})" else exitLabel
    Spacer(Modifier.height(10.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        ColituFlag(exit.country, 22.dp)
        Spacer(Modifier.width(10.dp))
        CText(
            if (left.isNegative || left.isZero) loc.format("rotation.homeDue", "exit" to name)
            else loc.format("rotation.home", "exit" to name, "time" to ColituRotation.formatCountdown(left)),
            ColituText.small,
            Modifier.weight(1f),
            color = ColituColors.text,
            maxLines = 2,
        )
    }
}

/**
 * One-row plan summary: name, expiry (or "no expiry") and traffic, with a
 * button to the plan tab. A status badge appears only when something is
 * wrong (expired, no plan, allowance used up); an active plan needs no label.
 *
 * Free plan: what is left of the month's allowance and the device limit,
 * with a Premium button ([ColituUpsell.freeState]); from 80 % used it says
 * so, and once the allowance is used up it offers Premium and the date of
 * the next allowance. The purchase entry follows the build ([openUpgrade]).
 */
@Composable
private fun PlanRow(c: ColituController, onOpenPlan: () -> Unit, modifier: Modifier) {
    val loc = ColituLoc
    val status = c.planStatus
    val active = c.planActive
    val expires = c.expiresAt
    val user = c.user
    val limit = user?.trafficLimitBytes?.takeIf { it > 0 }
    val used = user?.trafficUsedBytes ?: 0L
    val free = isFreePlan(user)
    val freeState = ColituUpsell.freeState(free, status, used, limit)
    val upsell = freeState != ColituUpsell.FreeState.None && canUpsell
    val devices = user?.deviceLimit?.takeIf { it > 0 }?.let { loc.count("device", it) }
    val detail = when {
        free -> listOfNotNull(
            if (limit != null) loc.format("upsell.freeLeft", "left" to loc.bytes(ColituUpsell.remainingBytes(used, limit)), "limit" to loc.bytes(limit)) else loc["plan.freeHint"],
            devices,
        ).joinToString(" · ")
        !active -> loc["plan.noneHint"]
        else -> listOfNotNull(
            expires?.let { planLeftOf(it) },
            if (limit == null) loc["home.unlimited"] else null,
        ).joinToString(" · ")
    }
    val exhausted = freeState == ColituUpsell.FreeState.Exhausted
    // Free plan: straight to the purchase (Play Billing sheet or the pricing page), not via the Plan tab.
    val upgrade = rememberDirectUpgrade(c, onOpenPlan)
    val showAction = !(upsell && exhausted)
    // Large text: the button moves under the plan name so the name and details keep their room.
    val stacked = LocalDensity.current.fontScale >= 1.2f
    val action: @Composable () -> Unit = {
        if (upsell) {
            ColituButton(
                loc["trial.upgrade"],
                upgrade,
                kind = if (freeState == ColituUpsell.FreeState.Low) ColituButtonKind.Primary else ColituButtonKind.Secondary,
                expand = false,
                height = 40.dp,
            )
        } else {
            ColituButton(loc["plan.manage"], onOpenPlan, kind = ColituButtonKind.Secondary, expand = false, height = 40.dp)
        }
    }
    ColituPanel(modifier, padding = PaddingValues(start = 14.dp, top = 12.dp, end = 12.dp, bottom = 12.dp), radius = ColituRadius.md, onClick = onOpenPlan) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                QuietIcon(ColituIcons.Star, 40.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CText(planNameOf(user, c.subscription), ColituText.label, Modifier.weight(1f, fill = false), maxLines = 2)
                        if (!active) {
                            Spacer(Modifier.width(8.dp))
                            ColituBadge(loc["plan.status.$status"], BadgeTone.Danger)
                        }
                    }
                    if (detail.isNotEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        CText(detail, ColituText.small, maxLines = 3)
                    }
                }
                if (showAction && !stacked) {
                    Spacer(Modifier.width(8.dp))
                    action()
                }
            }
            if (showAction && stacked) {
                Spacer(Modifier.height(10.dp))
                Row(Modifier.padding(start = 52.dp)) { action() }
            }
            if (limit != null) {
                Spacer(Modifier.height(10.dp))
                ColituProgress((used.toFloat() / limit).coerceIn(0f, 1f))
                if (!free) {
                    Spacer(Modifier.height(5.dp))
                    CText(
                        "${loc["home.traffic"]}: ${loc.format("home.trafficOf", "used" to loc.bytes(used), "limit" to loc.bytes(limit))}",
                        ColituText.small,
                        maxLines = 2,
                    )
                }
            }
            if (upsell && freeState == ColituUpsell.FreeState.Low && limit != null) {
                Spacer(Modifier.height(8.dp))
                CText(loc.format("upsell.lowBody", "limit" to loc.bytes(limit)), ColituText.small, color = ColituColors.warning, maxLines = 3)
            }
            if (upsell && exhausted) {
                val next = user?.trafficPeriodEnd?.let { runCatching { java.time.OffsetDateTime.parse(it).toInstant() }.getOrNull() }
                Spacer(Modifier.height(10.dp))
                CText(
                    listOfNotNull(
                        limit?.let { loc.format("upsell.outBody", "limit" to loc.bytes(it)) } ?: loc["err.quota"],
                        next?.let { loc.format("upsell.nextOn", "date" to loc.date(it)) },
                    ).joinToString(" "),
                    ColituText.small,
                    maxLines = 4,
                )
                Spacer(Modifier.height(10.dp))
                ColituButton(
                    loc["trial.upgrade"],
                    upgrade,
                    icon = if (upsellRoute == ColituUpsell.Route.Web) ColituIcons.ArrowUpRightSquare else ColituIcons.Star,
                    height = 48.dp,
                )
            }
        }
    }
}

/**
 * TV home: the power button on the left, where focus starts, so connecting
 * is one press of OK; status, speed, location and plan on the right.
 */
@Composable
private fun TvHome(
    c: ColituController,
    on: Boolean,
    connecting: Boolean,
    disconnecting: Boolean,
    hint: String,
    onToggle: () -> Unit,
    onChangeLocation: () -> Unit,
    onOpenPlan: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenAdvanced: () -> Unit,
) {
    val loc = ColituLoc
    val power = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { power.requestFocus() } }
    val stateText = when {
        on -> loc["home.state.on"]
        connecting -> loc["home.state.connecting"]
        disconnecting -> loc["home.state.disconnecting"]
        else -> loc["home.state.off"]
    }
    val stateColor = when {
        on -> ColituColors.success
        c.busy -> ColituColors.lilac
        else -> ColituColors.danger
    }
    Row(Modifier.fillMaxSize().padding(start = 24.dp, top = 24.dp, end = 32.dp, bottom = 24.dp)) {
        Column(
            Modifier.width(330.dp).fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ColituPulseDot(stateColor, pulsing = c.busy, size = 8.dp)
                Spacer(Modifier.width(8.dp))
                CText(stateText, ColituText.h2, maxLines = 1)
            }
            ColituPowerButton(
                state = when {
                    on -> PowerState.On
                    c.busy -> PowerState.Busy
                    else -> PowerState.Off
                },
                onClick = if (disconnecting) null else onToggle,
                size = 300.dp,
                description = if (on) loc["home.disconnect"] else loc["home.connect"],
                modifier = Modifier.focusRequester(power),
                content = if (on) ({ SessionClock(c.connectedSeconds) }) else null,
            )
            CText(
                hint,
                ColituText.muted,
                Modifier.fillMaxWidth(),
                color = if (connecting) ColituColors.lilac else ColituColors.muted,
                align = TextAlign.Center,
                maxLines = 2,
            )
            if (c.advancedMode) {
                Spacer(Modifier.height(8.dp))
                ProtocolChip(c, on)
            }
            if (!c.advancedMode && c.advancedSettingsOn) {
                Spacer(Modifier.height(8.dp))
                ColituLinkButton(loc["mode.advancedSettingsOn"], onOpenAdvanced, icon = ColituIcons.Info)
            }
        }
        Spacer(Modifier.width(28.dp))
        Column(
            Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (c.advancedMode) {
                Row {
                    StatTile(ColituIcons.ArrowUp, loc["home.upload"], loc.speed(if (on) c.uploadBps else 0.0), on, Modifier.weight(1f))
                    Spacer(Modifier.width(12.dp))
                    StatTile(ColituIcons.ArrowDown, loc["home.download"], loc.speed(if (on) c.downloadBps else 0.0), on, Modifier.weight(1f))
                }
            }
            c.error?.let { ColituNotice(it) }
            if (c.error != null && c.offerAutoProtocol) ColituLinkButton(loc["gecko.tryAutomatic"], { c.tryAutomaticProtocol() }, icon = ColituIcons.Bolt)
            else if (c.error != null && c.offerFastest) ColituLinkButton(loc["home.tryFastest"], { c.tryFastest() }, icon = ColituIcons.Bolt)
            if (c.offline) ColituNotice(loc["home.offline"], error = false)
            LocationCard(c, onChangeLocation, Modifier)
            PlanRow(c, onOpenPlan, Modifier)
            if (!c.advancedMode) AdvancedModeButton(c, Modifier.fillMaxWidth())
        }
    }
}
