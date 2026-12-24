package ai.nexa.personal.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.nexa.personal.auth.AuthResult
import ai.nexa.personal.auth.NexaAuthManager
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.core.NexaState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Native Jetpack Compose implementation of nexa-onboarding-new-theme.html.
 * Zero WebView, zero HTML/JS bridge; inherits the active 23-theme glassmorphism system.
 *
 * Steps: 0 Splash -> 1 Intro -> 2 Features -> 3 Privacy & Safety -> 4 Welcome & Auth.
 */
@Composable
fun OnboardingScreen(
    accent: Color,
    secondaryAccent: Color,
    initialStep: Int = 0,
    onFinished: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lowEnd = remember(context) { isLowEndBlurDevice(context) }
    var step by remember(initialStep) { mutableIntStateOf(initialStep.coerceIn(0, 4)) }
    var showEmailForm by remember { mutableStateOf(false) }
    var isRegisterMode by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var authBusy by remember { mutableStateOf(false) }
    var authFeedback by remember { mutableStateOf("") }
    val firebaseReady = remember(context) { NexaAuthManager.isFirebaseConfigured(context) }

    LaunchedEffect(step) {
        if (step == 0) {
            delay(1_100L)
            if (step == 0) step = 1
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NexaGlassTokens.ScreenBg)
    ) {
        NexaBackdropGlow(primary = accent, secondary = secondaryAccent, lowEndDevice = lowEnd)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 22.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AnimatedContent(
                targetState = step,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                transitionSpec = {
                    (slideInHorizontally(tween(320)) { it / 4 } + fadeIn(tween(320)))
                        .togetherWith(slideOutHorizontally(tween(260)) { -it / 4 } + fadeOut(tween(260)))
                },
                label = "onboardingStep"
            ) { current ->
                when (current) {
                    0 -> Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        NexaOrb(
                            state = NexaState.PASSIVE_WAKE,
                            amplitude = 0.1f,
                            accent = accent,
                            secondaryAccent = secondaryAccent,
                            muted = false,
                            modifier = Modifier.size(190.dp),
                            onTap = { step = 1 }
                        )
                        Spacer(Modifier.height(26.dp))
                        Text(
                            "N E X A",
                            color = NexaMuted,
                            fontSize = 13.sp,
                            letterSpacing = 5.sp,
                            modifier = Modifier
                                .nexaGlassRow(accent, radius = 99.dp)
                                .padding(horizontal = 22.dp, vertical = 8.dp)
                        )
                    }

                    1 -> Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        NexaOrb(
                            state = NexaState.ACTIVE_LISTENING,
                            amplitude = 0.25f,
                            accent = accent,
                            secondaryAccent = secondaryAccent,
                            muted = false,
                            modifier = Modifier.size(210.dp)
                        )
                        Spacer(Modifier.height(34.dp))
                        Text("Meet NEXA", color = NexaText, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
                        Spacer(Modifier.height(10.dp))
                        Text("Your voice AI assistant", color = NexaMuted, fontSize = 16.sp)
                    }

                    2 -> Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.Start
                    ) {
                        Text("What NEXA can do", color = NexaText, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                        Spacer(Modifier.height(14.dp))
                        val features = listOf(
                            "Talk your way" to "English, Hindi or Assamese. Just speak, NEXA answers by voice.",
                            "Show NEXA anything" to "Use EfficientDet-Lite0 MediaPipe vision or PaddleOCR receipts and ask what it sees.",
                            "Hands-free phone control" to "Open apps, call, torch, brightness and volume by voice.",
                            "Search, maps and music" to "Find things, weather, news, directions and play songs.",
                            "Remembers you" to "Encrypted local SQLCipher memory for your name, notes and reminders.",
                            "Make it yours" to "Pick from 7 voice presets and 23 glassmorphism themes."
                        )
                        features.forEach { (title, body) ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .padding(bottom = 10.dp)
                                    .nexaGlassRow(accent, radius = 20.dp)
                                    .padding(14.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Box(
                                    Modifier.size(34.dp).clip(CircleShape).background(accent.copy(alpha = 0.18f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("✦", color = accent, fontSize = 14.sp)
                                }
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text(title, color = NexaText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                    Spacer(Modifier.height(2.dp))
                                    Text(body, color = NexaMuted, fontSize = 12.sp, lineHeight = 17.sp)
                                }
                            }
                        }
                    }

                    3 -> Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            Modifier.size(64.dp).nexaGlassRow(accent, selected = true, radius = 20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("🛡", fontSize = 26.sp)
                        }
                        Spacer(Modifier.height(16.dp))
                        Text("Privacy & Safety", color = NexaText, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                        Spacer(Modifier.height(18.dp))
                        val points = listOf(
                            "Local-first encrypted Room + SQLCipher memory with Android Keystore AES-256-GCM.",
                            "Microphone and camera activate only with your permission and intent.",
                            "Offline voice, wake-word, EfficientDet-Lite0 MediaPipe vision, and PaddleOCR run on-device.",
                            "No ads. We never sell your personal data."
                        )
                        Column(
                            Modifier.fillMaxWidth().nexaGlassPanel(accent, secondaryAccent, radius = 24.dp).padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            points.forEach { p ->
                                Row(verticalAlignment = Alignment.Top) {
                                    Text("✓", color = accent, fontWeight = FontWeight.Bold)
                                    Spacer(Modifier.width(10.dp))
                                    Text(p, color = NexaText, fontSize = 13.sp, lineHeight = 18.sp)
                                }
                            }
                        }
                    }

                    else -> Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Row(
                            Modifier.nexaGlassRow(accent, selected = true, radius = 99.dp)
                                .padding(horizontal = 16.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("✓  You're all set", color = NexaText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.height(18.dp))
                        NexaOrb(
                            state = NexaState.SPEAKING_WITH_BARGE_IN,
                            amplitude = 0.35f,
                            accent = accent,
                            secondaryAccent = secondaryAccent,
                            muted = false,
                            modifier = Modifier.size(150.dp)
                        )
                        Spacer(Modifier.height(18.dp))
                        Text(
                            "Welcome to NEXA AI Assistant",
                            color = NexaText,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(6.dp))
                        Text("Sign in to sync your account or continue locally", color = NexaMuted, fontSize = 13.sp)
                        Spacer(Modifier.height(22.dp))

                        if (!showEmailForm) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(54.dp)
                                    .nexaGlassRow(accent, selected = false, radius = 18.dp)
                                    .clickable(enabled = !authBusy) {
                                        authBusy = true
                                        authFeedback = ""
                                        scope.launch {
                                            when (val res = NexaAuthManager.signInWithGoogle(context)) {
                                                is AuthResult.Success -> onFinished()
                                                is AuthResult.Notice -> authFeedback = res.message
                                                is AuthResult.Error -> authFeedback = res.message
                                            }
                                            authBusy = false
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text("Continue with Google", color = NexaText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Spacer(Modifier.height(10.dp))
                            Text("OR", color = NexaMuted, fontSize = 11.sp, letterSpacing = 2.sp)
                            Spacer(Modifier.height(10.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(54.dp)
                                    .nexaGlassRow(accent, selected = false, radius = 18.dp)
                                    .clickable(enabled = !authBusy) { showEmailForm = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Text("Continue with Email", color = NexaText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            }
                        } else {
                            Column(
                                Modifier.fillMaxWidth().nexaGlassPanel(accent, secondaryAccent, radius = 22.dp).padding(16.dp)
                            ) {
                                Text(
                                    if (isRegisterMode) "Create account" else "Sign in with Email",
                                    color = NexaText,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(Modifier.height(10.dp))
                                OutlinedTextField(
                                    value = email,
                                    onValueChange = { email = it },
                                    label = { Text("Email") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = password,
                                    onValueChange = { password = it },
                                    label = { Text("Password") },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(12.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(Brush.linearGradient(listOf(accent, secondaryAccent)))
                                        .clickable(enabled = !authBusy) {
                                            authBusy = true
                                            authFeedback = ""
                                            scope.launch {
                                                val res = if (isRegisterMode) {
                                                    NexaAuthManager.registerWithEmail(context, email, password)
                                                } else {
                                                    NexaAuthManager.signInWithEmail(context, email, password)
                                                }
                                                when (res) {
                                                    is AuthResult.Success -> onFinished()
                                                    is AuthResult.Notice -> authFeedback = res.message
                                                    is AuthResult.Error -> authFeedback = res.message
                                                }
                                                authBusy = false
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        if (authBusy) "Please wait…" else if (isRegisterMode) "Create Account" else "Sign In",
                                        color = nexaOnAccentColor(accent),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Spacer(Modifier.height(10.dp))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(
                                        if (isRegisterMode) "Have an account? Sign in" else "New here? Register",
                                        color = accent,
                                        fontSize = 12.sp,
                                        modifier = Modifier.clickable { isRegisterMode = !isRegisterMode }
                                    )
                                    Text(
                                        "Forgot password?",
                                        color = NexaMuted,
                                        fontSize = 12.sp,
                                        modifier = Modifier.clickable(enabled = !authBusy) {
                                            scope.launch {
                                                val res = NexaAuthManager.sendPasswordReset(context, email)
                                                authFeedback = when (res) {
                                                    is AuthResult.Notice -> res.message
                                                    is AuthResult.Error -> res.message
                                                    is AuthResult.Success -> "Reset sent."
                                                }
                                            }
                                        }
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "‹ Back to sign-in options",
                                    color = NexaMuted,
                                    fontSize = 12.sp,
                                    modifier = Modifier.clickable { showEmailForm = false }
                                )
                            }
                        }

                        if (authFeedback.isNotBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Text(authFeedback, color = Color(0xFFFCA5A5), fontSize = 12.sp, textAlign = TextAlign.Center)
                            if (firebaseReady && NexaAuthManager.currentUser(context)?.isEmailVerified == false) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "Resend verification email",
                                    color = accent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clickable(enabled = !authBusy) {
                                        authBusy = true
                                        scope.launch {
                                            val res = NexaAuthManager.resendVerificationEmail(context)
                                            authFeedback = when (res) {
                                                is AuthResult.Notice -> res.message
                                                is AuthResult.Error -> res.message
                                                is AuthResult.Success -> "Verification email sent."
                                            }
                                            authBusy = false
                                        }
                                    }
                                )
                            }
                        }

                        if (!firebaseReady) {
                            Spacer(Modifier.height(12.dp))
                            Text(
                                "Continue offline (Local-first mode)",
                                color = accent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .nexaGlassRow(accent, radius = 14.dp)
                                    .clickable {
                                        NexaPrefs.onboardingCompleted = true
                                        onFinished()
                                    }
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            }

            if (step < 4) {
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (i in 0..4) {
                        Box(
                            Modifier
                                .height(8.dp)
                                .width(if (i == step) 32.dp else 10.dp)
                                .clip(CircleShape)
                                .background(
                                    if (i == step) Brush.linearGradient(listOf(accent, secondaryAccent))
                                    else Brush.linearGradient(listOf(Color.White.copy(alpha = 0.2f), Color.White.copy(alpha = 0.2f)))
                                )
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Brush.linearGradient(listOf(accent, secondaryAccent)))
                        .clickable { step = (step + 1).coerceAtMost(4) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (step == 0) "Get Started" else "Continue",
                        color = nexaOnAccentColor(accent),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
