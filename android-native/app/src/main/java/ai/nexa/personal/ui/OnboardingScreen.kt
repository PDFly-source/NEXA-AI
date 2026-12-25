package ai.nexa.personal.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.core.content.ContextCompat
import ai.nexa.personal.auth.AuthResult
import ai.nexa.personal.auth.NexaAuthManager
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.core.NexaState
import kotlinx.coroutines.launch

/**
 * Pure-Kotlin navigation helpers for the 3-screen onboarding flow + Auth gate.
 * Screens:
 *  0 -> Welcome (NEXA ONE introduction & core capabilities)
 *  1 -> Features (AI Assistant, Local Brain, Voice/Hey NEXA, Camera Vision/OCR, Control Studio)
 *  2 -> Permissions & Setup (Microphone, Camera, optional Notifications & Accessibility)
 *  3 -> Authentication (Google Sign-In / Email & Password)
 */
internal object OnboardingFlowLogic {
    const val STEP_WELCOME = 0
    const val STEP_FEATURES = 1
    const val STEP_PERMISSIONS = 2
    const val STEP_AUTH = 3

    fun nextStep(current: Int): Int = (current + 1).coerceAtMost(STEP_AUTH)

    fun previousStep(current: Int): Int = (current - 1).coerceAtLeast(STEP_WELCOME)

    fun resolveAfterPermissions(firebaseReady: Boolean, isSignedIn: Boolean): Int? =
        if (firebaseReady && !isSignedIn) STEP_AUTH else null
}

/**
 * Native Jetpack Compose 3-screen onboarding + Firebase Auth flow.
 * Zero WebView, zero HTML/JS bridge; inherits the active 23-theme glassmorphism system.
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
    var step by rememberSaveable(initialStep) { mutableIntStateOf(initialStep.coerceIn(0, 3)) }
    var showEmailForm by rememberSaveable { mutableStateOf(false) }
    var isRegisterMode by rememberSaveable { mutableStateOf(false) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var authBusy by remember { mutableStateOf(false) }
    var authFeedback by remember { mutableStateOf("") }
    val firebaseReady = remember(context) { NexaAuthManager.ensureInitialized(context) }

    var micGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }
    var camGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var notifGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        )
    }

    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        micGranted = it
    }
    val camLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        camGranted = it
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notifGranted = it
    }

    LaunchedEffect(step) {
        if (step in 0..2) {
            NexaPrefs.onboardingStep = step
        }
    }

    BackHandler(enabled = step > 0) {
        if (step == OnboardingFlowLogic.STEP_AUTH && showEmailForm) {
            showEmailForm = false
        } else {
            step = OnboardingFlowLogic.previousStep(step)
        }
    }

    fun completeOnboardingOrRouteToAuth() {
        NexaPrefs.markOnboardingCompleted()
        val next = OnboardingFlowLogic.resolveAfterPermissions(
            firebaseReady = firebaseReady,
            isSignedIn = NexaAuthManager.isSignedIn(context)
        )
        if (next != null) {
            step = next
        } else {
            onFinished()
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
                .padding(horizontal = 22.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top bar: Back + Skip on onboarding screens 1-3
            if (step < 3) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (step > 0) {
                        Text(
                            "‹ Back",
                            color = NexaMuted,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clickable { step = OnboardingFlowLogic.previousStep(step) }
                                .padding(vertical = 6.dp, horizontal = 4.dp)
                        )
                    } else {
                        Spacer(Modifier.width(48.dp))
                    }
                    Text(
                        "Skip",
                        color = accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clickable { completeOnboardingOrRouteToAuth() }
                            .padding(vertical = 6.dp, horizontal = 4.dp)
                    )
                }
            }

            AnimatedContent(
                targetState = step,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                transitionSpec = {
                    (slideInHorizontally(tween(280)) { it / 4 } + fadeIn(tween(280)))
                        .togetherWith(slideOutHorizontally(tween(220)) { -it / 4 } + fadeOut(tween(220)))
                },
                label = "onboardingStep"
            ) { current ->
                when (current) {
                    // Screen 1 — Welcome
                    0 -> Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        NexaOrb(
                            state = NexaState.PASSIVE_WAKE,
                            amplitude = 0.14f,
                            accent = accent,
                            secondaryAccent = secondaryAccent,
                            muted = false,
                            modifier = Modifier.size(168.dp),
                            onTap = { step = 1 }
                        )
                        Spacer(Modifier.height(20.dp))
                        Text(
                            "N E X A   O N E",
                            color = accent,
                            fontSize = 12.sp,
                            letterSpacing = 4.sp,
                            modifier = Modifier
                                .nexaGlassRow(accent, radius = 99.dp)
                                .padding(horizontal = 18.dp, vertical = 6.dp)
                        )
                        Spacer(Modifier.height(16.dp))
                        Text(
                            "Your private AI assistant",
                            color = NexaText,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "Voice-first intelligence with encrypted local memory, offline vision, and hands-free device control.",
                            color = NexaMuted,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(18.dp))
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .nexaGlassPanel(accent, secondaryAccent, radius = 22.dp)
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            listOf(
                                "Local-first encrypted brain with Room + SQLCipher",
                                "English, Hindi, and Assamese voice interaction",
                                "Optional Google / Email cloud preferences backup"
                            ).forEach { line ->
                                Row(verticalAlignment = Alignment.Top) {
                                    Text("✦", color = accent, fontSize = 13.sp)
                                    Spacer(Modifier.width(10.dp))
                                    Text(line, color = NexaText, fontSize = 13.sp, lineHeight = 18.sp)
                                }
                            }
                        }
                    }

                    // Screen 2 — Features
                    1 -> Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.Start
                    ) {
                        Spacer(Modifier.height(8.dp))
                        Text("What NEXA ONE can do", color = NexaText, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                        Spacer(Modifier.height(4.dp))
                        Text("Built natively for speed, privacy, and offline reliability.", color = NexaMuted, fontSize = 12.sp)
                        Spacer(Modifier.height(14.dp))
                        val features = listOf(
                            "AI Assistant" to "Natural conversation, search, summaries, and context-aware replies.",
                            "Local Brain & Encrypted Memory" to "SQLCipher + Android Keystore AES-256-GCM keeps your memories on-device.",
                            "Voice & Hey NEXA" to "Offline Sherpa-ONNX wake word, 7 voice styles, and noise-gated speech.",
                            "Camera Vision & PaddleOCR" to "EfficientDet-Lite0 INT8 MediaPipe object detection and offline receipt OCR.",
                            "Automation & Control Studio" to "Floating Bubble, device controls, routines, and 23 dynamic glass themes."
                        )
                        features.forEach { (title, body) ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .padding(bottom = 10.dp)
                                    .nexaGlassRow(accent, radius = 18.dp)
                                    .padding(13.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Box(
                                    Modifier.size(32.dp).clip(CircleShape).background(accent.copy(alpha = 0.18f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("✦", color = accent, fontSize = 13.sp)
                                }
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text(title, color = NexaText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    Spacer(Modifier.height(2.dp))
                                    Text(body, color = NexaMuted, fontSize = 12.sp, lineHeight = 17.sp)
                                }
                            }
                        }
                    }

                    // Screen 3 — Permissions & Setup
                    2 -> Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.Start
                    ) {
                        Spacer(Modifier.height(8.dp))
                        Text("Permissions & Setup", color = NexaText, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "You control every permission. NEXA never activates microphone or camera without your intent.",
                            color = NexaMuted,
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                        Spacer(Modifier.height(14.dp))

                        OnboardingPermissionCard(
                            title = "Microphone (Required for Voice)",
                            subtitle = "Used for voice commands, calls, and Hey NEXA wake-word listening.",
                            granted = micGranted,
                            actionLabel = if (micGranted) "Granted ✓" else "Allow Mic",
                            accent = accent,
                            onAction = { if (!micGranted) micLauncher.launch(Manifest.permission.RECORD_AUDIO) }
                        )
                        Spacer(Modifier.height(10.dp))
                        OnboardingPermissionCard(
                            title = "Camera (Required for Vision & OCR)",
                            subtitle = "Used for on-device EfficientDet-Lite0 object detection and PaddleOCR.",
                            granted = camGranted,
                            actionLabel = if (camGranted) "Granted ✓" else "Allow Camera",
                            accent = accent,
                            onAction = { if (!camGranted) camLauncher.launch(Manifest.permission.CAMERA) }
                        )
                        Spacer(Modifier.height(10.dp))
                        OnboardingPermissionCard(
                            title = "Notifications (Optional)",
                            subtitle = "Shows foreground listening status and reminders.",
                            granted = notifGranted,
                            actionLabel = if (notifGranted) "Enabled ✓" else "Allow",
                            accent = accent,
                            onAction = {
                                if (!notifGranted && Build.VERSION.SDK_INT >= 33) {
                                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            }
                        )
                        Spacer(Modifier.height(10.dp))
                        OnboardingPermissionCard(
                            title = "Accessibility Service (Optional)",
                            subtitle = "Enables hands-free screen reading and UI control when you turn it on.",
                            granted = false,
                            actionLabel = "Open Settings",
                            accent = accent,
                            onAction = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            }
                        )
                    }

                    // Step 3 — Firebase Authentication
                    else -> Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        NexaOrb(
                            state = NexaState.PASSIVE_WAKE,
                            amplitude = 0.08f,
                            accent = accent,
                            secondaryAccent = secondaryAccent,
                            muted = false,
                            modifier = Modifier.size(120.dp),
                            onTap = {}
                        )
                        Spacer(Modifier.height(16.dp))
                        Text(
                            "Sign in to NEXA ONE",
                            color = NexaText,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Connect Google or Email for cloud preferences backup; local encrypted memory stays on-device.",
                            color = NexaMuted,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )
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
                                                is AuthResult.Success -> {
                                                    NexaPrefs.markOnboardingCompleted()
                                                    onFinished()
                                                }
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
                            Spacer(Modifier.height(14.dp))
                            Text(
                                "‹ Back to setup",
                                color = NexaMuted,
                                fontSize = 12.sp,
                                modifier = Modifier.clickable { step = OnboardingFlowLogic.STEP_PERMISSIONS }
                            )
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
                                                    is AuthResult.Success -> {
                                                        NexaPrefs.markOnboardingCompleted()
                                                        onFinished()
                                                    }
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
                                        NexaPrefs.markOnboardingCompleted()
                                        onFinished()
                                    }
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            }

            if (step < 3) {
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (i in 0..2) {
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
                Spacer(Modifier.height(14.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Brush.linearGradient(listOf(accent, secondaryAccent)))
                        .clickable {
                            if (step < OnboardingFlowLogic.STEP_PERMISSIONS) {
                                step = OnboardingFlowLogic.nextStep(step)
                            } else {
                                completeOnboardingOrRouteToAuth()
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (step == OnboardingFlowLogic.STEP_PERMISSIONS) "Get Started" else "Next",
                        color = nexaOnAccentColor(accent),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun OnboardingPermissionCard(
    title: String,
    subtitle: String,
    granted: Boolean,
    actionLabel: String,
    accent: Color,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .nexaGlassPanel(accent, radius = 18.dp)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = NexaText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, color = NexaMuted, fontSize = 11.sp, lineHeight = 16.sp)
        }
        Spacer(Modifier.width(10.dp))
        Text(
            actionLabel,
            color = if (granted) Color(0xFF4ADE80) else accent,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(
                    if (granted) Color(0xFF4ADE80).copy(alpha = 0.14f)
                    else accent.copy(alpha = 0.16f)
                )
                .border(
                    1.dp,
                    if (granted) Color(0xFF4ADE80).copy(alpha = 0.35f) else accent.copy(alpha = 0.35f),
                    RoundedCornerShape(12.dp)
                )
                .clickable(enabled = !granted) { onAction() }
                .padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}
