package com.groove.music.lab

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.groove.music.lab.design.GrooveGlyphs
import com.groove.music.lab.design.LabBtnKind
import com.groove.music.lab.design.LabButton
import com.groove.music.lab.design.LabField
import com.groove.music.lab.design.LabIconButton
import com.groove.music.lab.design.LabRadii
import com.groove.music.lab.design.LabSegmented
import com.groove.music.lab.design.LabType
import com.groove.music.lab.design.lab
import com.groove.music.lab.design.labRowPress
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.design.GrooveLogo

@Composable
fun LabAuthScreen(main: MainViewModel, addingAnother: Boolean = false) {
    val p = lab
    val cloud by main.cloudAccount.collectAsState()
    val reset by main.resetFlow.collectAsState()
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var showPw by rememberSaveable { mutableStateOf(false) }
    var code by rememberSaveable { mutableStateOf("") }
    var newPw by rememberSaveable { mutableStateOf("") }

    Box(
        Modifier
            .fillMaxSize()
            .background(p.canvas)
            .background(Brush.verticalGradient(listOf(p.ambientDefault.copy(alpha = if (p.isDark) 0.55f else 0.45f), p.canvas, p.canvas))),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 14.dp),
        ) {
            if (addingAnother) {
                Row(Modifier.padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    LabIconButton(GrooveGlyphs.TonearmBack, "Back", { main.closeAddAccountScreen() }, size = 38.dp, iconSize = 21.dp, tint = p.ink, haptic = true)
                    Text("Back", style = LabType.Body, color = p.inkSub)
                }
            } else {
                Spacer(Modifier.height(56.dp))
            }

            GrooveLogo(size = 46.dp)
            Spacer(Modifier.height(26.dp))
            Text(
                if (reset.step > 0) "Reset password" else if (mode == 0) "Welcome back" else "Create account",
                style = LabType.Display,
                color = p.ink,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                if (reset.step > 0) "We'll send a verification code to your email." else "Your music, playlists, and friends everywhere.",
                style = LabType.Body,
                color = p.inkSub,
            )
            Spacer(Modifier.height(32.dp))

            if (reset.step > 0) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (reset.step == 1) {
                        LabField(email, { email = it }, "Email address", Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                        LabButton("Send code", { main.startPasswordReset(email.trim()) }, Modifier.fillMaxWidth(), kind = LabBtnKind.Chalk, loading = reset.busy, enabled = email.contains("@"), height = 48.dp)
                    } else {
                        LabField(code, { code = it }, "6-digit code", Modifier.fillMaxWidth())
                        LabField(newPw, { newPw = it }, "New password", Modifier.fillMaxWidth())
                        LabButton("Update password", { main.confirmPasswordReset(code.trim(), newPw) }, Modifier.fillMaxWidth(), kind = LabBtnKind.Chalk, loading = reset.busy, enabled = code.trim().length >= 4 && newPw.length >= 6, height = 48.dp)
                    }
                    reset.error?.let { Text(it, style = LabType.Meta, color = p.danger) }
                    LabButton("Back to sign in", { main.showPasswordReset(false) }, Modifier.fillMaxWidth(), kind = LabBtnKind.Ghost)
                }
            } else {
                LabSegmented(listOf("Sign In", "Create Account"), mode, { mode = it; main.clearAuthMessages() }, height = 38.dp)
                Spacer(Modifier.height(18.dp))
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AnimatedVisibility(visible = mode == 1) {
                        LabField(username, { username = it }, "Username", Modifier.fillMaxWidth())
                    }
                    LabField(email, { email = it }, "Email", Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                    Row(
                        Modifier.fillMaxWidth().height(48.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).background(p.surface2).padding(horizontal = 15.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicTextField(
                            value = password,
                            onValueChange = { password = it },
                            singleLine = true,
                            visualTransformation = if (showPw) VisualTransformation.None else PasswordVisualTransformation(),
                            textStyle = LabType.Body.copy(color = p.ink),
                            cursorBrush = SolidColor(p.ink),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier.weight(1f),
                            decorationBox = { inner ->
                                Box {
                                    if (password.isEmpty()) Text("Password", style = LabType.Body, color = p.inkMuted)
                                    inner()
                                }
                            },
                        )
                        LabIconButton(
                            if (showPw) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            "Toggle password",
                            { showPw = !showPw },
                            size = 30.dp,
                            iconSize = 18.dp,
                            tint = p.inkMuted,
                        )
                    }

                    cloud.errorMessage?.let { err ->
                        Text(err, style = LabType.Meta, color = p.danger, modifier = Modifier.padding(top = 2.dp))
                    }

                    Spacer(Modifier.height(6.dp))
                    LabButton(
                        text = if (mode == 0) "Sign In" else "Create Account",
                        onClick = {
                            if (mode == 0) main.loginCloudAccount(email.trim(), password)
                            else main.registerCloudAccount(email.trim(), password, username.trim())
                        },
                        modifier = Modifier.fillMaxWidth(),
                        kind = LabBtnKind.Chalk,
                        height = 50.dp,
                        loading = cloud.isSyncing,
                        enabled = email.contains("@") && password.length >= 6 && (mode == 0 || username.trim().length >= 2),
                    )

                    if (mode == 0) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text(
                                "Forgot password?",
                                style = LabType.Meta.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
                                color = p.inkSub,
                                modifier = Modifier.clip(LabRadii.Control).labRowPress { main.showPasswordReset(true) }.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.weight(1f))
            Text(
                "Uses your Groove account. Google Sign-In needs com.groove.music.test added in Cloud Console.",
                style = LabType.Meta.copy(fontSize = 11.5.sp, lineHeight = 16.sp),
                color = p.inkMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 36.dp, bottom = 12.dp),
            )
        }
    }
}
