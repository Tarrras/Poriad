package app.poruch.android.feature.account

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.poruch.android.R
import app.poruch.android.navigation.AuthReason
import app.poruch.android.ui.*
import app.poruch.domain.AccountRules
import app.poruch.domain.EventCategory
import kotlinx.coroutines.delay

private enum class AuthStep { EMAIL, CODE, PASSWORD, RESET, SENT, AGE, NAME, DONE }

// Квиток лише там, де в нього є що вписати: код або вже відбутий вхід.
private val TICKET = setOf(AuthStep.CODE, AuthStep.AGE, AuthStep.NAME, AuthStep.DONE)
private val SIGNED = setOf(AuthStep.AGE, AuthStep.NAME, AuthStep.DONE)

private fun AuthState.step() = when {
    sent -> AuthStep.SENT
    resetting -> AuthStep.RESET
    askAdult -> AuthStep.AGE
    askName -> AuthStep.NAME
    finished -> AuthStep.DONE
    passwordMode -> AuthStep.PASSWORD
    awaitingCode != null -> AuthStep.CODE
    else -> AuthStep.EMAIL
}

private val PALE = Color(0xFFB5AA97)
private val TEAR = CubicBezierEasing(0.5f, 0f, 0.9f, 0.4f)
private val SLAM = CubicBezierEasing(0.55f, 0f, 0.8f, 0.3f)
private val PRINT = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

@Composable
fun AuthScreen(state: AuthState, onIntent: (AuthIntent) -> Unit) {
    val colors = Poruch.colors
    val reduced = Poruch.reducedMotion
    BackHandler { onIntent(AuthIntent.Back) }
    val step = state.step()
    var shown by remember { mutableStateOf<AuthStep?>(null) }
    var torn by remember { mutableStateOf(false) }
    var stamped by remember { mutableStateOf(false) }
    LaunchedEffect(step) {
        val from = shown
        torn = false
        when {
            // Вдалий код: корінець відривається, падає штамп «Ви з нами», і лише тоді наступний крок.
            step in SIGNED && from == AuthStep.CODE -> if (!reduced) { torn = true; delay(380); stamped = true; delay(920); torn = false }
            // Google чи пароль: квиток друкується одразу на наступному кроці, штамп — коли друк закінчено.
            step in SIGNED && from !in SIGNED -> { shown = step; if (!reduced) delay(600) }
            step !in SIGNED -> stamped = false
        }
        if (step in SIGNED) stamped = true
        shown = step
    }
    val current = shown ?: step
    val codeField = remember { FocusRequester() }
    Box(Modifier.fillMaxSize().background(colors.canvas)) {
        Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 40.dp)) {
            Box(Modifier.statusBarsPadding().padding(start = Spacing.page, top = Spacing.md)) {
                val closes = current == AuthStep.EMAIL
                ChromeButton(
                    if (closes) PoruchIcons.close else PoruchIcons.chevronLeft,
                    stringResource(if (closes) R.string.close else R.string.back),
                    { onIntent(AuthIntent.Back) }
                )
            }
            if (current in TICKET) {
                val coding = current == AuthStep.CODE
                val name = state.name.trim()
                val (kicker, title, body) = when (current) {
                    AuthStep.CODE -> Triple(
                        stringResource(R.string.auth_code_field), stringResource(R.string.auth_check_mail),
                        stringResource(R.string.auth_code_sent, state.awaitingCode.orEmpty())
                    )
                    AuthStep.AGE -> Triple(
                        stringResource(R.string.auth_birth_date_title), stringResource(R.string.auth_birth_date_title),
                        stringResource(R.string.auth_adult_subtitle)
                    )
                    AuthStep.NAME -> Triple(
                        stringResource(R.string.auth_name_kicker), name.ifEmpty { stringResource(R.string.auth_name_title) },
                        stringResource(R.string.auth_name_body)
                    )
                    else -> Triple(
                        stringResource(R.string.apply),
                        if (name.isNotEmpty()) stringResource(R.string.auth_done_title, name) else stringResource(R.string.msg_signed_in),
                        stringResource(R.string.auth_done_body)
                    )
                }
                AuthTicket(
                    kicker, title, body, Modifier.padding(top = 14.dp),
                    titlePale = current == AuthStep.NAME && name.isEmpty(), torn = torn, stamp = stamped, shake = state.codeError,
                    overlay = { if (coding) CodeField(state, codeField, onIntent) }
                ) {
                    when (current) {
                        AuthStep.CODE -> CodeCells(state.code, active = true)
                        AuthStep.AGE -> StubGlyph(PoruchIcons.person, stringResource(R.string.age_badge_from, ADULT_AGE))
                        AuthStep.NAME -> StubGlyph(PoruchIcons.person, stringResource(R.string.auth_name_stub))
                        else -> StubGlyph(PoruchIcons.check, stringResource(R.string.account_title))
                    }
                }
            } else {
                val (title, subtitle) = when (current) {
                    AuthStep.PASSWORD -> stringResource(R.string.auth_password_link) to stringResource(R.string.auth_password_note)
                    AuthStep.RESET -> stringResource(R.string.auth_reset_title) to stringResource(R.string.auth_reset_body)
                    AuthStep.SENT -> stringResource(R.string.auth_sent_title) to stringResource(R.string.msg_recovery_sent)
                    else -> stringResource(R.string.auth_welcome) to reasonText(state.reason)
                }
                AuthHeader(title, subtitle, Modifier.padding(top = 16.dp))
            }
            Column(Modifier.padding(horizontal = 16.dp).padding(top = 22.dp)) {
                when (current) {
                    AuthStep.EMAIL -> EmailStep(state, onIntent)
                    AuthStep.CODE -> CodeStep(state, onIntent)
                    AuthStep.PASSWORD -> PasswordStep(state, onIntent)
                    AuthStep.RESET -> ResetStep(state, onIntent)
                    AuthStep.SENT -> MainButton(stringResource(R.string.auth_reset_back), { onIntent(AuthIntent.ShowReset(false)) })
                    AuthStep.AGE -> AgeStep(state, onIntent)
                    AuthStep.NAME -> NameStep(state, onIntent)
                    AuthStep.DONE -> MainButton(stringResource(R.string.next), { onIntent(AuthIntent.Continue) })
                }
            }
        }
        StatusBarBand()
    }
}

/** Заголовок кроків без квитка: пошта, пароль, відновлення, новий пароль. */
@Composable
internal fun AuthHeader(title: String, subtitle: String, modifier: Modifier = Modifier) {
    val colors = Poruch.colors
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp).semantics(mergeDescendants = true) { heading() }) {
        Text(title, style = heavy(40f, 38f, -0.8f), color = colors.ink)
        Text(subtitle, Modifier.padding(top = 12.dp), fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, color = colors.inkSecondary)
    }
}

@Composable
private fun reasonText(reason: AuthReason) = stringResource(
    when (reason) {
        AuthReason.CREATE -> R.string.auth_subtitle_publish
        AuthReason.JOIN -> R.string.auth_reason_join
        AuthReason.FOLLOW -> R.string.auth_reason_follow
        AuthReason.COMPANY -> R.string.auth_reason_company
        AuthReason.GENERAL -> R.string.auth_guest_note
    }
)

@Composable
internal fun RowScope.StubGlyph(icon: ImageVector, label: String) {
    val print = genrePrint(EventCategory.MUSIC)
    Icon(icon, null, Modifier.size(40.dp), tint = print)
    Text(label, style = heavy(24f).copy(letterSpacing = 0.5.sp), color = print)
}

/**
 * Фіолетовий квиток кроків коду, віку, імені й «Готово»: зверху кікер, заголовок і пояснення, знизу корінець.
 * Щойно зʼявляється, друкується зверху вниз. [torn] — корінець відривається, [stamp] — падає штамп «Ви з нами»,
 * [shake] — квиток тремтить (хибний код).
 */
@Composable
internal fun AuthTicket(
    kicker: String, title: String, body: String, modifier: Modifier = Modifier,
    titlePale: Boolean = false, torn: Boolean = false, stamp: Boolean = false, shake: Boolean = false,
    overlay: @Composable BoxScope.() -> Unit = {},
    stub: @Composable RowScope.() -> Unit
) {
    val reduced = Poruch.reducedMotion
    val paint = genrePaint(EventCategory.MUSIC)
    val print = genrePrint(EventCategory.MUSIC)
    val shakeX = remember { Animatable(0f) }
    LaunchedEffect(shake) {
        if (shake && !reduced) shakeX.animateTo(0f, keyframes { durationMillis = 400; -6f at 80; 6f at 160; -6f at 240; 6f at 320 })
    }
    val tear by animateFloatAsState(if (torn) 1f else 0f, if (torn && !reduced) tween(500, easing = TEAR) else snap(), label = "tear")
    val drop = remember { Animatable(0f) }
    val still = reduced || LocalInspectionMode.current
    val printed = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) { printed.animateTo(1f, tween(550, easing = PRINT)) }
    LaunchedEffect(stamp) {
        when {
            !stamp -> drop.snapTo(0f)
            reduced -> drop.snapTo(1f)
            else -> drop.animateTo(1f, tween(280, easing = SLAM))
        }
    }
    Box(modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Column(
            Modifier
                .graphicsLayer {
                    translationX = shakeX.value.dp.toPx()
                    translationY = (-14).dp.toPx() * (1f - printed.value)
                    alpha = 0.5f + 0.5f * printed.value
                }
                .drawWithContent { clipRect(bottom = size.height * printed.value) { this@drawWithContent.drawContent() } }
        ) {
            Column(
                Modifier.fillMaxWidth().clip(HalfTicket(top = true)).background(Paper.face)
                    .semantics(mergeDescendants = true) { heading() }
                    .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 22.dp)
            ) {
                Text(
                    kicker.uppercase(), Modifier.background(paint, RoundedCornerShape(6.dp)).padding(start = 8.dp, end = 8.dp, top = 5.dp, bottom = 4.dp),
                    style = stubWord(13f, print).copy(letterSpacing = 0.8.sp)
                )
                Text(title, Modifier.padding(top = 12.dp), style = heavy(40f, 38f, -0.8f), color = if (titlePale) PALE else Paper.print)
                Text(body, Modifier.padding(top = 10.dp), fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, color = Paper.note)
            }
            Box(
                Modifier.fillMaxWidth()
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(1f, 0f)
                        translationX = 18.dp.toPx() * tear; translationY = 90.dp.toPx() * tear
                        rotationZ = 9f * tear; alpha = 1f - tear
                    }
                    .clip(HalfTicket(top = false)).background(paint)
                    .drawBehind { dots(Paper.face, Offset(13.dp.toPx(), 1.5.dp.toPx()), Offset(size.width - 13.dp.toPx(), 1.5.dp.toPx())) }
                    .heightIn(min = 118.dp)
            ) {
                Row(
                    Modifier.matchParentSize().clearAndSetSemantics { }.padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    content = stub
                )
                Spacer(Modifier.height(118.dp))
                overlay()
            }
        }
        Text(
            stringResource(R.string.account_title).uppercase(),
            Modifier.align(Alignment.TopEnd).padding(top = 18.dp, end = 18.dp)
                .graphicsLayer {
                    val s = 2.4f - 1.4f * drop.value
                    scaleX = s; scaleY = s; rotationZ = -8f; alpha = (drop.value * 2.4f).coerceAtMost(1f)
                }
                .clearAndSetSemantics { }
                .border(1.5.dp, Paper.print, RoundedCornerShape(8.dp)).padding(2.dp)
                .background(Paper.face.copy(alpha = 0.7f), RoundedCornerShape(5.dp)).border(2.5.dp, Paper.print, RoundedCornerShape(5.dp))
                .padding(start = 9.dp, end = 9.dp, top = 6.dp, bottom = 5.dp),
            style = stubWord(17f, Paper.print).copy(letterSpacing = 1.2.sp), maxLines = 1
        )
    }
}

/** Половина квитка: заокруглені кути з одного боку, півкола вирізу — на лінії відриву. */
private class HalfTicket(private val top: Boolean) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        val r = CornerRadius(26.dp.toPx())
        val rect = size.toRect()
        val body = Path().apply {
            addRoundRect(if (top) RoundRect(rect, topLeft = r, topRight = r) else RoundRect(rect, bottomLeft = r, bottomRight = r))
        }
        val y = if (top) size.height else 0f
        val notch = 13.dp.toPx()
        val cuts = Path().apply { addOval(Rect(Offset(0f, y), notch)); addOval(Rect(Offset(size.width, y), notch)) }
        Outline.Generic(Path.combine(PathOperation.Difference, body, cuts))
    }
}

@Composable
private fun RowScope.CodeCells(code: String, active: Boolean) {
    val reduced = Poruch.reducedMotion
    Text("№", style = xheavy(22f), color = Paper.face.copy(alpha = 0.8f))
    // Вісім клітинок мають влізти в корінець на 360 dp: свій тісніший ряд, цифри без масштабу шрифту (код читає поле).
    val digitSize = 30f / LocalDensity.current.fontScale
    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)) { repeat(AccountRules.CODE_DIGITS) { i ->
        val digit = code.getOrNull(i)
        val on = active && i == code.length
        val lift by animateDpAsState(if (on) (-3).dp else 0.dp, if (reduced) snap() else tween(300, easing = Motion.springy), label = "cell")
        val shape = RoundedCornerShape(10.dp)
        Box(
            Modifier.weight(1f).widthIn(max = 40.dp).height(56.dp).offset(y = lift).clip(shape)
                .background(Paper.face.copy(alpha = if (digit != null) 1f else if (on) 0.35f else 0.18f))
                .then(if (digit == null) Modifier.border(2.dp, Paper.face.copy(alpha = if (on) 1f else 0.45f), shape) else Modifier),
            contentAlignment = Alignment.Center
        ) { if (digit != null) Text(digit.toString(), style = xheavy(digitSize), color = Paper.print, maxLines = 1) }
    } }
}

// Невидиме поле поверх комірок: автозаповнення коду з листа (ContentType.SmsOtpCode), на останній клітинці вхід іде сам.
@Composable
private fun BoxScope.CodeField(state: AuthState, focus: FocusRequester, onIntent: (AuthIntent) -> Unit) {
    val label = stringResource(R.string.auth_code_field)
    LaunchedEffect(state.awaitingCode) { runCatching { focus.requestFocus() } }
    BasicTextField(
        state.code, { onIntent(AuthIntent.SetCode(it)) },
        Modifier.matchParentSize().alpha(0f).focusRequester(focus)
            .semantics { contentDescription = label; contentType = ContentType.SmsOtpCode },
        enabled = !state.mutating,
        singleLine = true,
        cursorBrush = SolidColor(Color.Transparent),
        // Number, а не NumberPassword: у полі пароля Gboard не пропонує вставку коду з буфера.
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { if (state.canVerify && !state.mutating) onIntent(AuthIntent.VerifyCode) })
    )
}

@Composable
private fun MainButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, loading: Boolean = false) =
    PrimaryButton(text, onClick, modifier.fillMaxWidth(), enabled = enabled, loading = loading, tone = Poruch.colors.ink)

@Composable
private fun LinkButton(text: String, onClick: () -> Unit, enabled: Boolean = true, ink: Color = Poruch.colors.ink) =
    Box(
        Modifier.fillMaxWidth().heightIn(min = 46.dp).pressable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(text, style = heavy(18f), color = ink, textAlign = TextAlign.Center) }

// Перший крок вміщається без прокрутки (844 dp), тож згоду видно до будь-якого тапу.
@Composable
private fun EmailStep(state: AuthState, onIntent: (AuthIntent) -> Unit) {
    Column {
        if (state.googleAvailable) {
            ProviderButton(
                painterResource(R.drawable.ic_google), stringResource(R.string.continue_with_google),
                { onIntent(AuthIntent.SignInWithGoogle) }, enabled = !state.mutating
            )
            OrDivider(stringResource(R.string.auth_or_email))
        }
        // Без автофокусу: клавіатура закрила б Google і згоду.
        LabelledField(
            stringResource(R.string.email), state.email, { onIntent(AuthIntent.SetEmail(it)) },
            placeholder = stringResource(R.string.email_placeholder),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false, imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { if (!state.mutating) onIntent(AuthIntent.SendCode) }),
            error = if (state.emailError) stringResource(R.string.err_invalid_email) else null
        )
        MainButton(
            stringResource(R.string.auth_code_send), { onIntent(AuthIntent.SendCode) }, Modifier.padding(top = 12.dp),
            loading = state.mutating
        )
        LinkButton(stringResource(R.string.auth_password_link), { onIntent(AuthIntent.ShowPassword(true)) }, enabled = !state.mutating)
        ConsentNote(onIntent, Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun CodeStep(state: AuthState, onIntent: (AuthIntent) -> Unit) {
    val colors = Poruch.colors
    Column {
        if (state.codeError) Text(
            stringResource(R.string.err_invalid_code), Modifier.padding(start = 2.dp, end = 2.dp, bottom = 12.dp),
            fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = colors.danger
        )
        MainButton(stringResource(R.string.login), { onIntent(AuthIntent.VerifyCode) }, enabled = state.canVerify, loading = state.mutating)
        val waiting = state.resendIn > 0
        LinkButton(
            if (waiting) stringResource(R.string.auth_code_resend_in, state.resendIn) else stringResource(R.string.auth_code_resend),
            { onIntent(AuthIntent.SendCode) }, enabled = !waiting && !state.mutating, ink = if (waiting) colors.inkTertiary else colors.ink
        )
        LinkButton(stringResource(R.string.auth_code_other_email), { onIntent(AuthIntent.OtherEmail) })
    }
}

@Composable
private fun PasswordStep(state: AuthState, onIntent: (AuthIntent) -> Unit) {
    val emailField = remember { FocusRequester() }
    val passwordField = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { if (state.emailValid) passwordField.requestFocus() else emailField.requestFocus() } }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        LabelledField(
            stringResource(R.string.email), state.email, { onIntent(AuthIntent.SetEmail(it)) },
            focusRequester = emailField,
            placeholder = stringResource(R.string.email_placeholder),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false)
        )
        LabelledField(
            stringResource(R.string.password_label), state.password, { onIntent(AuthIntent.SetPassword(it)) },
            focusRequester = passwordField,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = if (state.passwordRevealed) VisualTransformation.None else PasswordVisualTransformation(),
            trailing = { PasswordRevealIcon(state.passwordRevealed) { onIntent(AuthIntent.TogglePasswordReveal) } }
        )
    }
    MainButton(
        stringResource(R.string.login), { onIntent(AuthIntent.Submit) }, Modifier.padding(top = 16.dp),
        enabled = state.canSubmit, loading = state.mutating
    )
    LinkButton(stringResource(R.string.forgot_password), { onIntent(AuthIntent.ShowReset(true)) }, enabled = !state.mutating)
}

@Composable
private fun ResetStep(state: AuthState, onIntent: (AuthIntent) -> Unit) {
    val emailField = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { emailField.requestFocus() } }
    LabelledField(
        stringResource(R.string.email), state.email, { onIntent(AuthIntent.SetEmail(it)) },
        focusRequester = emailField,
        placeholder = stringResource(R.string.email_placeholder),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false)
    )
    MainButton(
        stringResource(R.string.auth_reset_send), { onIntent(AuthIntent.ResetPassword) }, Modifier.padding(top = 16.dp),
        enabled = state.emailValid, loading = state.mutating
    )
    LinkButton(stringResource(R.string.auth_reset_back), { onIntent(AuthIntent.ShowReset(false)) })
}

@Composable
private fun AgeStep(state: AuthState, onIntent: (AuthIntent) -> Unit) {
    AdultCheck(state.adult) { onIntent(AuthIntent.SetAdult(it)) }
    MainButton(
        stringResource(R.string.auth_birth_date_continue), { onIntent(AuthIntent.ConfirmAdult) }, Modifier.padding(top = 16.dp),
        enabled = state.adult, loading = state.mutating
    )
}

@Composable
private fun NameStep(state: AuthState, onIntent: (AuthIntent) -> Unit) {
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { field.requestFocus() } }
    LabelledField(
        stringResource(R.string.auth_name_label), state.name, { onIntent(AuthIntent.SetName(it)) },
        focusRequester = field,
        placeholder = stringResource(R.string.name),
        hint = stringResource(R.string.auth_name_hint),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onIntent(AuthIntent.SaveName) }),
        contentType = ContentType.PersonFirstName
    )
    MainButton(
        stringResource(R.string.apply), { onIntent(AuthIntent.SaveName) }, Modifier.padding(top = 16.dp),
        enabled = state.canName, loading = state.mutating
    )
}

@Composable
private fun ProviderButton(logo: Painter, text: String, onClick: () -> Unit, enabled: Boolean) {
    val colors = Poruch.colors
    val shape = RoundedCornerShape(14.dp)
    Row(
        // heightIn + 2 рядки: великий шрифт переносить напис, а не обрізає його.
        Modifier.fillMaxWidth().heightIn(min = 54.dp).clip(shape).background(colors.surface).border(1.dp, colors.hairline, shape)
            .pressable(enabled = enabled, shape = shape, onClick = onClick)
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
    ) {
        Image(logo, null, Modifier.size(20.dp))
        Text(
            text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = if (enabled) colors.ink else colors.inkTertiary,
            maxLines = 2, textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun OrDivider(text: String) {
    val colors = Poruch.colors
    Row(
        Modifier.padding(top = 20.dp, bottom = 16.dp).clearAndSetSemantics { },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        val line = Modifier.weight(1f).height(3.dp).drawBehind {
            dots(colors.hairline, Offset(0f, size.height / 2), Offset(size.width, size.height / 2))
        }
        Box(line)
        Text(text.uppercase(), style = stubWord(14f, colors.inkTertiary).copy(letterSpacing = 0.8.sp))
        Box(line)
    }
}

// Увесь рядок — одна ціль: TalkBack читає підпис разом зі станом галочки.
@Composable
internal fun AdultCheck(checked: Boolean, onChange: (Boolean) -> Unit) {
    val colors = Poruch.colors
    val shape = RoundedCornerShape(16.dp)
    val box = RoundedCornerShape(8.dp)
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(shape).background(colors.surface)
                .border(if (checked) 2.dp else 1.dp, if (checked) colors.ink else colors.hairline, shape)
                .toggleable(checked, role = Role.Checkbox, onValueChange = onChange)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                Modifier.size(30.dp).clip(box)
                    .then(if (checked) Modifier.background(colors.ink) else Modifier.border(2.5.dp, colors.inkTertiary, box)),
                contentAlignment = Alignment.Center
            ) { if (checked) Icon(PoruchIcons.check, null, Modifier.size(18.dp), tint = colors.canvas) }
            Text(stringResource(R.string.adult_confirm), style = heavy(22f), color = colors.ink)
        }
        Text(
            stringResource(R.string.adult_confirm_hint), Modifier.padding(start = 2.dp, end = 2.dp, top = 10.dp),
            style = MaterialTheme.typography.bodySmall, color = colors.inkTertiary
        )
    }
}

@Composable
private fun ConsentNote(onIntent: (AuthIntent) -> Unit, modifier: Modifier = Modifier) {
    val colors = Poruch.colors
    val terms = stringResource(R.string.auth_consent_terms)
    val privacy = stringResource(R.string.auth_consent_privacy)
    val sentence = stringResource(R.string.auth_consent, terms, privacy)
    val linkStyle = TextLinkStyles(
        SpanStyle(color = colors.ink, fontWeight = FontWeight.SemiBold, textDecoration = TextDecoration.Underline)
    )
    val text = buildAnnotatedString {
        var cursor = 0
        // Шукаємо назви у відформатованому реченні: порядок слів належить перекладу.
        listOf(terms to AuthIntent.OpenTerms, privacy to AuthIntent.OpenPrivacy)
            .map { (label, intent) -> Triple(sentence.indexOf(label, cursor), label, intent) }
            .filter { it.first >= 0 }.sortedBy { it.first }
            .forEach { (start, label, intent) ->
                append(sentence.substring(cursor, start))
                withLink(LinkAnnotation.Clickable(label, linkStyle) { onIntent(intent) }) { append(label) }
                cursor = start + label.length
            }
        append(sentence.substring(cursor))
    }
    Text(text, modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = colors.inkTertiary, textAlign = TextAlign.Center)
}

private const val ADULT_AGE = 18

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun AuthEmailPreview() = PoruchTheme(dark = true) {
    AuthScreen(AuthState(reason = AuthReason.GENERAL, googleAvailable = true)) {}
}

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun AuthCodePreview() = PoruchTheme(dark = true) {
    AuthScreen(AuthState(awaitingCode = "sonya.k@gmail.com", code = "4829", resendIn = 42)) {}
}

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun AuthNamePreview() = PoruchTheme(dark = false) {
    AuthScreen(AuthState(askName = true, name = "Соня")) {}
}

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun AuthSentPreview() = PoruchTheme(dark = true) {
    AuthScreen(AuthState(sent = true, email = "sonya.k@gmail.com")) {}
}

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun AuthDonePreview() = PoruchTheme(dark = true) {
    AuthScreen(AuthState(finished = true, name = "Соня")) {}
}
