package ai.nexa.personal.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import ai.nexa.personal.auth.AuthResult
import ai.nexa.personal.auth.NexaAuthManager
import ai.nexa.personal.core.NexaPrefs
import kotlinx.coroutines.launch

/**
 * Pure-Kotlin navigation helpers for the 5-screen onboarding + Sign-In flow
 * matching nexa-onboarding-4screens.html (pages 0..3 onboarding, page 4 Sign in to NEXA ONE).
 */
internal object OnboardingFlowLogic {
    const val STEP_WELCOME = 0
    const val STEP_FEATURES = 1
    const val STEP_PRIVACY = 2
    const val STEP_PERMISSIONS = 3
    const val STEP_AUTH = 4
    const val TOTAL_PAGES = 5

    fun nextStep(current: Int): Int = (current + 1).coerceAtMost(STEP_AUTH)

    fun previousStep(current: Int): Int = (current - 1).coerceAtLeast(STEP_WELCOME)

    fun resolveAfterPermissions(firebaseReady: Boolean, isSignedIn: Boolean): Int? =
        if (firebaseReady && !isSignedIn) STEP_AUTH else null
}

private enum class HtmlIcon {
    LOCK, MIC, CLOUD, CHAT, CAMERA, BOLT, WAVE, PHONE, COMPASS, BRAIN, PALETTE, SHIELD_CHECK, CHECK, BELL, ACCESSIBILITY, MAIL
}

private val HtmlBg = Color(0xFF07070D)
private val HtmlCyan = Color(0xFF22D3EE)
private val HtmlViolet = Color(0xFF8B5CF6)
private val HtmlMuted = Color(0xFFA1A1AA)
private val HtmlLightText = Color(0xFFE4E4E7)
private val HtmlSvgCyan = Color(0xFF67E8F9)
private val HtmlChipCyan = Color(0xFFA5F3FC)
private val HtmlGradientBrush = Brush.horizontalGradient(listOf(HtmlCyan, HtmlViolet))
private val HtmlCardGradient = Brush.linearGradient(
    0.0f to Color(0x1222D3EE),
    0.55f to Color(0x08FFFFFF),
    1.0f to Color(0x148B5CF6)
)
private val HtmlIconGradient = Brush.linearGradient(listOf(Color(0x3022D3EE), Color(0x308B5CF6)))

/**
 * Exact Jetpack Compose implementation of nexa-onboarding-4screens.html.
 * Zero WebView, zero HTML/JS bridge; supports real horizontal swipe gestures across
 * all onboarding screens, Back/Next/Skip/Get Started buttons, and native Google Credential Manager.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(
    accent: Color,
    secondaryAccent: Color,
    initialStep: Int = 0,
    onFinished: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(
        initialPage = initialStep.coerceIn(0, OnboardingFlowLogic.STEP_AUTH),
        pageCount = { OnboardingFlowLogic.TOTAL_PAGES }
    )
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
    var accessibilityOpened by rememberSaveable { mutableStateOf(false) }

    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        micGranted = it
    }
    val camLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        camGranted = it
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notifGranted = it
    }

    LaunchedEffect(pagerState.currentPage) {
        if (pagerState.currentPage in 0..3) {
            NexaPrefs.onboardingStep = pagerState.currentPage
        }
    }

    var showTermsDialog by remember { mutableStateOf(false) }
    var showPrivacyDialog by remember { mutableStateOf(false) }

    BackHandler(enabled = pagerState.currentPage > 0 && !showTermsDialog && !showPrivacyDialog) {
        if (pagerState.currentPage == OnboardingFlowLogic.STEP_AUTH && showEmailForm) {
            showEmailForm = false
        } else {
            val prev = OnboardingFlowLogic.previousStep(pagerState.currentPage)
            scope.launch { pagerState.animateScrollToPage(prev) }
        }
    }

    fun finishOrGoAuth() {
        NexaPrefs.markOnboardingCompleted()
        val next = OnboardingFlowLogic.resolveAfterPermissions(
            firebaseReady = firebaseReady,
            isSignedIn = NexaAuthManager.isSignedIn(context)
        )
        if (next != null) {
            scope.launch { pagerState.animateScrollToPage(next) }
        } else {
            onFinished()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(HtmlBg)
    ) {
        // Exact HTML radial gradients:
        // radial-gradient(circle at 15% 0,#22d3ee2e,transparent 38%)
        // radial-gradient(circle at 100% 100%,#8b5cf638,transparent 42%)
        Canvas(Modifier.fillMaxSize()) {
            val maxDim = size.maxDimension
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x2E22D3EE), Color.Transparent),
                    center = Offset(size.width * 0.15f, 0f),
                    radius = maxDim * 0.38f
                ),
                center = Offset(size.width * 0.15f, 0f),
                radius = maxDim * 0.38f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x388B5CF6), Color.Transparent),
                    center = Offset(size.width, size.height),
                    radius = maxDim * 0.42f
                ),
                center = Offset(size.width, size.height),
                radius = maxDim * 0.42f
            )
        }

        // Centered max-width 430dp .app container with 16dp vertical / 18dp horizontal padding
        Box(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 430.dp)
                    .padding(horizontal = 18.dp, vertical = 16.dp)
            ) {
                val page = pagerState.currentPage
                // nav hidden on page 4 (.signin)
                if (page < OnboardingFlowLogic.STEP_AUTH) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "‹ Back",
                            color = HtmlMuted,
                            fontSize = 15.sp,
                            modifier = Modifier
                                .alpha(if (page > 0) 1f else 0f)
                                .clickable(enabled = page > 0) {
                                    val prev = OnboardingFlowLogic.previousStep(page)
                                    scope.launch { pagerState.animateScrollToPage(prev) }
                                }
                                .padding(8.dp)
                        )
                        Text(
                            "Skip",
                            color = HtmlCyan,
                            fontSize = 15.sp,
                            modifier = Modifier
                                .alpha(if (page < 3) 1f else 0f)
                                .clickable(enabled = page < 3) {
                                    finishOrGoAuth()
                                }
                                .padding(8.dp)
                        )
                    }
                }

                HorizontalPager(
                    state = pagerState,
                    userScrollEnabled = !showEmailForm,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) { current ->
                    when (current) {
                        // Screen 1 — Meet NEXA
                        0 -> Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                androidx.compose.foundation.Image(
                                    painter = androidx.compose.ui.res.painterResource(ai.nexa.personal.R.drawable.nexa_brand_logo),
                                    contentDescription = "NEXA ONE Logo",
                                    modifier = Modifier
                                        .size(86.dp)
                                        .clip(RoundedCornerShape(22.dp))
                                )
                                HtmlPill("NEXA ONE")
                                GradientHeading("Meet ", "NEXA", fontSize = 40.sp)
                                Text(
                                    "Your private AI assistant",
                                    color = Color.White,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    "Voice-first intelligence with encrypted local memory, offline vision and hands-free device control.",
                                    color = HtmlMuted,
                                    fontSize = 14.sp,
                                    lineHeight = 20.sp,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(bottom = 4.dp)
                                )
                            }
                            HtmlFeatureCard(HtmlIcon.LOCK, "Encrypted local brain", "Local-first, with Room + SQLCipher")
                            HtmlFeatureCard(HtmlIcon.MIC, "Speaks your language", "English, Hindi and Assamese voice")
                            HtmlFeatureCard(HtmlIcon.CLOUD, "Backup, your choice", "Optional Google / Email preference backup")
                        }

                        // Screen 2 — What NEXA can do
                        1 -> Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            GradientHeading("What ", "NEXA", suffix = " can do", fontSize = 27.sp)
                            Text(
                                "Built natively for speed, privacy and offline reliability.",
                                color = HtmlMuted,
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                modifier = Modifier.padding(bottom = 4.dp)
                            )
                            HtmlFeatureCard(HtmlIcon.CHAT, "AI Assistant", "Natural conversation, search, summaries and context-aware replies.")
                            HtmlFeatureCard(HtmlIcon.LOCK, "Local Brain & Encrypted Memory", "SQLCipher + Android Keystore AES-256-GCM keeps your memories on-device.")
                            HtmlFeatureCard(HtmlIcon.MIC, "Voice & Hey NEXA", "Offline Sherpa-ONNX wake word, 7 voice styles and noise-gated speech.")
                            HtmlFeatureCard(HtmlIcon.CAMERA, "Camera Vision & PaddleOCR", "EfficientDet-Lite0 object detection and offline receipt OCR.")
                            HtmlFeatureCard(HtmlIcon.BOLT, "Automation & Control Studio", "Floating Bubble, device controls, routines and 23 glass themes.")
                            Text(
                                "More ways NEXA helps",
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                            HtmlFeatureCard(HtmlIcon.WAVE, "Talk your way", "English, Hindi or Assamese. Just speak and NEXA answers by voice.")
                            HtmlFeatureCard(HtmlIcon.CAMERA, "Show NEXA anything", "Use the camera or a photo and ask what it is.")
                            HtmlFeatureCard(HtmlIcon.PHONE, "Hands-free phone control", "Open apps, call, and set torch, brightness and volume by voice. Optional screen control lets NEXA tap and type in other apps.")
                            HtmlFeatureCard(HtmlIcon.COMPASS, "Search, maps and music", "Find things, weather, news and scores, get directions and play songs or videos.")
                            HtmlFeatureCard(HtmlIcon.BRAIN, "Remembers you", "Keeps your name, notes and important dates, and reminds you before them.")
                            HtmlFeatureCard(HtmlIcon.PALETTE, "Make it yours", "Pick a male or female voice and your favourite theme.")
                        }

                        // Screen 3 — Privacy & Safety
                        2 -> Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(72.dp)
                                        .shadow(24.dp, RoundedCornerShape(22.dp), ambientColor = Color(0x4022D3EE), spotColor = Color(0x4022D3EE))
                                        .clip(RoundedCornerShape(22.dp))
                                        .background(HtmlIconGradient),
                                    contentAlignment = Alignment.Center
                                ) {
                                    HtmlSvgIcon(HtmlIcon.SHIELD_CHECK, size = 40.dp)
                                }
                                GradientHeading("Privacy & ", "Safety", fontSize = 27.sp)
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(HtmlCardGradient)
                                    .border(1.dp, Color(0x1FFFFFFF), RoundedCornerShape(20.dp))
                            ) {
                                val items = listOf(
                                    "You control the microphone and camera. NEXA never activates them without your intent.",
                                    "Your memories are encrypted and stay on your device.",
                                    "The “Hey NEXA” wake word works offline.",
                                    "Object detection and receipt OCR run on your device.",
                                    "Screen reading and UI control work only when you turn them on.",
                                    "Cloud backup of preferences is optional."
                                )
                                items.forEachIndexed { idx, line ->
                                    if (idx > 0) {
                                        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x14FFFFFF)))
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(28.dp)
                                                .clip(RoundedCornerShape(9.dp))
                                                .background(HtmlIconGradient),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            HtmlSvgIcon(HtmlIcon.CHECK, size = 17.dp)
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Text(
                                            line,
                                            color = HtmlLightText,
                                            fontSize = 12.5.sp,
                                            lineHeight = 18.sp,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                            Text(
                                "Your privacy, your control.",
                                color = HtmlMuted,
                                fontSize = 14.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        // Screen 4 — Permissions & Setup
                        3 -> Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            GradientHeading("Permissions & ", "Setup", fontSize = 27.sp)
                            Text(
                                "You control every permission. Allow only what you want.",
                                color = HtmlMuted,
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                modifier = Modifier.padding(bottom = 4.dp)
                            )
                            HtmlPermissionCard(
                                icon = HtmlIcon.MIC,
                                title = "Microphone",
                                desc = "Required for voice. Commands, calls and Hey NEXA.",
                                buttonLabel = if (micGranted) "✓ Done" else "Allow",
                                enabled = !micGranted,
                                onClick = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) }
                            )
                            HtmlPermissionCard(
                                icon = HtmlIcon.CAMERA,
                                title = "Camera",
                                desc = "Required for vision. Object detection and OCR.",
                                buttonLabel = if (camGranted) "✓ Done" else "Allow",
                                enabled = !camGranted,
                                onClick = { camLauncher.launch(Manifest.permission.CAMERA) }
                            )
                            HtmlPermissionCard(
                                icon = HtmlIcon.BELL,
                                title = "Notifications",
                                desc = "Optional. Listening status and reminders.",
                                buttonLabel = if (notifGranted) "✓ Done" else "Allow",
                                enabled = !notifGranted,
                                onClick = {
                                    if (Build.VERSION.SDK_INT >= 33) {
                                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                }
                            )
                            HtmlPermissionCard(
                                icon = HtmlIcon.ACCESSIBILITY,
                                title = "Accessibility",
                                desc = "Optional. Hands-free screen reading and control.",
                                buttonLabel = if (accessibilityOpened) "✓ Done" else "Open",
                                enabled = true,
                                onClick = {
                                    accessibilityOpened = true
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    }
                                }
                            )
                        }

                        // Screen 5 — Sign in to NEXA ONE
                        else -> Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)
                        ) {
                            androidx.compose.foundation.Image(
                                painter = androidx.compose.ui.res.painterResource(ai.nexa.personal.R.drawable.nexa_brand_logo),
                                contentDescription = "NEXA ONE Logo",
                                modifier = Modifier
                                    .size(80.dp)
                                    .clip(RoundedCornerShape(20.dp))
                            )
                            HtmlPill("NEXA ONE")
                            GradientHeading("Sign in to ", "NEXA ONE", fontSize = 27.sp)
                            Text(
                                "Connect Google or Email for cloud preferences backup. Local encrypted memory stays on-device.",
                                color = HtmlMuted,
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                textAlign = TextAlign.Center
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf("Encrypted on-device", "Optional backup", "Your control").forEach { chip ->
                                    Text(
                                        chip,
                                        color = HtmlChipCyan,
                                        fontSize = 11.sp,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(Color(0x1222D3EE))
                                            .border(1.dp, Color(0x4022D3EE), CircleShape)
                                            .padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }

                            if (!showEmailForm) {
                                // White Google button (.auth.gg)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .shadow(20.dp, RoundedCornerShape(18.dp), ambientColor = Color(0x558B5CF6), spotColor = Color(0x558B5CF6))
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(Color.White)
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
                                        }
                                        .padding(16.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    GoogleLogoSvg(modifier = Modifier.size(21.dp))
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        if (authBusy) "Signing in…" else "Continue with Google",
                                        color = Color(0xFF18181B),
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                Text("OR", color = HtmlMuted, fontSize = 12.5.sp)

                                // Email button (.auth)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(
                                            Brush.linearGradient(listOf(Color(0x1F22D3EE), Color(0x2B8B5CF6)))
                                        )
                                        .border(1.dp, Color(0x5522D3EE), RoundedCornerShape(18.dp))
                                        .clickable(enabled = !authBusy) { showEmailForm = true }
                                        .padding(16.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    HtmlSvgIcon(HtmlIcon.MAIL, size = 21.dp)
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        "Continue with Email",
                                        color = Color.White,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            } else {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(20.dp))
                                        .background(HtmlCardGradient)
                                        .border(1.dp, Color(0x1FFFFFFF), RoundedCornerShape(20.dp))
                                        .padding(16.dp)
                                ) {
                                    Text(
                                        if (isRegisterMode) "Create account" else "Sign in with Email",
                                        color = Color.White,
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
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(HtmlGradientBrush)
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
                                            }
                                            .padding(vertical = 14.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            if (authBusy) "Please wait…" else if (isRegisterMode) "Create Account" else "Sign In",
                                            color = HtmlBg,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(
                                            if (isRegisterMode) "Have an account? Sign in" else "New here? Register",
                                            color = HtmlCyan,
                                            fontSize = 12.sp,
                                            modifier = Modifier.clickable { isRegisterMode = !isRegisterMode }
                                        )
                                        Text(
                                            "Forgot password?",
                                            color = HtmlMuted,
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
                                        color = HtmlMuted,
                                        fontSize = 12.sp,
                                        modifier = Modifier.clickable { showEmailForm = false }
                                    )
                                }
                            }

                            if (authFeedback.isNotBlank()) {
                                Text(authFeedback, color = Color(0xFFFCA5A5), fontSize = 12.sp, textAlign = TextAlign.Center)
                                if (firebaseReady && NexaAuthManager.currentUser(context)?.isEmailVerified == false) {
                                    Text(
                                        "Resend verification email",
                                        color = HtmlCyan,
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

                            Text(
                                "‹ Back to setup",
                                color = HtmlMuted,
                                fontSize = 14.sp,
                                modifier = Modifier
                                    .clickable {
                                        showEmailForm = false
                                        scope.launch { pagerState.animateScrollToPage(OnboardingFlowLogic.STEP_PERMISSIONS) }
                                    }
                                    .padding(8.dp)
                            )

                            if (!firebaseReady) {
                                Text(
                                    "Continue offline (Local-first mode)",
                                    color = HtmlCyan,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .border(1.dp, Color(0x4022D3EE), RoundedCornerShape(14.dp))
                                        .clickable {
                                            NexaPrefs.markOnboardingCompleted()
                                            onFinished()
                                        }
                                        .padding(horizontal = 16.dp, vertical = 10.dp)
                                )
                            }

                            Spacer(Modifier.height(4.dp))
                            NexaLegalConsentFooter(
                                onOpenTerms = { showTermsDialog = true },
                                onOpenPrivacy = { showPrivacyDialog = true }
                            )
                        }
                    }
                }

                // .dots and #next (hidden on page 4 .signin)
                if (page < OnboardingFlowLogic.STEP_AUTH) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        for (i in 0..3) {
                            val active = i == page
                            val w by animateDpAsState(if (active) 28.dp else 9.dp, tween(300), label = "dotW")
                            Box(
                                modifier = Modifier
                                    .height(9.dp)
                                    .width(w)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(
                                        if (active) HtmlGradientBrush
                                        else Brush.horizontalGradient(listOf(Color(0x33FFFFFF), Color(0x33FFFFFF)))
                                    )
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(HtmlGradientBrush)
                            .clickable {
                                if (page < OnboardingFlowLogic.STEP_PERMISSIONS) {
                                    val next = OnboardingFlowLogic.nextStep(page)
                                    scope.launch { pagerState.animateScrollToPage(next) }
                                } else {
                                    finishOrGoAuth()
                                }
                            }
                            .padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (page < OnboardingFlowLogic.STEP_PERMISSIONS) "Next" else "Get Started",
                            color = HtmlBg,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
        if (showTermsDialog) {
            NexaTermsScreen(onDismiss = { showTermsDialog = false })
        }
        if (showPrivacyDialog) {
            NexaPrivacyPolicyScreen(onDismiss = { showPrivacyDialog = false })
        }
    }
}

@Composable
private fun HtmlFloatingOrb() {
    val inf = rememberInfiniteTransition(label = "orbFloat")
    val dy by inf.animateFloat(
        initialValue = 0f,
        targetValue = -7f,
        animationSpec = infiniteRepeatable(tween(2000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "orbDy"
    )
    Box(
        modifier = Modifier
            .padding(6.dp)
            .offset(y = dy.dp)
            .size(112.dp)
            .shadow(28.dp, CircleShape, ambientColor = Color(0x668B5CF6), spotColor = Color(0x668B5CF6))
            .clip(CircleShape)
            .border(1.dp, Color(0x9922D3EE), CircleShape)
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to Color.White,
                    0.18f to HtmlCyan,
                    0.52f to HtmlViolet,
                    0.90f to Color(0xFF0B0B18),
                    center = Offset(size.width * 0.36f, size.height * 0.30f),
                    radius = size.maxDimension * 0.72f
                )
            )
        }
    }
}

@Composable
private fun HtmlPill(text: String) {
    Text(
        text = text,
        color = HtmlCyan,
        fontSize = 11.sp,
        letterSpacing = 6.sp,
        modifier = Modifier
            .clip(CircleShape)
            .border(1.dp, Color(0x26FFFFFF), CircleShape)
            .padding(start = 18.dp, end = 12.dp, top = 8.dp, bottom = 8.dp)
    )
}

@Composable
private fun GradientHeading(
    prefix: String,
    highlighted: String,
    suffix: String = "",
    fontSize: androidx.compose.ui.unit.TextUnit
) {
    val text = buildAnnotatedString {
        append(prefix)
        withStyle(SpanStyle(brush = HtmlGradientBrush)) {
            append(highlighted)
        }
        append(suffix)
    }
    Text(
        text = text,
        style = TextStyle(
            color = Color.White,
            fontSize = fontSize,
            fontWeight = FontWeight.Bold
        )
    )
}

@Composable
private fun HtmlFeatureCard(icon: HtmlIcon, title: String, subtitle: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(HtmlCardGradient)
            .border(1.dp, Color(0x1FFFFFFF), RoundedCornerShape(20.dp))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(HtmlIconGradient),
            contentAlignment = Alignment.Center
        ) {
            HtmlSvgIcon(icon, size = 21.dp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(3.dp))
            Text(subtitle, color = HtmlMuted, fontSize = 12.5.sp, lineHeight = 18.sp)
        }
    }
}

@Composable
private fun HtmlPermissionCard(
    icon: HtmlIcon,
    title: String,
    desc: String,
    buttonLabel: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(HtmlCardGradient)
            .border(1.dp, Color(0x1FFFFFFF), RoundedCornerShape(20.dp))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(HtmlIconGradient),
            contentAlignment = Alignment.Center
        ) {
            HtmlSvgIcon(icon, size = 21.dp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(3.dp))
            Text(desc, color = HtmlMuted, fontSize = 12.5.sp, lineHeight = 18.sp)
        }
        Spacer(Modifier.width(10.dp))
        Text(
            buttonLabel,
            color = HtmlSvgCyan,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0x1C22D3EE))
                .border(1.dp, Color(0x6622D3EE), RoundedCornerShape(12.dp))
                .clickable(enabled = enabled) { onClick() }
                .padding(horizontal = 13.dp, vertical = 9.dp)
        )
    }
}

@Composable
private fun HtmlSvgIcon(icon: HtmlIcon, size: Dp) {
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension / 24f
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun p(block: Path.() -> Unit): Path = Path().apply(block)
        fun DrawScope.strokePath(path: Path) = drawPath(path, color = HtmlSvgCyan, style = stroke)

        when (icon) {
            HtmlIcon.LOCK -> {
                strokePath(p {
                    moveTo(6f * s, 10f * s); lineTo(18f * s, 10f * s); lineTo(18f * s, 20f * s); lineTo(6f * s, 20f * s); close()
                    moveTo(8.5f * s, 10f * s); lineTo(8.5f * s, 7f * s)
                    cubicTo(8.5f * s, 5.07f * s, 10.07f * s, 3.5f * s, 12f * s, 3.5f * s)
                    cubicTo(13.93f * s, 3.5f * s, 15.5f * s, 5.07f * s, 15.5f * s, 7f * s); lineTo(15.5f * s, 10f * s)
                })
            }
            HtmlIcon.MIC -> {
                strokePath(p {
                    moveTo(9f * s, 6f * s); lineTo(9f * s, 11f * s)
                    cubicTo(9f * s, 12.66f * s, 10.34f * s, 14f * s, 12f * s, 14f * s)
                    cubicTo(13.66f * s, 14f * s, 15f * s, 12.66f * s, 15f * s, 11f * s); lineTo(15f * s, 6f * s)
                    cubicTo(15f * s, 4.34f * s, 13.66f * s, 3f * s, 12f * s, 3f * s)
                    cubicTo(10.34f * s, 3f * s, 9f * s, 4.34f * s, 9f * s, 6f * s)
                    moveTo(6f * s, 11f * s)
                    cubicTo(6f * s, 14.31f * s, 8.69f * s, 17f * s, 12f * s, 17f * s)
                    cubicTo(15.31f * s, 17f * s, 18f * s, 14.31f * s, 18f * s, 11f * s)
                    moveTo(12f * s, 17f * s); lineTo(12f * s, 21f * s)
                })
            }
            HtmlIcon.CLOUD -> {
                strokePath(p {
                    moveTo(7f * s, 18f * s)
                    cubicTo(4.79f * s, 18f * s, 3f * s, 16.21f * s, 3f * s, 14f * s)
                    cubicTo(3f * s, 11.79f * s, 4.79f * s, 10f * s, 7f * s, 10f * s)
                    cubicTo(7.4f * s, 7.1f * s, 9.9f * s, 5f * s, 12.8f * s, 5.2f * s)
                    cubicTo(15.2f * s, 5.4f * s, 17f * s, 7.1f * s, 17f * s, 9f * s)
                    cubicTo(19.5f * s, 9f * s, 21.5f * s, 11f * s, 21.5f * s, 13.5f * s)
                    cubicTo(21.5f * s, 16f * s, 19.5f * s, 18f * s, 17f * s, 18f * s); close()
                })
            }
            HtmlIcon.CHAT -> {
                strokePath(p {
                    moveTo(4f * s, 5f * s); lineTo(20f * s, 5f * s); lineTo(20f * s, 16f * s)
                    lineTo(9f * s, 16f * s); lineTo(4f * s, 20f * s); close()
                })
            }
            HtmlIcon.CAMERA -> {
                strokePath(p {
                    moveTo(4f * s, 7f * s); lineTo(8f * s, 7f * s); lineTo(10f * s, 5f * s)
                    lineTo(14f * s, 5f * s); lineTo(16f * s, 7f * s); lineTo(20f * s, 7f * s)
                    lineTo(20f * s, 19f * s); lineTo(4f * s, 19f * s); close()
                })
                drawCircle(HtmlSvgCyan, radius = 3.1f * s, center = Offset(12f * s, 13f * s), style = stroke)
            }
            HtmlIcon.BOLT -> {
                strokePath(p {
                    moveTo(13f * s, 3f * s); lineTo(5f * s, 14f * s); lineTo(11f * s, 14f * s)
                    lineTo(10f * s, 21f * s); lineTo(18f * s, 10f * s); lineTo(12f * s, 10f * s); close()
                })
            }
            HtmlIcon.WAVE -> {
                strokePath(p {
                    moveTo(4f * s, 10f * s); lineTo(4f * s, 14f * s)
                    moveTo(8f * s, 6f * s); lineTo(8f * s, 18f * s)
                    moveTo(12f * s, 3f * s); lineTo(12f * s, 21f * s)
                    moveTo(16f * s, 7f * s); lineTo(16f * s, 17f * s)
                    moveTo(20f * s, 10f * s); lineTo(20f * s, 14f * s)
                })
            }
            HtmlIcon.PHONE -> {
                strokePath(p {
                    moveTo(7f * s, 3f * s); lineTo(17f * s, 3f * s); lineTo(17f * s, 21f * s); lineTo(7f * s, 21f * s); close()
                    moveTo(11f * s, 18f * s); lineTo(13f * s, 18f * s)
                })
            }
            HtmlIcon.COMPASS -> {
                drawCircle(HtmlSvgCyan, radius = 9f * s, center = Offset(12f * s, 12f * s), style = stroke)
                strokePath(p {
                    moveTo(15f * s, 9f * s); lineTo(13f * s, 13f * s); lineTo(9f * s, 15f * s); lineTo(11f * s, 11f * s); close()
                })
            }
            HtmlIcon.BRAIN -> {
                strokePath(p {
                    moveTo(12f * s, 6f * s); lineTo(12f * s, 18f * s)
                    moveTo(12f * s, 6f * s); cubicTo(9f * s, 4f * s, 5f * s, 5f * s, 5f * s, 8.5f * s)
                    cubicTo(4f * s, 10f * s, 4f * s, 14f * s, 6f * s, 15.5f * s)
                    cubicTo(6f * s, 18f * s, 9f * s, 19.5f * s, 12f * s, 18f * s)
                    moveTo(12f * s, 6f * s); cubicTo(15f * s, 4f * s, 19f * s, 5f * s, 19f * s, 8.5f * s)
                    cubicTo(20f * s, 10f * s, 20f * s, 14f * s, 18f * s, 15.5f * s)
                    cubicTo(18f * s, 18f * s, 15f * s, 19.5f * s, 12f * s, 18f * s)
                })
            }
            HtmlIcon.PALETTE -> {
                drawCircle(HtmlSvgCyan, radius = 9f * s, center = Offset(12f * s, 12f * s), style = stroke)
                drawCircle(HtmlSvgCyan, radius = 1.2f * s, center = Offset(8f * s, 10f * s))
                drawCircle(HtmlSvgCyan, radius = 1.2f * s, center = Offset(12f * s, 7.5f * s))
                drawCircle(HtmlSvgCyan, radius = 1.2f * s, center = Offset(16f * s, 10f * s))
            }
            HtmlIcon.SHIELD_CHECK -> {
                strokePath(p {
                    moveTo(12f * s, 3f * s); lineTo(4f * s, 6f * s); lineTo(4f * s, 11f * s)
                    cubicTo(4f * s, 16f * s, 7.5f * s, 19.5f * s, 12f * s, 21f * s)
                    cubicTo(16.5f * s, 19.5f * s, 20f * s, 16f * s, 20f * s, 11f * s)
                    lineTo(20f * s, 6f * s); close()
                    moveTo(8.5f * s, 12f * s); lineTo(11f * s, 14.5f * s); lineTo(15.5f * s, 9.5f * s)
                })
            }
            HtmlIcon.CHECK -> {
                strokePath(p {
                    moveTo(5f * s, 12.5f * s); lineTo(9.5f * s, 17f * s); lineTo(19f * s, 7.5f * s)
                })
            }
            HtmlIcon.BELL -> {
                strokePath(p {
                    moveTo(6f * s, 16f * s); lineTo(6f * s, 11f * s)
                    cubicTo(6f * s, 7.69f * s, 8.69f * s, 5f * s, 12f * s, 5f * s)
                    cubicTo(15.31f * s, 5f * s, 18f * s, 7.69f * s, 18f * s, 11f * s)
                    lineTo(18f * s, 16f * s); lineTo(20f * s, 18f * s); lineTo(4f * s, 18f * s); close()
                    moveTo(10f * s, 21f * s); lineTo(14f * s, 21f * s)
                })
            }
            HtmlIcon.ACCESSIBILITY -> {
                drawCircle(HtmlSvgCyan, radius = 1.5f * s, center = Offset(12f * s, 5.5f * s))
                strokePath(p {
                    moveTo(5f * s, 9f * s); lineTo(19f * s, 9f * s)
                    moveTo(12f * s, 9f * s); lineTo(12f * s, 15f * s); lineTo(8f * s, 21f * s)
                    moveTo(12f * s, 15f * s); lineTo(16f * s, 21f * s)
                })
            }
            HtmlIcon.MAIL -> {
                strokePath(p {
                    moveTo(3f * s, 6f * s); lineTo(21f * s, 6f * s); lineTo(21f * s, 18f * s); lineTo(3f * s, 18f * s); close()
                    moveTo(3f * s, 7f * s); lineTo(12f * s, 14f * s); lineTo(21f * s, 7f * s)
                })
            }
        }
    }
}

@Composable
private fun GoogleLogoSvg(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val s = size.minDimension / 48f
        val stroke = Stroke(width = 7.8f * s, cap = StrokeCap.Butt)
        // Official 4-color Google G arcs
        drawArc(
            color = Color(0xFFEA4335),
            startAngle = -145f,
            sweepAngle = 100f,
            useCenter = false,
            style = stroke
        )
        drawArc(
            color = Color(0xFFFBBC05),
            startAngle = 145f,
            sweepAngle = 70f,
            useCenter = false,
            style = stroke
        )
        drawArc(
            color = Color(0xFF34A853),
            startAngle = 45f,
            sweepAngle = 100f,
            useCenter = false,
            style = stroke
        )
        drawArc(
            color = Color(0xFF4285F4),
            startAngle = -10f,
            sweepAngle = 60f,
            useCenter = false,
            style = stroke
        )
        drawLine(
            color = Color(0xFF4285F4),
            start = Offset(24f * s, 24f * s),
            end = Offset(44f * s, 24f * s),
            strokeWidth = 7.5f * s
        )
    }
}
