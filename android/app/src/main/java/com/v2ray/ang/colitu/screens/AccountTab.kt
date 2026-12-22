package com.v2ray.ang.colitu.screens

import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.colitu.app.ColituController
import com.v2ray.ang.colitu.app.ColituGeckoProtocol
import com.v2ray.ang.colitu.app.isFreePlan
import com.v2ray.ang.colitu.app.planNameOf
import com.v2ray.ang.colitu.app.safeCall
import com.v2ray.ang.colitu.data.ColituDevice
import com.v2ray.ang.colitu.data.ColituMetrics
import com.v2ray.ang.colitu.data.ColituSurveys
import com.v2ray.ang.colitu.design.BadgeTone
import com.v2ray.ang.colitu.design.CText
import com.v2ray.ang.colitu.design.ColituBadge
import com.v2ray.ang.colitu.design.ColituButton
import com.v2ray.ang.colitu.design.ColituButtonKind
import com.v2ray.ang.colitu.design.ColituColors
import com.v2ray.ang.colitu.design.ColituGradients
import com.v2ray.ang.colitu.design.ColituGroup
import com.v2ray.ang.colitu.design.ColituGroupHeader
import com.v2ray.ang.colitu.design.ColituGroupRow
import com.v2ray.ang.colitu.design.ColituIcon
import com.v2ray.ang.colitu.design.ColituIcons
import com.v2ray.ang.colitu.design.ColituLinkButton
import com.v2ray.ang.colitu.design.ColituNotice
import com.v2ray.ang.colitu.design.ColituPanel
import com.v2ray.ang.colitu.design.ColituRadius
import com.v2ray.ang.colitu.design.ColituSpinner
import com.v2ray.ang.colitu.design.ColituSwitch
import com.v2ray.ang.colitu.design.ColituText
import com.v2ray.ang.colitu.design.ColituTv
import com.v2ray.ang.colitu.design.colituGlow
import com.v2ray.ang.colitu.design.pressable
import com.v2ray.ang.colitu.l10n.ColituLoc
import com.v2ray.ang.colitu.l10n.colituErrorMessage
import com.v2ray.ang.colitu.repository.ColituAccountRepository
import com.v2ray.ang.colitu.update.ColituUpdater
import kotlinx.coroutines.launch
import java.time.Instant

/** Pages inside the account tab; the main list keeps every row to one short line. */
private enum class AccountPage { Main, Devices, Advanced, About, Privacy, AdBlock, KillSwitch }

/**
 * Account and settings, grouped iOS/Telegram style: the profile card, then
 * Account, VPN settings and App groups. Long explanations and the rarely used
 * switches live on their own pages (devices, advanced settings, about).
 */
@Composable
fun AccountTab(
    c: ColituController,
    onOpenPlan: () -> Unit,
    onOpenSupport: () -> Unit,
    onSignOut: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onHowItWorks: () -> Unit,
    onOpenSplit: () -> Unit = {},
    onOpenRotation: () -> Unit = {},
    onOpenReferral: () -> Unit = {},
    onOpenPassport: () -> Unit = {},
    revealPrivacy: Boolean = false,
    onPrivacyRevealed: () -> Unit = {},
) {
    com.v2ray.ang.colitu.design.ColituSecureWindow()
    val loc = ColituLoc
    val scope = rememberCoroutineScope()
    var page by rememberSaveable { mutableStateOf(AccountPage.Main) }
    // Opened from the home screen's "Russian sites outside VPN" line: the privacy mode page.
    LaunchedEffect(revealPrivacy) {
        if (!revealPrivacy) return@LaunchedEffect
        page = AccountPage.Privacy
        onPrivacyRevealed()
    }
    BackHandler(enabled = page != AccountPage.Main) {
        page = if (page == AccountPage.KillSwitch) AccountPage.Advanced else AccountPage.Main
    }

    var devices by remember { mutableStateOf<List<ColituDevice>>(emptyList()) }
    var loadingDevices by remember { mutableStateOf(true) }
    var devicesError by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var removing by remember { mutableStateOf<ColituDevice?>(null) }
    var linking by remember { mutableStateOf(false) }
    var pickLanguage by remember { mutableStateOf(false) }

    LaunchedEffect(reload) {
        loadingDevices = true
        safeCall { ColituAccountRepository.fetchDevices() }
            .onSuccess { list ->
                devices = list.sortedBy { if (it.current) 0 else 1 }
                devicesError = null
            }
            .onFailure { devicesError = colituErrorMessage(it.message) }
        loadingDevices = false
    }
    val limit = (c.user?.deviceLimit ?: 1).coerceAtLeast(1)
    val used = devices.count { !it.suspended }

    when (page) {
        AccountPage.Main -> MainPage(
            c,
            devicesValue = if (loadingDevices || devicesError != null) null
            else loc.format("account.devicesValue", "used" to used, "limit" to maxOf(limit, used)),
            onOpenPlan = onOpenPlan,
            onOpenSupport = onOpenSupport,
            onOpenPassport = onOpenPassport,
            onOpenReferral = onOpenReferral,
            onSignOut = onSignOut,
            onLink = { linking = true },
            onLanguage = { pickLanguage = true },
            onPage = { page = it },
        )
        AccountPage.Devices -> SubPage(loc["account.devicesRow"], { page = AccountPage.Main }) {
            if (!loadingDevices && devicesError == null) {
                CText(
                    loc.format("account.devicesTitle", "used" to used, "limit" to maxOf(limit, used)),
                    ColituText.small,
                    Modifier.padding(start = 6.dp, bottom = 10.dp),
                )
            }
            when {
                loadingDevices -> Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), contentAlignment = Alignment.Center) { ColituSpinner() }
                devicesError != null -> ColituNotice(devicesError!!) { ColituLinkButton(loc["pricing.retry"], { reload++ }) }
                devices.isNotEmpty() -> ColituGroup(
                    *devices.map { device ->
                        @Composable {
                            DeviceRow(device, onActivate = {
                                scope.launch {
                                    safeCall { ColituAccountRepository.activateDevice(device.id) }
                                        .onSuccess {
                                            c.showToast(loc["account.activated"], error = false)
                                            reload++
                                            if (device.current) c.load(showLoading = false)
                                        }
                                        .onFailure { c.showToast(colituErrorMessage(it.message), error = true) }
                                }
                            }) { removing = device }
                        }
                    }.toTypedArray(),
                )
            }
        }
        AccountPage.Advanced -> AdvancedPage(c, onOpenSplit, onOpenRotation, onKillSwitch = { page = AccountPage.KillSwitch }) { page = AccountPage.Main }
        AccountPage.About -> AboutPage(c) { page = AccountPage.Main }
        AccountPage.Privacy -> PrivacyPage(c) { page = AccountPage.Main }
        AccountPage.AdBlock -> AdBlockPage(c) { page = AccountPage.Main }
        AccountPage.KillSwitch -> KillSwitchPage { page = AccountPage.Advanced }
    }

    if (linking) {
        LinkScannerDialog(
            onDismiss = { linking = false },
            onApproved = {
                linking = false
                c.showToast(loc["link.approved"], error = false)
                scope.launch {
                    kotlinx.coroutines.delay(6_000)
                    reload++
                }
            },
        )
    }

    if (pickLanguage) LanguageDialog { pickLanguage = false }

    removing?.let { device ->
        ColituConfirmDialog(
            title = loc["account.remove"],
            message = loc.format("account.removeConfirm", "name" to device.name),
            confirm = loc["account.remove"],
            cancel = loc["pay.cancel"],
            destructive = true,
            onConfirm = {
                removing = null
                scope.launch {
                    safeCall { ColituAccountRepository.disconnectDevice(device.id) }
                        .onSuccess {
                            if (device.current) {
                                // This phone is no longer on the account: end the session
                                // right away instead of asking "sign out?" first.
                                c.onCurrentDeviceRemoved()
                            } else {
                                c.showToast(loc["account.removed"], error = false)
                                reload++
                            }
                        }
                        .onFailure { c.showToast(colituErrorMessage(it.message), error = true) }
                }
            },
            onDismiss = { removing = null },
        )
    }
}

@Composable
private fun MainPage(
    c: ColituController,
    devicesValue: String?,
    onOpenPlan: () -> Unit,
    onOpenSupport: () -> Unit,
    onOpenPassport: () -> Unit,
    onOpenReferral: () -> Unit,
    onSignOut: () -> Unit,
    onLink: () -> Unit,
    onLanguage: () -> Unit,
    onPage: (AccountPage) -> Unit,
) {
    val loc = ColituLoc
    val context = LocalContext.current
    ShellScroll {
        CText(loc["account.title"], ColituText.h1)
        Spacer(Modifier.height(14.dp))
        ProfileCard(c, onOpenPlan)

        // Account
        ColituGroupHeader(loc["account.groupAccount"])
        val account = mutableListOf<@Composable () -> Unit>()
        account.add {
            ColituGroupRow(loc["account.devicesRow"], icon = ColituIcons.Phone, value = devicesValue, onClick = { onPage(AccountPage.Devices) })
        }
        // Sign a TV in by scanning the QR code on its sign-in screen.
        if (!ColituTv.isTv) account.add {
            ColituGroupRow(loc["link.row"], icon = ColituIcons.Tv, value = "QR", onClick = onLink)
        }
        // The app cannot read the 2FA state; it is set up and shown on colitu.com.
        account.add {
            ColituGroupRow(
                loc["mfa.setupRow"],
                subtitle = loc["mfa.setupHint"],
                icon = ColituIcons.LockShield,
                onClick = { openUrl(context, MFA_SETUP_URL) },
                trailing = { ExternalMark() },
            )
        }
        if (PLAY_POLICY) account.add {
            // Play: an account created in the app must be deletable from the app.
            ColituGroupRow(
                loc["play.deleteAccount"],
                icon = ColituIcons.XCircleOutline,
                onClick = { openUrl(context, ACCOUNT_SETTINGS_URL) },
                trailing = { ExternalMark() },
            )
        }
        ColituGroup(*account.toTypedArray())

        // VPN settings
        ColituGroupHeader(loc["account.groupVpn"])
        val vpn = mutableListOf<@Composable () -> Unit>()
        if (c.adBlockAvailable) vpn.add {
            ToggleRow(
                loc["settings.adBlock"],
                loc["settings.adBlockShort"],
                ColituIcons.EyeSlash,
                c.adBlock,
                { c.setAdBlockEnabled(it) },
                // Y20: its resolvers stopped answering; the tunnel uses normal DNS until they answer again.
                value = if (c.adBlock && c.adBlockPaused) loc["settings.adBlockPausedValue"] else null,
                onOpen = { onPage(AccountPage.AdBlock) },
            )
        }
        vpn.add {
            ToggleRow(
                loc["privacy.title"],
                loc["privacy.short"],
                ColituIcons.ShieldCheck,
                c.privacyMode,
                { c.setPrivacyModeEnabled(it) },
                onOpen = { onPage(AccountPage.Privacy) },
            )
        }
        vpn.add {
            ToggleRow(loc["settings.autoConnect"], loc["settings.autoConnectHint"], ColituIcons.Bolt, c.autoConnect, { c.setAutoConnectEnabled(it) })
        }
        vpn.add {
            ColituGroupRow(
                loc["settings.advanced"],
                subtitle = loc["settings.advancedHint"],
                icon = ColituIcons.Grid,
                onClick = { onPage(AccountPage.Advanced) },
            )
        }
        ColituGroup(*vpn.toTypedArray())

        // App
        ColituGroupHeader(loc["account.groupApp"])
        val app = mutableListOf<@Composable () -> Unit>()
        app.add { ColituGroupRow(loc["settings.language"], icon = ColituIcons.Globe, value = languageName(loc.language), onClick = onLanguage) }
        // Home shows the invite card; while it is closed there (or not shown yet) this is the way in. Sharing is a phone thing.
        if (!ColituTv.isTv && !com.v2ray.ang.colitu.data.ColituInviteCard.visible()) app.add {
            ColituGroupRow(loc["referral.title"], icon = ColituIcons.Gift, onClick = onOpenReferral)
        }
        // The TV layout has no Passport.
        if (!ColituTv.isTv) app.add {
                val on = com.v2ray.ang.colitu.data.ColituPassport.enabled
                ColituGroupRow(loc["passport.title"], icon = ColituIcons.Book, value = if (on) null else loc["common.off"], onClick = {
                    joinPassport()
                    onOpenPassport()
                })
        }
        app.add { ColituGroupRow(loc["settings.helpRow"], icon = ColituIcons.Chat, onClick = onOpenSupport) }
        app.add { ColituGroupRow(loc["settings.about"], icon = ColituIcons.Info, value = "v${BuildConfig.VERSION_NAME}", onClick = { onPage(AccountPage.About) }) }
        ColituGroup(*app.toTypedArray())
        Spacer(Modifier.height(22.dp))
        ColituButton(loc["account.signOut"], onSignOut, kind = ColituButtonKind.Danger, icon = ColituIcons.SignOut)
    }
}

@Composable
private fun ProfileCard(c: ColituController, onOpenPlan: () -> Unit) {
    val loc = ColituLoc
    val context = LocalContext.current
    val user = c.user
    val email = user?.email.orEmpty()
    val status = c.planStatus
    val active = c.planActive
    ColituPanel(padding = PaddingValues(14.dp), radius = ColituRadius.md) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Passport frame: gold with a Gold stamp, Diamond for the Diamond Collector.
                val frame = com.v2ray.ang.colitu.data.PassportGoals.avatarFrame()
                Box(
                    Modifier
                        .size(48.dp)
                        .then(if (frame != null) Modifier.border(2.5.dp, levelColor(frame), CircleShape).padding(4.dp) else Modifier)
                        .clip(CircleShape)
                        .background(ColituGradients.accent),
                    contentAlignment = Alignment.Center,
                ) {
                    CText(
                        if (email.isEmpty()) "•" else email.take(1).uppercase(),
                        ColituText.h2.copy(fontSize = 20.sp),
                        color = ColituColors.onAccent,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    CText(email.ifEmpty { "—" }, ColituText.label, maxLines = 1)
                    user?.company?.let { company ->
                        Spacer(Modifier.height(2.dp))
                        CText(loc.format("account.company", "name" to company.name), ColituText.small, maxLines = 1)
                    }
                    Spacer(Modifier.height(2.dp))
                    val expires = c.expiresAt
                    CText(
                        if (isFreePlan(user)) "${planNameOf(user, c.subscription)} · ${loc["plan.freeHint"]}"
                        else if (active && expires != null) "${planNameOf(user, c.subscription)} · ${loc.date(expires)}"
                        else planNameOf(user, c.subscription),
                        ColituText.small,
                        maxLines = 2,
                    )
                }
                Spacer(Modifier.width(8.dp))
                ColituBadge(loc["plan.status.$status"], if (active) BadgeTone.Accent else BadgeTone.Danger)
            }
            Spacer(Modifier.height(12.dp))
            if (PLAY_POLICY) {
                // Opens the Plan tab; with Play Billing plans are bought there.
                ColituButton(if (!ColituStore.playBilling) loc["play.planDetails"] else if (isFreePlan(user)) loc["plan.upgrade"] else if (active) loc["plan.extend"] else loc["plan.choose"], onOpenPlan, height = 44.dp)
            } else {
                ColituButton(if (isFreePlan(user)) loc["plan.upgrade"] else if (active) loc["plan.extend"] else loc["plan.choose"], onOpenPlan, height = 44.dp)
                Spacer(Modifier.height(4.dp))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    ColituLinkButton(loc["account.manage"], { openUrl(context, ACCOUNT_URL) }, icon = ColituIcons.ArrowUpRightSquare)
                }
            }
        }
    }
}

/**
 * Advanced settings: the mode switch, kill switch, always-on, split tunneling,
 * protocol, warm spare, rotating IP and manual setup. Everything the old
 * "Advanced mode" switch used to hide on the account tab is here, always visible.
 */
@Composable
private fun AdvancedPage(
    c: ColituController,
    onOpenSplit: () -> Unit,
    onOpenRotation: () -> Unit,
    onKillSwitch: () -> Unit,
    onBack: () -> Unit,
) {
    val loc = ColituLoc
    val context = LocalContext.current
    SubPage(loc["settings.advanced"], onBack) {
        // Simple or Advanced mode (Locations filters, multihop, speed on Home); nothing reconnects.
        ColituGroup(
            { ToggleRow(loc["mode.advanced"], loc["mode.advancedRowHint"], ColituIcons.Grid, c.advancedMode, { c.setAdvancedMode(it) }) },
        )

        ColituGroupHeader(loc["settings.protection"])
        val lockdown = rememberLockdownState()
        ColituGroup(
            {
                val on = lockdown?.let { it.alwaysOn && it.lockdown }
                ColituGroupRow(
                    loc["kill.title"],
                    subtitle = loc["kill.short"],
                    icon = ColituIcons.XOctagon,
                    value = on?.let { loc[if (it) "kill.badgeOn" else "kill.badgeOff"] },
                    valueColor = if (on == true) ColituColors.success else ColituColors.dim,
                    onClick = onKillSwitch,
                )
            },
            {
                ColituGroupRow(
                    loc["settings.alwaysOn"],
                    subtitle = loc["settings.alwaysOnShort"],
                    icon = ColituIcons.ShieldHalf,
                    // Same handler as the home screen's quick settings card.
                    onClick = { openVpnSettings(context) },
                    trailing = { ExternalMark() },
                )
            },
        )

        ColituGroupHeader(loc["account.connection"])
        val rows = mutableListOf<@Composable () -> Unit>()
        rows.add { ColituGroupRow(loc["split.title"], subtitle = splitSummary(c.splitTunnel), icon = ColituIcons.Antenna, onClick = onOpenSplit) }
        rows.add {
            ColituGroupRow(
                loc["account.protocol"],
                subtitle = if (c.connected && c.transport != null) "${loc["account.protocolAuto"]} · ${c.transportName}" else loc["account.protocolAuto"],
                icon = ColituIcons.Route,
            )
        }
        rows.add { ToggleRow(loc["settings.warmSpare"], loc["settings.warmSpareShort"], ColituIcons.Antenna, c.warmSpare, { c.setWarmSpareEnabled(it) }) }
        if (ColituGeckoProtocol.listed && hasMobileData(context)) {
            rows.add {
                ToggleRow(loc["settings.geckoSecond"], loc["settings.geckoSecondShort"], ColituIcons.Antenna, c.geckoSecondNetwork, { c.setGeckoSecondNetworkEnabled(it) })
            }
        }
        if (c.cslAvailable) {
            rows.add { ToggleRow(loc["settings.csl"], loc["settings.cslHint"], ColituIcons.Antenna, c.cslAlpha, { c.setCslAlphaEnabled(it) }) }
            rows.add { ToggleRow(loc["settings.autoAlpha"], loc["settings.autoAlphaHint"], ColituIcons.Antenna, c.autoAlpha, { c.setAutoAlphaEnabled(it) }) }
        }
        // An older panel has no rotation: the row stays hidden.
        if (c.rotation != null) rows.add {
            ColituGroupRow(loc["rotation.title"], subtitle = rotationSummary(c), icon = ColituIcons.Refresh, onClick = onOpenRotation)
        }
        rows.add {
            ColituGroupRow(
                loc["account.manualConfig"],
                subtitle = loc["account.manualConfigHint"],
                icon = ColituIcons.Code,
                onClick = { openUrl(context, MANUAL_CONFIG_URL) },
                trailing = { ExternalMark() },
            )
        }
        ColituGroup(*rows.toTypedArray())

        // DNS leak protection is not a setting: it is always on.
        Spacer(Modifier.height(14.dp))
        Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            ColituIcon(ColituIcons.SealCheck, ColituColors.success, 16.dp)
            Spacer(Modifier.width(8.dp))
            CText(loc["settings.dnsAlways"], ColituText.small, color = ColituColors.success, maxLines = 2)
        }
    }
}

/** Kill switch: Android has no app-level one, so this explains the system setting and opens it. */
@Composable
private fun KillSwitchPage(onBack: () -> Unit) {
    val loc = ColituLoc
    val context = LocalContext.current
    val current = rememberLockdownState()
    SubPage(loc["kill.title"], onBack) {
        current?.let { s ->
            val on = s.alwaysOn && s.lockdown
            ColituBadge(loc[if (on) "kill.badgeOn" else "kill.badgeOff"], if (on) BadgeTone.Accent else BadgeTone.Neutral)
            Spacer(Modifier.height(12.dp))
        }
        val hint = when {
            current == null -> loc["kill.unknown"]
            current.alwaysOn && current.lockdown -> loc["kill.on"]
            current.alwaysOn -> loc["kill.alwaysOnOnly"]
            else -> loc["kill.off"]
        }
        DetailText(hint)
        Spacer(Modifier.height(10.dp))
        DetailText(loc["settings.alwaysOnHint"])
        Spacer(Modifier.height(18.dp))
        ColituButton(loc["kill.openSettings"], { openVpnSettings(context) }, icon = ColituIcons.ArrowUpRightSquare)
    }
}

@Composable
private fun PrivacyPage(c: ColituController, onBack: () -> Unit) {
    val loc = ColituLoc
    val context = LocalContext.current
    SubPage(loc["privacy.title"], onBack) {
        ColituGroup(
            { ToggleRow(loc["privacy.title"], loc["privacy.short"], ColituIcons.ShieldCheck, c.privacyMode, { c.setPrivacyModeEnabled(it) }) },
        )
        Spacer(Modifier.height(14.dp))
        DetailText(loc["privacy.hint"])
        ColituLinkButton(
            loc["privacy.scope"],
            { openUrl(context, splitTunnelingUrl()) },
            Modifier.padding(top = 4.dp),
            icon = ColituIcons.ArrowUpRightSquare,
        )
    }
}

@Composable
private fun AdBlockPage(c: ColituController, onBack: () -> Unit) {
    val loc = ColituLoc
    SubPage(loc["settings.adBlock"], onBack) {
        ColituGroup(
            { ToggleRow(loc["settings.adBlock"], loc["settings.adBlockShort"], ColituIcons.EyeSlash, c.adBlock, { c.setAdBlockEnabled(it) }) },
        )
        if (c.adBlock && c.adBlockPaused) {
            Spacer(Modifier.height(12.dp))
            CText(loc["settings.adBlockPaused"], ColituText.small, Modifier.padding(horizontal = 6.dp), color = ColituColors.warning)
        }
        Spacer(Modifier.height(14.dp))
        DetailText(loc["settings.adBlockHint"])
    }
}

/** Terms, privacy, version and updates, source code, and the data the app sends. */
@Composable
private fun AboutPage(c: ColituController, onBack: () -> Unit) {
    val loc = ColituLoc
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val version = loc.format("settings.version", "version" to "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
    SubPage(loc["settings.about"], onBack) {
        ColituGroup(
            { ColituGroupRow(loc["settings.terms"], icon = ColituIcons.Doc, onClick = { openWeb(context, "/legal/terms") }) },
            { ColituGroupRow(loc["settings.privacy"], icon = ColituIcons.LockShield, onClick = { openWeb(context, "/legal/privacy") }) },
            {
                if (!ColituUpdater.enabled) {
                    // Play and F-Droid update this build; there is nothing to check here.
                    ColituGroupRow("Colitu VPN", subtitle = version, icon = ColituIcons.Info)
                } else {
                    ColituGroupRow(
                        "Colitu VPN",
                        subtitle = "$version · ${loc["update.check"]}",
                        icon = ColituIcons.Info,
                        onClick = {
                            scope.launch {
                                // "Latest version" only when a fresh manifest says so; a stale or
                                // unverifiable one (a frozen download server) is said as such.
                                when (val result = ColituUpdater.checkResult(context.applicationContext)) {
                                    is ColituUpdater.CheckResult.Available -> ColituUpdater.offered = result.update
                                    ColituUpdater.CheckResult.Current -> c.showToast(loc["update.latest"], error = false)
                                    ColituUpdater.CheckResult.Unverifiable -> c.showToast(loc["update.unverified"], error = true)
                                    ColituUpdater.CheckResult.Failed -> c.showToast(loc["update.checkFailed"], error = true)
                                }
                            }
                        },
                    )
                }
            },
            // The app is GPL-3.0; on a TV openUrl shows the link as a QR code.
            { ColituGroupRow(loc["about.openSource"], subtitle = loc["about.openSourceHint"], icon = ColituIcons.Code, onClick = { openUrl(context, SOURCE_CODE_URL) }) },
        )

        ColituGroupHeader(loc["settings.dataPrivacy"])
        var statsOn by remember { mutableStateOf(ColituMetrics.enabled) }
        var surveysOn by remember { mutableStateOf(ColituSurveys.enabled) }
        ColituGroup(
            {
                ToggleRow(loc["metrics.title"], loc["metrics.short"], ColituIcons.Shield, statsOn, {
                    statsOn = it
                    ColituMetrics.enabled = it
                })
            },
            {
                ToggleRow(loc["survey.setting"], loc["survey.short"], ColituIcons.Chat, surveysOn, {
                    surveysOn = it
                    ColituSurveys.enabled = it
                })
            },
        )
        Spacer(Modifier.height(10.dp))
        CText(loc["metrics.hint"], ColituText.small, Modifier.padding(horizontal = 6.dp), color = ColituColors.dim)
        Spacer(Modifier.height(22.dp))
        CText(loc.format("brand.credit", "brand" to COMPANY_NAME), ColituText.small, Modifier.fillMaxWidth(), align = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        CText(loc["about.credits"], ColituText.small, Modifier.fillMaxWidth(), color = ColituColors.dim, align = TextAlign.Center)
    }
}

/** A page inside the tab: back button, title, content. */
@Composable
private fun SubPage(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    ShellScroll {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(ColituColors.surface2).pressable(onBack),
                contentAlignment = Alignment.Center,
            ) { ColituIcon(ColituIcons.ChevronLeft, ColituColors.text, 18.dp, description = ColituLoc["account.title"]) }
            Spacer(Modifier.width(10.dp))
            CText(title, ColituText.h1, Modifier.weight(1f), maxLines = 2)
        }
        Spacer(Modifier.height(16.dp))
        content()
    }
}

@Composable
private fun DetailText(text: String) {
    CText(text, ColituText.muted, Modifier.padding(horizontal = 6.dp))
}

/** Small "opens outside the app" mark at the end of a row. */
@Composable
private fun ExternalMark() {
    ColituIcon(ColituIcons.ArrowUpRightSquare, ColituColors.dim, 16.dp)
}

/**
 * Grouped row with a switch. [onOpen] (if set) opens a detail page from the
 * row; the switch still flips the setting. On a TV the row is the one focus
 * stop: it opens the page (which has its own switch) or flips the setting.
 */
@Composable
private fun ToggleRow(
    title: String,
    subtitle: String?,
    icon: ImageVector,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    value: String? = null,
    onOpen: (() -> Unit)? = null,
) {
    ColituGroupRow(
        title,
        subtitle = subtitle,
        icon = icon,
        value = value,
        valueColor = ColituColors.warning,
        onClick = onOpen ?: { onChange(!checked) },
        trailing = { ColituSwitch(checked, if (ColituTv.isTv) null else onChange) },
    )
}

private fun languageName(code: String): String = when (code) {
    "ru" -> "Русский"
    "tr" -> "Türkçe"
    "zh" -> "中文"
    else -> "English"
}

/** Language picker: one row per language, the current one ticked. */
@Composable
private fun LanguageDialog(onDismiss: () -> Unit) {
    val loc = ColituLoc
    Dialog(onDismissRequest = onDismiss) {
        val shape = RoundedCornerShape(ColituRadius.md)
        Column(
            Modifier
                .fillMaxWidth()
                .colituGlow(Color(0xB3000000), 20.dp, shape, 10.dp)
                .clip(shape)
                .background(Color(0xFF1B1B24))
                .border(1.dp, ColituColors.lineStrong, shape)
                .padding(start = 14.dp, top = 18.dp, end = 14.dp, bottom = 14.dp),
        ) {
            CText(loc["settings.language"], ColituText.h2, Modifier.fillMaxWidth(), align = TextAlign.Center)
            Spacer(Modifier.height(14.dp))
            ColituGroup(
                *ColituLoc.languages.map { code ->
                    @Composable {
                        ColituGroupRow(
                            languageName(code),
                            onClick = {
                                ColituLoc.setLanguage(code)
                                onDismiss()
                            },
                            trailing = {
                                if (code == loc.language) ColituIcon(ColituIcons.Check, ColituColors.lilac, 18.dp)
                                else Spacer(Modifier.size(18.dp))
                            },
                        )
                    }
                }.toTypedArray(),
            )
        }
    }
}

@Composable
private fun DeviceRow(device: ColituDevice, onActivate: () -> Unit, onRemove: () -> Unit) {
    val loc = ColituLoc
    val icon = when (device.platform?.lowercase()) {
        "windows", "linux" -> ColituIcons.Desktop
        "macos" -> ColituIcons.Laptop
        else -> ColituIcons.Phone
    }
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, top = 10.dp, end = 8.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(32.dp).clip(CircleShape).background(ColituColors.surface2),
            contentAlignment = Alignment.Center,
        ) { ColituIcon(icon, ColituColors.muted, 17.dp) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            // The name gets the full width; the badge sits on the second line.
            CText(device.name, ColituText.label, maxLines = 2)
            val lastSeen = device.lastActiveAt?.let { raw -> runCatching { Instant.parse(raw) }.getOrNull() }
            if (device.current || device.suspended || lastSeen != null) {
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (device.current) {
                        ColituBadge(loc["account.thisDevice"])
                        Spacer(Modifier.width(8.dp))
                    }
                    if (device.suspended) {
                        ColituBadge(loc["account.paused"], BadgeTone.Warning)
                        Spacer(Modifier.width(8.dp))
                    }
                    lastSeen?.let {
                        CText(loc.format("account.lastSeen", "date" to loc.date(it)), ColituText.small, maxLines = 1)
                    }
                }
            }
        }
        if (device.suspended) {
            ColituLinkButton(loc["account.activate"], onActivate)
        }
        Box(
            Modifier.size(40.dp).clip(CircleShape).pressable(onRemove),
            contentAlignment = Alignment.Center,
        ) { ColituIcon(ColituIcons.XCircleOutline, ColituColors.dim, 20.dp, description = loc["account.remove"]) }
    }
}

/** A phone (or tablet with a SIM slot); TVs and Wi-Fi tablets have no mobile data to fall back on. */
private fun hasMobileData(context: Context): Boolean =
    context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
