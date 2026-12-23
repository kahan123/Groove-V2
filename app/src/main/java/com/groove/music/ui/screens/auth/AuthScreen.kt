package com.groove.music.ui.screens.auth

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.groove.music.domain.model.MusicService
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.design.ButtonSize
import com.groove.music.ui.design.Clay
import com.groove.music.ui.design.ClayButton
import com.groove.music.ui.design.FieldLabel
import com.groove.music.ui.design.FlatIcon
import com.groove.music.ui.design.GrooveIcons
import com.groove.music.ui.design.GrooveType
import com.groove.music.ui.design.MonoLabel
import com.groove.music.ui.design.Radii
import com.groove.music.ui.design.Segmented
import com.groove.music.ui.design.Spinner
import com.groove.music.ui.design.WellField
import com.groove.music.ui.design.clay
import com.groove.music.ui.design.clayClick
import com.groove.music.ui.design.groove
import com.groove.music.ui.design.riseIn
import com.groove.music.ui.screens.accounts.AccountsViewModel

@Composable
fun AuthScreen(main: MainViewModel, accounts: AccountsViewModel) {
    val p = groove
    val cloud by main.cloudAccount.collectAsStateWithLifecycle()
    val adding by main.isAddingAnotherAccount.collectAsStateWithLifecycle()
    val reset by main.resetFlow.collectAsStateWithLifecycle()
    val busy by accounts.busy.collectAsStateWithLifecycle()
    val profile by main.userProfile.collectAsStateWithLifecycle()

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 24.dp),
    ) {
        if (adding && cloud.isSignedIn) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                FlatIcon(GrooveIcons.ChevronLeft, "Back to Groove", main::closeAddAccountScreen, modifier = Modifier.padding(start = 0.dp))
            }
        } else {
            Spacer(Modifier.height(48.dp))
        }
        Spacer(Modifier.height(24.dp))
        KilnLogo(Modifier.align(Alignment.CenterHorizontally).riseIn(0, "auth"))
        Spacer(Modifier.height(20.dp))
        Text("Groove", style = GrooveType.Title, color = p.ink, modifier = Modifier.align(Alignment.CenterHorizontally).riseIn(1, "auth"))
        Text(
            if (adding) "Add another account" else "Hi-Res, local and in sync.",
            style = GrooveType.Body,
            color = p.inkSecondary,
            modifier = Modifier.align(Alignment.CenterHorizontally).riseIn(2, "auth"),
        )
        Spacer(Modifier.height(32.dp))

        AnimatedContent(
            targetState = reset.step,
            transitionSpec = {
                if (targetState > initialState) {
                    (slideInHorizontally(tween(380)) { it / 3 } + fadeIn(tween(300))) togetherWith (slideOutHorizontally(tween(300)) { -it / 4 } + fadeOut(tween(200)))
                } else {
                    (slideInHorizontally(tween(380)) { -it / 3 } + fadeIn(tween(300))) togetherWith (slideOutHorizontally(tween(300)) { it / 4 } + fadeOut(tween(200)))
                }
            },
            label = "auth_step",
        ) { step ->
            when (step) {
                0 -> SignInForm(
                    defaultName = if (adding) "" else profile?.username.orEmpty(),
                    addingAccount = adding,
                    busyAuth = cloud.isSyncing,
                    error = cloud.errorMessage,
                    status = cloud.statusMessage,
                    googleBusy = busy == MusicService.YOUTUBE,
                    onSignIn = main::loginCloudAccount,
                    onCreate = { e, pw, n -> main.registerCloudAccount(e, pw, n) },
                    onForgot = { main.clearAuthMessages(); main.showPasswordReset(true) },
                    onGoogle = accounts::signInWithGoogle,
                    onClearError = main::clearAuthMessages,
                )
                else -> ResetFlowView(reset, main)
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}

/** The Groove logo; a groove ring slowly turns around it and it floats. */
@Composable
private fun KilnLogo(modifier: Modifier = Modifier) {
    val p = groove
    val t = rememberInfiniteTransition(label = "logo")
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(14_000, easing = LinearEasing)), label = "spin")
    val float by t.animateFloat(-4f, 4f, infiniteRepeatable(tween(2600), RepeatMode.Reverse), label = "float")
    Box(modifier.size(96.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(96.dp)) {
            rotate(spin) {
                for (i in 0 until 3) {
                    drawArc(p.bronzeInk.copy(alpha = 0.5f - i * 0.12f), startAngle = i * 120f, sweepAngle = 70f, useCenter = false, style = Stroke(2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round), topLeft = Offset(4f, 4f), size = androidx.compose.ui.geometry.Size(size.width - 8f, size.height - 8f))
                }
            }
        }
        // The Groove logo floats inside the turning groove ring.
        com.groove.music.ui.design.GrooveLogo(
            Modifier.graphicsLayer { translationY = float.dp.toPx() },
            size = 72.dp,
            contentDescription = "Groove",
        )
    }
}

private val EMAIL_PATTERN = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}$")

@Composable
private fun SignInForm(
    defaultName: String,
    addingAccount: Boolean,
    busyAuth: Boolean,
    error: String?,
    status: String?,
    googleBusy: Boolean,
    onSignIn: (String, String) -> Unit,
    onCreate: (String, String, String) -> Unit,
    onForgot: () -> Unit,
    onGoogle: () -> Unit,
    onClearError: () -> Unit,
) {
    val p = groove
    val focus = LocalFocusManager.current
    var mode by rememberSaveable(addingAccount) { mutableIntStateOf(0) }
    var name by rememberSaveable(addingAccount) { mutableStateOf(defaultName) }
    var nameEdited by rememberSaveable(addingAccount) { mutableStateOf(false) }
    var email by rememberSaveable(addingAccount) { mutableStateOf("") }
    var password by rememberSaveable(addingAccount) { mutableStateOf("") }
    var showPw by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(defaultName, addingAccount) {
        if (!nameEdited && name.isBlank() && defaultName.isNotBlank()) {
            name = defaultName
        } else if (addingAccount && !nameEdited) {
            name = ""
        }
    }
    val create = mode == 1
    fun clearErrors() {
        if (localError != null) localError = null
        if (!error.isNullOrBlank()) onClearError()
    }
    fun submit() {
        focus.clearFocus()
        if (busyAuth) return
        val cleanEmail = email.trim()
        val cleanName = name.trim()
        if (create && cleanName.isEmpty()) {
            localError = "Enter a display name."
            return
        }
        if (!EMAIL_PATTERN.matches(cleanEmail)) {
            localError = "Enter a valid email address."
            return
        }
        if (password.length < 6) {
            localError = "Password must be at least 6 characters."
            return
        }
        localError = null
        if (create) onCreate(cleanEmail, password, cleanName) else onSignIn(cleanEmail, password)
    }
    val shownError = localError ?: error
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Segmented(
            listOf("Sign in", "Create account"),
            mode,
            {
                mode = it
                clearErrors()
            },
            Modifier.fillMaxWidth().riseIn(3, "auth"),
        )
        AnimatedVisibility(create, enter = expandVertically(tween(320)) + fadeIn(), exit = shrinkVertically(tween(260)) + fadeOut()) {
            Column {
                FieldLabel("Display name")
                WellField(
                    name,
                    {
                        name = it
                        nameEdited = true
                        clearErrors()
                    },
                    "Your name",
                    Modifier.fillMaxWidth(),
                    leading = GrooveIcons.User,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                )
            }
        }
        Column(Modifier.riseIn(4, "auth")) {
            FieldLabel("Email")
            WellField(
                email,
                {
                    email = it
                    clearErrors()
                },
                "you@studio.fm",
                Modifier.fillMaxWidth(),
                leading = GrooveIcons.Mail,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
            )
        }
        Column(Modifier.riseIn(5, "auth")) {
            FieldLabel("Password") {
                if (!create) {
                    Text(
                        "Forgot?",
                        style = GrooveType.Label,
                        color = p.bronzeInk,
                        modifier = Modifier.clip(Radii.Pill).clayClick(strength = 0.4f, onClick = onForgot).padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }
            }
            WellField(
                password,
                {
                    password = it
                    clearErrors()
                },
                if (create) "At least 6 characters" else "Your password",
                Modifier.fillMaxWidth(),
                leading = GrooveIcons.Lock,
                visualTransformation = if (showPw) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                trailing = {
                    FlatIcon(GrooveIcons.Eye, if (showPw) "Hide password" else "Show password", { showPw = !showPw }, tint = if (showPw) p.bronzeInk else p.inkSecondary, iconSize = 19.dp)
                },
            )
        }
        if (!shownError.isNullOrBlank()) {
            Text(shownError, style = GrooveType.BodyS, color = p.alert, modifier = Modifier.fillMaxWidth().clay(Clay.Well, Radii.Input).padding(14.dp))
        } else if (!status.isNullOrBlank() && busyAuth) {
            Text(status, style = GrooveType.BodyS, color = p.inkSecondary)
        }
        ClayButton(
            if (create) "Create account" else "Sign in",
            { submit() },
            Modifier.fillMaxWidth().riseIn(6, "auth"),
            enabled = !busyAuth,
            loading = busyAuth,
        )
        Row(Modifier.riseIn(7, "auth"), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).height(1.dp).background(p.divider))
            Text("or", style = GrooveType.Meta, color = p.inkSecondary, modifier = Modifier.padding(horizontal = 14.dp))
            Box(Modifier.weight(1f).height(1.dp).background(p.divider))
        }
        Row(
            Modifier
                .fillMaxWidth()
                .height(52.dp)
                .riseIn(8, "auth")
                .clayClick(enabled = !googleBusy, label = "Continue with Google", onClick = onGoogle)
                .clay(Clay.Cream, Radii.Pill),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (googleBusy) Spinner(p.ink, 18.dp) else Icon(GrooveIcons.Google, contentDescription = null, tint = Color.Unspecified, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text("Continue with Google", style = GrooveType.Button.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = p.ink)
        }
        Text(
            "Google turns on Cloud Sync and lets you import YouTube Music playlists.",
            style = GrooveType.Meta,
            color = p.inkSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().riseIn(9, "auth"),
        )
    }
}

@Composable
private fun ResetFlowView(reset: MainViewModel.ResetFlow, main: MainViewModel) {
    val p = groove
    var email by rememberSaveable { mutableStateOf(reset.email) }
    var code by rememberSaveable { mutableStateOf("") }
    var newPw by rememberSaveable { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(
            Modifier.clip(Radii.Pill).clayClick(strength = 0.4f) { main.showPasswordReset(false) }.padding(end = 10.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(GrooveIcons.ChevronLeft, contentDescription = null, tint = p.ink, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text("Back", style = GrooveType.ItemS, color = p.ink)
        }
        MonoLabel("Step ${reset.step} of 3")
        when (reset.step) {
            1 -> {
                Text("Reset your password", style = GrooveType.TitleS, color = p.ink)
                Text("Enter the email you signed up with and we'll send a 6-digit code.", style = GrooveType.Body, color = p.inkSecondary)
                WellField(
                    email, { email = it }, "you@studio.fm", Modifier.fillMaxWidth(), leading = GrooveIcons.Mail,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { main.startPasswordReset(email) }),
                )
                reset.error?.let { Text(it, style = GrooveType.BodyS, color = p.alert) }
                ClayButton("Send code", { main.startPasswordReset(email) }, Modifier.fillMaxWidth(), enabled = email.contains('@'), loading = reset.busy)
            }
            2 -> {
                Text("Enter the code", style = GrooveType.TitleS, color = p.ink)
                Text("We sent 6 digits to ${reset.email}.", style = GrooveType.Body, color = p.inkSecondary)
                CodeBoxes(code, { code = it.filter(Char::isDigit).take(6) })
                FieldLabel("New password")
                WellField(
                    newPw, { newPw = it }, "At least 6 characters", Modifier.fillMaxWidth(), leading = GrooveIcons.Lock,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                )
                reset.error?.let { Text(it, style = GrooveType.BodyS, color = p.alert) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Didn't get it?", style = GrooveType.Meta, color = p.inkSecondary)
                    Text(
                        "Send again",
                        style = GrooveType.Label,
                        color = p.bronzeInk,
                        modifier = Modifier.clip(Radii.Pill).clayClick(strength = 0.4f) { main.startPasswordReset(reset.email) }.padding(8.dp),
                    )
                }
                ClayButton("Verify", { main.confirmPasswordReset(code, newPw) }, Modifier.fillMaxWidth(), enabled = code.length == 6 && newPw.length >= 6, loading = reset.busy)
            }
            else -> {
                Text("Password updated", style = GrooveType.TitleS, color = p.ink)
                Text(reset.message ?: "You can sign in with your new password now.", style = GrooveType.Body, color = p.inkSecondary)
                ClayButton("Back to sign in", { main.showPasswordReset(false) }, Modifier.fillMaxWidth())
            }
        }
    }
}

/** Six carved digit boxes over one hidden field; the active box glows with a bronze rim. */
@Composable
private fun CodeBoxes(value: String, onChange: (String) -> Unit) {
    val p = groove
    BasicTextField(
        value = value,
        onValueChange = onChange,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Next),
        cursorBrush = SolidColor(Color.Transparent),
        textStyle = GrooveType.TitleS.copy(color = Color.Transparent),
        decorationBox = { inner ->
            Box {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(6) { i ->
                        val ch = value.getOrNull(i)?.toString().orEmpty()
                        val active = i == value.length
                        Box(
                            Modifier
                                .weight(1f)
                                .height(56.dp)
                                .clay(Clay.Well, Radii.Thumb)
                                .then(if (active) Modifier.background(p.bronzeInk.copy(alpha = 0.10f), Radii.Thumb) else Modifier),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(ch, style = GrooveType.TitleS, color = p.ink)
                        }
                    }
                }
                Box(Modifier.matchParentSize()) { inner() }
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}
