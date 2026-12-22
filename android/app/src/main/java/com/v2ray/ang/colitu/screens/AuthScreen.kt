package com.v2ray.ang.colitu.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.alpha
import com.v2ray.ang.colitu.design.ColituFlag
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.colitu.app.safeCall
import com.v2ray.ang.colitu.data.ColituInvite
import com.v2ray.ang.colitu.data.ColituUpsell
import com.v2ray.ang.colitu.design.CText
import com.v2ray.ang.colitu.design.ColituBackdrop
import com.v2ray.ang.colitu.design.ColituButton
import com.v2ray.ang.colitu.design.ColituButtonKind
import com.v2ray.ang.colitu.design.ColituCheck
import com.v2ray.ang.colitu.design.ColituDivider
import com.v2ray.ang.colitu.design.ColituColors
import com.v2ray.ang.colitu.design.ColituField
import com.v2ray.ang.colitu.design.ColituIcon
import com.v2ray.ang.colitu.design.ColituIcons
import com.v2ray.ang.colitu.design.ColituLinkButton
import com.v2ray.ang.colitu.design.ColituNotice
import com.v2ray.ang.colitu.design.ColituPanel
import com.v2ray.ang.colitu.design.ColituParticles
import com.v2ray.ang.colitu.design.ColituPill
import com.v2ray.ang.colitu.design.ColituProvider
import com.v2ray.ang.colitu.design.ColituProviderButton
import com.v2ray.ang.colitu.design.ColituSegment
import com.v2ray.ang.colitu.design.ColituText
import com.v2ray.ang.colitu.design.ColituTv
import com.v2ray.ang.colitu.design.ColituWordmark
import com.v2ray.ang.colitu.design.ParticleMode
import com.v2ray.ang.colitu.design.pressable
import com.v2ray.ang.colitu.l10n.ColituLoc
import com.v2ray.ang.colitu.l10n.colituErrorMessage
import com.v2ray.ang.colitu.repository.ColituAuthRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class AuthMode { Login, Register }

/** Sign-in step, as on colitu.com/login: choose a method, then e-mail + password or an e-mailed code. */
private enum class SignInMethod { Choose, Password, Code }

/** Input caps: RFC 5321 address length; passwords far above any real one. */
internal const val MAX_EMAIL_LENGTH = 254
internal const val MAX_PASSWORD_LENGTH = 256

private val emailPattern = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")

/**
 * Sign-in / sign-up: 3D globe hero, language picker and a tabbed form. A
 * successful sign-in is kept on the device until the user signs out.
 */
@Composable
fun AuthScreen(initialMessage: String?, register: Boolean, onSignedIn: () -> Unit, onVerify: () -> Unit, onMfa: () -> Unit = {}) {
    com.v2ray.ang.colitu.design.ColituSecureWindow()
    val loc = ColituLoc
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var mode by rememberSaveable { mutableStateOf(if (register) AuthMode.Register else AuthMode.Login) }
    var email by rememberSaveable { mutableStateOf("") }
    // Passwords stay out of the saved-instance-state Bundle.
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    var acceptTerms by rememberSaveable { mutableStateOf(false) }
    // Not saveable: a request does not survive the process, so a restored
    // "true" would leave the button spinning forever.
    var loading by remember { mutableStateOf(false) }
    var emailError by rememberSaveable { mutableStateOf<String?>(null) }
    var passwordError by rememberSaveable { mutableStateOf<String?>(null) }
    var repeatError by rememberSaveable { mutableStateOf<String?>(null) }
    var termsError by rememberSaveable { mutableStateOf<String?>(null) }
    var message by rememberSaveable { mutableStateOf(initialMessage) }
    // "Forgot password" replaces the form; a TV starts with the QR sign-in.
    var forgot by rememberSaveable { mutableStateOf(false) }
    var usePassword by rememberSaveable { mutableStateOf(register) }
    var method by rememberSaveable { mutableStateOf(SignInMethod.Choose) }
    // E-mailed code sign-in: the code field shows once a code was sent.
    var codeSent by rememberSaveable { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    // The address the code went to; the e-mail field may change afterwards.
    var codeEmail by rememberSaveable { mutableStateOf("") }
    var codeError by rememberSaveable { mutableStateOf<String?>(null) }
    // Optional invite code: collapsed behind a link unless an invite link brought one.
    var inviteCode by rememberSaveable { mutableStateOf(ColituInvite.pending.orEmpty()) }
    var inviteOpen by rememberSaveable { mutableStateOf(ColituInvite.pending != null) }
    val linkedInvite = ColituInvite.pending
    // An invite link opened while this screen is up (or before it): prefill and show the sign-up tab.
    LaunchedEffect(linkedInvite) {
        if (linkedInvite != null) {
            inviteCode = linkedInvite
            inviteOpen = true
            mode = AuthMode.Register
        }
    }
    // Browser sign-in (Google / Telegram): waiting flag survives screen changes; the activity posts the outcome.
    val webOpen by ColituAuthRepository.browserSignInWaiting.collectAsState()
    val webFinishing by ColituAuthRepository.browserSignInFinishing.collectAsState()
    val webWaiting = webOpen || webFinishing
    LaunchedEffect(Unit) {
        // The process may have died while the browser was in front: resume the wait if still valid.
        if (ColituAuthRepository.hasPendingBrowserSignIn()) ColituAuthRepository.browserSignInWaiting.value = true
        else ColituAuthRepository.browserSignInWaiting.value = false
        ColituAuthRepository.browserSignInResult.collect { result ->
            if (result == null) return@collect
            ColituAuthRepository.browserSignInResult.value = null
            result.fold(
                onSuccess = { onSignedIn() },
                onFailure = {
                    if (it.message == ColituAuthRepository.EMAIL_NOT_VERIFIED) onVerify()
                    else if (it.message == ColituAuthRepository.MFA_REQUIRED && ColituAuthRepository.pendingMfa != null) onMfa()
                    else message = colituErrorMessage(it.message, signingIn = true)
                },
            )
        }
    }
    val isRegister = mode == AuthMode.Register
    val title = when {
        forgot -> loc["reset.title"]
        isRegister -> loc["auth.registerTitle"]
        else -> loc["auth.login"]
    }
    val subtitle = when {
        forgot -> loc["reset.heroSub"]
        isRegister -> loc["auth.registerSub"]
        else -> loc["auth.loginSub"]
    }

    fun validate(): Boolean {
        emailError = if (emailPattern.matches(email.trim())) null else loc["auth.err.email"]
        // The 10-character rule applies when a password is chosen; signing in
        // only needs one, the server decides whether it is right.
        passwordError = when {
            isRegister && password.length < 10 -> loc["auth.err.password"]
            !isRegister && password.isEmpty() -> loc["auth.err.passwordEmpty"]
            else -> null
        }
        repeatError = null
        termsError = null
        if (isRegister) {
            if (repeat != password) repeatError = loc["auth.err.mismatch"]
            if (!acceptTerms) termsError = loc["auth.err.terms"]
        }
        return emailError == null && passwordError == null && repeatError == null && termsError == null
    }

    fun submit() {
        if (loading || webFinishing || !validate()) return
        focus.clearFocus()
        loading = true
        message = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                safeCall {
                    if (isRegister) ColituAuthRepository.register(email.trim(), password, inviteCode)
                    else ColituAuthRepository.login(email.trim(), password)
                }
            }
            loading = false
            // The account exists now (signed in, or waiting for its e-mail code): the code is spent.
            if (isRegister && (result.isSuccess || result.exceptionOrNull()?.message == ColituAuthRepository.EMAIL_NOT_VERIFIED)) {
                ColituInvite.clear()
            }
            result.fold(
                onSuccess = { onSignedIn() },
                onFailure = {
                    // The account exists but must confirm its e-mail: the code screen takes over.
                    if (it.message == ColituAuthRepository.EMAIL_NOT_VERIFIED) onVerify()
                    else if (it.message == ColituAuthRepository.MFA_REQUIRED && ColituAuthRepository.pendingMfa != null) onMfa()
                    else message = colituErrorMessage(it.message, signingIn = true)
                },
            )
        }
    }

    fun startWeb(provider: String) {
        if (loading) return
        message = null
        ColituAuthRepository.startBrowserSignIn(provider, inviteCode)?.let { openUrl(context, it) }
    }

    fun handle(result: Result<*>) {
        result.fold(
            onSuccess = { onSignedIn() },
            onFailure = {
                if (it.message == ColituAuthRepository.EMAIL_NOT_VERIFIED) onVerify()
                else if (it.message == ColituAuthRepository.MFA_REQUIRED && ColituAuthRepository.pendingMfa != null) onMfa()
                else message = colituErrorMessage(it.message, signingIn = true)
            },
        )
    }

    fun sendCode() {
        if (loading || webFinishing) return
        emailError = if (emailPattern.matches(email.trim())) null else loc["auth.err.email"]
        if (emailError != null) return
        focus.clearFocus()
        loading = true
        message = null
        val address = email.trim()
        scope.launch {
            val result = withContext(Dispatchers.IO) { safeCall { ColituAuthRepository.requestSignInCode(address) } }
            loading = false
            result.fold(
                onSuccess = { codeEmail = address; codeSent = true; code = ""; codeError = null },
                onFailure = { message = colituErrorMessage(it.message, signingIn = true) },
            )
        }
    }

    fun verifyCode() {
        if (loading) return
        if (code.length != 6) {
            codeError = loc["auth.code.err"]
            return
        }
        focus.clearFocus()
        loading = true
        message = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                safeCall { ColituAuthRepository.signInWithCode(codeEmail, code, inviteCode) }
            }
            loading = false
            if (result.isFailure) code = ""
            handle(result)
        }
    }

    fun setMethod(value: SignInMethod) {
        method = value
        // A code belongs to the address it was sent to.
        if (codeSent && codeEmail != email.trim()) {
            codeSent = false
            code = ""
        }
        message = null
        emailError = null
        passwordError = null
        codeError = null
    }

    fun setMode(value: AuthMode) {
        if (mode == value) return
        mode = value
        message = null
        emailError = null
        passwordError = null
        repeatError = null
        termsError = null
    }

    // System back walks the steps back instead of closing the app.
    androidx.activity.compose.BackHandler(enabled = !loading && (forgot || isRegister || method != SignInMethod.Choose)) {
        when {
            forgot -> forgot = false
            isRegister -> setMode(AuthMode.Login)
            else -> setMethod(SignInMethod.Choose)
        }
    }

    // Sign-in methods, as on colitu.com/login: pick one first, then its step.
    // Not on a TV: it has no browser that could bring the answer back; it has its own QR sign-in.
    val providers: @Composable () -> Unit = {
        if (ColituTv.isTv) {
            Unit
        } else if (webFinishing) {
            CText(loc["auth.web.finishing"], ColituText.muted, Modifier.fillMaxWidth(), align = TextAlign.Center)
        } else if (webWaiting) {
            CText(loc["auth.web.waiting"], ColituText.muted, Modifier.fillMaxWidth(), align = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                ColituLinkButton(loc["auth.web.cancel"], { ColituAuthRepository.cancelBrowserSignIn() })
            }
        } else {
            ColituProviderButton(loc["auth.web.google"], if (loading) null else ({ startWeb("google") }), ColituProvider.Google)
            Spacer(Modifier.height(10.dp))
            ColituProviderButton(loc["auth.web.telegram"], if (loading) null else ({ startWeb("telegram") }), ColituProvider.Telegram)
        }
    }
    val notice: @Composable () -> Unit = {
        message?.let {
            Spacer(Modifier.height(16.dp))
            ColituNotice(it)
            // Device limit at sign-in: Premium allows more devices. Only
            // where the build may link to the website (not the Play build,
            // which sells in the app after sign-in).
            if (it == loc["err.deviceLimit"] && upsellRoute == ColituUpsell.Route.Web) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    ColituLinkButton(loc["upsell.moreDevices"], { openUrl(context, PRICING_URL) }, icon = ColituIcons.ArrowUpRightSquare)
                }
            }
        }
    }
    val back: @Composable () -> Unit = {
        ColituLinkButton("← " + loc["auth.method.back"], if (loading) null else ({ setMethod(SignInMethod.Choose) }))
        Spacer(Modifier.height(10.dp))
    }
    val emailField: @Composable (ImeAction, (() -> Unit)?) -> Unit = { ime, onDone ->
        ColituField(
            value = email,
            onChange = { email = it.take(MAX_EMAIL_LENGTH) },
            label = loc["auth.email"],
            hint = loc["auth.emailHint"],
            keyboardType = KeyboardType.Email,
            imeAction = ime,
            onSubmit = onDone,
            prefix = ColituIcons.Mail,
            error = emailError,
            enabled = !loading,
        )
    }
    val passwordField: @Composable () -> Unit = {
        ColituField(
            value = password,
            onChange = { password = it.take(MAX_PASSWORD_LENGTH) },
            label = loc["auth.password"],
            hint = loc["auth.passwordHint"],
            password = !showPassword,
            keyboardType = KeyboardType.Password,
            imeAction = if (isRegister) ImeAction.Next else ImeAction.Done,
            onSubmit = if (isRegister) null else ({ submit() }),
            prefix = ColituIcons.Lock,
            error = passwordError,
            enabled = !loading,
            suffix = {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).pressable({ showPassword = !showPassword }),
                    contentAlignment = Alignment.Center,
                ) {
                    ColituIcon(
                        if (showPassword) ColituIcons.EyeSlash else ColituIcons.Eye,
                        ColituColors.dim,
                        20.dp,
                        description = loc["auth.show"],
                    )
                }
            },
        )
    }
    // Two lines, centred: "New to Colitu?" over its link, so long translations never clip.
    val switchLine: @Composable (String, String, () -> Unit) -> Unit = { text, link, onClick ->
        Spacer(Modifier.height(18.dp))
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            CText(text, ColituText.small, align = TextAlign.Center)
            ColituLinkButton(link, if (loading) null else onClick)
        }
    }

    val form: @Composable () -> Unit = {
        if (forgot) {
            PasswordResetPanel(email, onBack = { forgot = false }, onSignedIn = onSignedIn, onVerify = onVerify, onMfa = onMfa)
        } else if (ColituTv.isTv && !usePassword) {
            TvLinkPanel(onSignedIn = onSignedIn, onVerify = onVerify, onUsePassword = { usePassword = true })
        } else Box(Modifier.fillMaxWidth()) {
            Column {
                if (isRegister) {
                    providers()
                    if (!webWaiting) {
                        if (!ColituTv.isTv) {
                            Spacer(Modifier.height(16.dp))
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                ColituDivider(Modifier.weight(1f))
                                CText(loc["auth.web.or"], ColituText.small, Modifier.padding(horizontal = 12.dp))
                                ColituDivider(Modifier.weight(1f))
                            }
                            Spacer(Modifier.height(16.dp))
                        }
                        emailField(ImeAction.Next, null)
                        CText(loc["auth.registerHint"], ColituText.small, Modifier.fillMaxWidth().padding(top = 6.dp, start = 4.dp))
                        Spacer(Modifier.height(14.dp))
                        passwordField()
                        Spacer(Modifier.height(14.dp))
                        ColituField(
                            value = repeat,
                            onChange = { repeat = it.take(MAX_PASSWORD_LENGTH) },
                            label = loc["auth.passwordRepeat"],
                            password = !showPassword,
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done,
                            onSubmit = { submit() },
                            prefix = ColituIcons.Lock,
                            error = repeatError,
                            enabled = !loading,
                        )
                        Spacer(Modifier.height(10.dp))
                        if (inviteOpen) {
                            ColituField(
                                value = inviteCode,
                                onChange = { inviteCode = ColituInvite.sanitize(it) },
                                label = loc["auth.inviteLabel"],
                                hint = "ABC123",
                                imeAction = ImeAction.Done,
                                onSubmit = { submit() },
                                prefix = ColituIcons.Gift,
                                enabled = !loading,
                            )
                            if (linkedInvite != null && ColituInvite.normalize(inviteCode) != null) {
                                CText(loc["auth.inviteNote"], ColituText.small, Modifier.fillMaxWidth().padding(top = 6.dp, start = 4.dp))
                            }
                            // A code that arrived through a link is kept on the phone until used: it can be dropped before signing up.
                            if (linkedInvite != null) {
                                ColituLinkButton(loc["auth.inviteClear"], if (loading) null else ({
                                    ColituInvite.clear()
                                    inviteCode = ""
                                }))
                            }
                        } else {
                            ColituLinkButton(loc["auth.inviteLink"], if (loading) null else ({ inviteOpen = true }))
                        }
                        Spacer(Modifier.height(10.dp))
                        ColituCheck(acceptTerms, {
                            acceptTerms = it
                            termsError = null
                        }) {
                            CText(loc["auth.terms"], ColituText.muted.copy(fontSize = 13.5.sp))
                        }
                        termsError?.let {
                            CText(it, ColituText.small, Modifier.padding(top = 6.dp, start = 32.dp), color = ColituColors.danger)
                        }
                    }
                    notice()
                    if (!webWaiting) {
                        Spacer(Modifier.height(20.dp))
                        ColituButton(loc["auth.submitRegister"], { submit() }, loading = loading)
                    }
                    switchLine(loc["auth.have"], loc["auth.submitLogin"]) { setMode(AuthMode.Login) }
                } else when (method) {
                    SignInMethod.Choose -> {
                        providers()
                        if (!webWaiting) {
                            Spacer(Modifier.height(10.dp))
                            ColituProviderButton(loc["auth.method.code"], if (loading) null else ({ setMethod(SignInMethod.Code) }), ColituProvider.Plain, icon = ColituIcons.Mail)
                            Spacer(Modifier.height(10.dp))
                            ColituProviderButton(loc["auth.method.password"], if (loading) null else ({ setMethod(SignInMethod.Password) }), ColituProvider.Plain, icon = ColituIcons.Lock)
                        }
                        notice()
                        switchLine(loc["auth.new"], loc["auth.newLink"]) { setMode(AuthMode.Register) }
                    }
                    SignInMethod.Password -> {
                        back()
                        emailField(ImeAction.Next, null)
                        Spacer(Modifier.height(14.dp))
                        passwordField()
                        Box(Modifier.fillMaxWidth().padding(top = 4.dp), contentAlignment = Alignment.CenterEnd) {
                            ColituLinkButton(loc["auth.forgot"], if (loading) null else ({
                                message = null
                                forgot = true
                            }))
                        }
                        notice()
                        Spacer(Modifier.height(20.dp))
                        ColituButton(loc["auth.submitLogin"], { submit() }, loading = loading)
                        Spacer(Modifier.height(12.dp))
                        CText(loc["auth.remember"], ColituText.small, Modifier.fillMaxWidth(), align = TextAlign.Center)
                        Spacer(Modifier.height(4.dp))
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            ColituLinkButton(loc["auth.code.instead"], if (loading) null else ({ setMethod(SignInMethod.Code) }))
                        }
                    }
                    SignInMethod.Code -> {
                        back()
                        if (!codeSent) {
                            emailField(ImeAction.Done) { sendCode() }
                            CText(loc["auth.code.hint"], ColituText.small, Modifier.fillMaxWidth().padding(top = 6.dp, start = 4.dp))
                            notice()
                            Spacer(Modifier.height(20.dp))
                            ColituButton(loc["auth.code.send"], { sendCode() }, loading = loading)
                        } else {
                            CText(loc.format("reset.sent", "email" to codeEmail), ColituText.muted, Modifier.fillMaxWidth())
                            Spacer(Modifier.height(14.dp))
                            ColituField(
                                value = code,
                                onChange = { value -> code = value.filter { it.isDigit() }.take(6); codeError = null },
                                label = loc["auth.code.label"],
                                hint = "123456",
                                keyboardType = KeyboardType.NumberPassword,
                                imeAction = ImeAction.Done,
                                onSubmit = { verifyCode() },
                                prefix = ColituIcons.Lock,
                                error = codeError,
                                enabled = !loading,
                            )
                            notice()
                            Spacer(Modifier.height(20.dp))
                            ColituButton(loc["auth.submitLogin"], { verifyCode() }, loading = loading)
                            Spacer(Modifier.height(8.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                ColituLinkButton(loc["auth.code.changeEmail"], if (loading) null else ({ codeSent = false; code = ""; message = null }))
                                ColituLinkButton(loc["auth.code.resend"], if (loading) null else ({ sendCode() }))
                            }
                        }
                    }
                }
                if (ColituTv.isTv) {
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        ColituLinkButton(loc["tvlink.useQr"], { usePassword = false; message = null }, icon = ColituIcons.QrScan)
                    }
                }
            }
        }
    }

    val links: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally)) {
            ColituLinkButton(loc["settings.terms"], { openWeb(context, "/legal/terms") })
            ColituLinkButton(loc["settings.privacy"], { openWeb(context, "/legal/privacy") })
            ColituLinkButton(loc["settings.website"], { openWeb(context, "") })
        }
    }

    if (ColituTv.isTv) {
        TvAuthLayout(title, subtitle, form, links)
        return
    }

    // Phone: as plain as colitu.com/login. The logo and the methods sit in the
    // middle of the screen (no "Sign in" heading); flags and the quiet footer at
    // the bottom. A long form (sign-up, open keyboard) scrolls instead.
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().background(AuthBackground)) {
        val screen = maxHeight
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = screen)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(start = 24.dp, top = 8.dp, end = 24.dp, bottom = 16.dp),
        ) {
            Spacer(Modifier.weight(1f).heightIn(min = 24.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { ColituWordmark(height = 18.dp) }
            Spacer(Modifier.height(40.dp))
            if (isRegister || forgot) {
                CText(title, ColituText.display.copy(fontSize = 26.sp, lineHeight = 30.sp), Modifier.fillMaxWidth(), align = TextAlign.Center)
                Spacer(Modifier.height(22.dp))
            }
            form()
            Spacer(Modifier.weight(1f).heightIn(min = 32.dp))
            LanguageFlags()
            Spacer(Modifier.height(18.dp))
            CText(loc["auth.noLogs"], ColituText.small, Modifier.fillMaxWidth(), align = TextAlign.Center, color = AuthFooter)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
                ColituLinkButton(loc["settings.terms"], { openWeb(context, "/legal/terms") }, color = AuthFooter)
                ColituLinkButton(loc["settings.privacy"], { openWeb(context, "/legal/privacy") }, color = AuthFooter)
                ColituLinkButton(loc["settings.website"], { openWeb(context, "") }, color = AuthFooter)
            }
        }
    }
}

/** Language picker as round flags; the chosen one is ringed, the others dimmed. */
@Composable
private fun LanguageFlags() {
    val current = ColituLoc.language
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally)) {
        for (language in ColituLoc.languages) {
            val selected = language == current
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .then(if (selected) Modifier.border(2.dp, ColituColors.lilac, CircleShape) else Modifier)
                    .pressable({ ColituLoc.setLanguage(language) })
                    .alpha(if (selected) 1f else 0.55f),
                contentAlignment = Alignment.Center,
            ) {
                ColituFlag(LANGUAGE_FLAG[language] ?: language, size = 30.dp)
            }
        }
    }
}

private val LANGUAGE_FLAG = mapOf("ru" to "ru", "tr" to "tr", "en" to "gb", "zh" to "cn")

/** colitu.com/login (au-v2): near-black page, dim footer. */
private val AuthBackground = androidx.compose.ui.graphics.Color(0xFF07080C)
private val AuthFooter = androidx.compose.ui.graphics.Color(0xFF6F7384)

/** TV sign-in: brand and language on the left, the form on the right. */
@Composable
private fun TvAuthLayout(title: String, subtitle: String, form: @Composable () -> Unit, links: @Composable () -> Unit) {
    val loc = ColituLoc
    ColituBackdrop {
        Row(Modifier.fillMaxSize().padding(start = 48.dp, top = 28.dp, end = 48.dp, bottom = 20.dp)) {
            Column(
                Modifier.weight(1f).fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                ColituWordmark(height = 18.dp)
                Spacer(Modifier.height(8.dp))
                ColituParticles(mode = ParticleMode.Sphere, size = 190.dp, energy = 0.5f)
                ColituPill(loc["auth.kicker"], kicker = true)
                Spacer(Modifier.height(12.dp))
                CText(title, ColituText.display.copy(fontSize = 30.sp, lineHeight = 34.sp), align = TextAlign.Center)
                Spacer(Modifier.height(6.dp))
                CText(subtitle, ColituText.muted, align = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                Box(Modifier.width(260.dp)) {
                    ColituSegment(ColituLoc.languages, loc.language, { ColituLoc.setLanguage(it) }, { if (it == "zh") "中文" else it.uppercase() }, height = 38.dp)
                }
            }
            Spacer(Modifier.width(36.dp))
            Column(Modifier.width(520.dp).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) {
                form()
                Spacer(Modifier.height(12.dp))
                links()
            }
        }
    }
}
