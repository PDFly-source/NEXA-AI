package ai.nexa.personal.ui

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.nexa.personal.core.NexaBus
import ai.nexa.personal.core.NexaPerms
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.core.NexaState
import ai.nexa.personal.service.NexaWakeService
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun NexaApp() {
    val context = LocalContext.current
    val state by NexaBus.state.collectAsState()
    val amplitude by NexaBus.amplitude.collectAsState()
    val status by NexaBus.status.collectAsState()
    val recognizedSpeech by NexaBus.recognizedSpeech.collectAsState()
    val messages by NexaBus.messages.collectAsState()

    LaunchedEffect(recognizedSpeech, NexaPrefs.showWhatNexaHeard) {
        val shown = recognizedSpeech
        if (shown.isNotBlank() && NexaPrefs.showWhatNexaHeard) {
            delay(4_000L)
            if (NexaBus.recognizedSpeech.value == shown) NexaBus.clearRecognizedSpeech()
        }
    }
    val muted by NexaBus.muted.collectAsState()
    val wakeRunning by NexaBus.wakeRunning.collectAsState()
    val orbReaction by NexaBus.orbReaction.collectAsState()

    var activeThemeId by remember { mutableStateOf(NexaPrefs.themeId) }
    val activeTheme = remember(activeThemeId) { NexaColorThemes.byId(activeThemeId) }
    val accent by animateColorAsState(
        targetValue = activeTheme.primaryColor,
        animationSpec = tween(350),
        label = "nexaPrimaryAccent"
    )
    val secondaryAccent by animateColorAsState(
        targetValue = activeTheme.secondaryColor,
        animationSpec = tween(350),
        label = "nexaSecondaryAccent"
    )
    val lowEndDevice = remember(context) { isLowEndBlurDevice(context) }

    var onboardingInitialStep by androidx.compose.runtime.saveable.rememberSaveable {
        mutableIntStateOf(
            if (NexaPrefs.shouldShowOnboarding()) NexaPrefs.onboardingStep else 4
        )
    }
    var showOnboarding by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(ai.nexa.personal.auth.NexaAuthManager.shouldShowAuthGate(context))
    }
    LaunchedEffect(Unit) {
        if (ai.nexa.personal.auth.NexaAuthManager.ensureInitialized(context) &&
            !ai.nexa.personal.auth.NexaAuthManager.validateSession(context)
        ) {
            onboardingInitialStep = if (NexaPrefs.shouldShowOnboarding()) NexaPrefs.onboardingStep else 4
            showOnboarding = true
        } else {
            val signedUser = ai.nexa.personal.auth.NexaAuthManager.currentUser(context)
            if (signedUser != null && !signedUser.isAnonymous) {
                ai.nexa.personal.auth.NexaCloudAccountSync.refreshUiStateFromPrefs()
                if (NexaPrefs.cloudLastRestoredUid != signedUser.uid) {
                    val res = ai.nexa.personal.auth.NexaCloudAccountSync.restoreFromCloud(context, forceOnSignIn = false)
                    if (res is ai.nexa.personal.auth.SyncResult.Error) {
                        ai.nexa.personal.auth.NexaAccountBackupWorker.enqueueRestore(context)
                    }
                }
                if (NexaPrefs.cloudPendingChanges > 0) {
                    ai.nexa.personal.auth.NexaAccountBackupWorker.enqueueSync(context)
                }
            }
        }
    }
    var showSettings by remember { mutableStateOf(false) }
    var showType by remember { mutableStateOf(false) }
    var showProfile by remember { mutableStateOf(false) }
    var showSelfTest by remember { mutableStateOf(false) }
    var showPermissions by remember { mutableStateOf(false) }
    var showReport by remember { mutableStateOf(false) }
    var showProfileSettings by remember { mutableStateOf(false) }
    var showSavedMemoryDetail by remember { mutableStateOf(false) }
    var showReminderDetail by remember { mutableStateOf(false) }
    var showCalendar by remember { mutableStateOf(false) }
    var showPluginCenter by remember { mutableStateOf(false) }
    var showAutomations by remember { mutableStateOf(false) }
    var showHeyModal by remember { mutableStateOf(false) }
    var showCallModal by remember { mutableStateOf(false) }
    var showVisionModal by remember { mutableStateOf(false) }
    var visionInitialMode by remember { mutableStateOf("auto") }
    var typed by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }
    var showReactionTray by remember { mutableStateOf(false) }
    var reactionNote by remember { mutableStateOf("") }
    var showProactiveHub by remember { mutableStateOf(false) }
    var showAmbientDesk by remember { mutableStateOf(false) }
    var activeCommandMode by remember { mutableStateOf(CommandCenterMode.TALK) }
    var quickActionOrder by remember { mutableStateOf(NexaCommandCenterLogic.loadQuickActionOrder(context)) }
    var briefingPages by remember { mutableStateOf<List<BriefingCardItem>>(emptyList()) }
    var activeMission by remember { mutableStateOf<ai.nexa.personal.power.NexaMission?>(null) }
    var guardianState by remember { mutableStateOf(NexaCommandCenterLogic.loadGuardianState(context)) }
    var stage3Snapshot by remember { mutableStateOf(NexaCommandCenterLogic.loadStage3Snapshot(context)) }
    var dayTimeline by remember { mutableStateOf<List<DayTimelineEntry>>(emptyList()) }
    var memoryCount by remember { mutableIntStateOf(0) }
    var latestMemoryText by remember { mutableStateOf<String?>(null) }
    var latestMemoryKey by remember { mutableStateOf<String?>(null) }
    var commandResultBanner by remember { mutableStateOf<String?>(null) }
    var isOnlineVerified by remember { mutableStateOf(false) }
    val appScope = rememberCoroutineScope()
    val centralAuthState by ai.nexa.personal.auth.NexaAuthManager.authState.collectAsState()
    var wasSignedIn by remember { mutableStateOf(centralAuthState.isSignedIn) }

    fun refreshCommandCenterData() {
        appScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val pages = NexaCommandCenterLogic.loadHomeCarouselPages(context)
            val missions = runCatching { ai.nexa.personal.power.MissionAgentEngine.listAll() }.getOrDefault(emptyList())
            val active = missions.firstOrNull { it.status == ai.nexa.personal.power.MissionStatus.ACTIVE }
            val guardian = NexaCommandCenterLogic.loadGuardianState(context)
            val s3 = NexaCommandCenterLogic.loadStage3Snapshot(context)
            val reminders = runCatching { ai.nexa.personal.service.NexaAlarmStore.listAll() }.getOrDefault(emptyList())
            val calGranted = androidx.core.content.ContextCompat.checkSelfPermission(
                context, Manifest.permission.READ_CALENDAR
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            val calEvents = if (calGranted) {
                val now = System.currentTimeMillis()
                runCatching { ai.nexa.personal.power.NexaCalendarEngine.listEvents(context, now, now + 86_400_000L) }.getOrDefault(emptyList())
            } else emptyList()
            val tl = NexaCommandCenterLogic.buildDayTimelineFromData(reminders, calEvents)
            val facts = runCatching { ai.nexa.personal.memory.room.RoomBackedNexaMemory(context).factsList() }.getOrDefault(emptyList())
            val cm = context.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
            val netCaps = cm?.getNetworkCapabilities(cm.activeNetwork)
            val online = netCaps?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                netCaps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                briefingPages = pages
                activeMission = active
                guardianState = guardian
                stage3Snapshot = s3
                dayTimeline = tl
                memoryCount = facts.size
                latestMemoryKey = facts.firstOrNull()?.first
                latestMemoryText = facts.firstOrNull()?.let { "${it.first}: ${it.second}" }
                isOnlineVerified = online
            }
        }
    }

    LaunchedEffect(tick, showProactiveHub, showAutomations, showSavedMemoryDetail, showReminderDetail, showCalendar) {
        refreshCommandCenterData()
    }

    androidx.compose.runtime.DisposableEffect(context) {
        val filter = android.content.IntentFilter().apply {
            addAction(android.content.Intent.ACTION_BATTERY_CHANGED)
            addAction(android.content.Intent.ACTION_POWER_CONNECTED)
            addAction(android.content.Intent.ACTION_POWER_DISCONNECTED)
        }
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(ctx: android.content.Context?, intent: android.content.Intent?) {
                val latest = NexaCommandCenterLogic.loadGuardianState(context)
                if (latest.batteryPct != guardianState.batteryPct || latest.isCharging != guardianState.isCharging) {
                    guardianState = latest
                }
            }
        }
        runCatching {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, android.content.Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                context.registerReceiver(receiver, filter)
            }
        }
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    fun executeHomeCommand(rawCommand: String) {
        appScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val routed = ai.nexa.personal.ai.NexaRouter.route(context, rawCommand)
            val reply = routed ?: "Command not matched locally. Opening Type to NEXA."
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                commandResultBanner = reply
                NexaBus.setStatus(reply.take(72))
                if (routed == null) {
                    typed = rawCommand
                    showType = true
                }
                refreshCommandCenterData()
            }
        }
    }

    fun navigateToSignInAfterSignOut() {
        showSettings = false
        showType = false
        showProfile = false
        showSelfTest = false
        showPermissions = false
        showReport = false
        showProfileSettings = false
        showSavedMemoryDetail = false
        showReminderDetail = false
        showCalendar = false
        showPluginCenter = false
        showAutomations = false
        showHeyModal = false
        showCallModal = false
        showVisionModal = false
        showReactionTray = false
        onboardingInitialStep = OnboardingFlowLogic.STEP_AUTH
        showOnboarding = true
    }

    LaunchedEffect(centralAuthState.isSignedIn) {
        if (wasSignedIn && !centralAuthState.isSignedIn &&
            ai.nexa.personal.auth.NexaAuthManager.isFirebaseConfigured(context)
        ) {
            navigateToSignInAfterSignOut()
        }
        wasSignedIn = centralAuthState.isSignedIn
    }

    val cameraOpenRequest by NexaBus.cameraOpenRequest.collectAsState()
    LaunchedEffect(cameraOpenRequest) {
        val mode = cameraOpenRequest
        if (mode != null) {
            visionInitialMode = mode
            showVisionModal = true
            NexaBus.consumeCameraOpenRequest()
        }
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val meta = runCatching {
                var name = uri.lastPathSegment ?: "document"
                var size = -1L
                context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        name = c.getString(0) ?: name
                        if (!c.isNull(1)) size = c.getLong(1)
                    }
                }
                val mime = context.contentResolver.getType(uri).orEmpty()
                val preview = if (mime.startsWith("text/") || name.endsWith(".txt", true) || name.endsWith(".md", true) || name.endsWith(".json", true)) {
                    context.contentResolver.openInputStream(uri)?.use { inp ->
                        val buf = ByteArray(240)
                        val n = inp.read(buf)
                        if (n > 0) String(buf, 0, n, Charsets.UTF_8).replace("\n", " ").trim() else ""
                    }.orEmpty()
                } else ""
                buildString {
                    append("$name ($mime")
                    if (size >= 0) append(", ${size}B")
                    append(")")
                    if (preview.isNotBlank()) append(" — $preview")
                }
            }.getOrDefault(uri.toString())
            NexaPrefs.lastPickedDocumentSummary = meta
            ai.nexa.personal.plugins.NexaPluginStateStore.recordResult(
                "file_photo",
                ai.nexa.personal.plugins.NexaPluginStatus.ACTIVE,
                "Selected: $meta"
            )
            NexaBus.setStatus("Selected document: ${meta.take(90)}")
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri).orEmpty().ifBlank { "image" }
            ai.nexa.personal.plugins.NexaPluginStateStore.recordResult(
                "gallery",
                ai.nexa.personal.plugins.NexaPluginStatus.ACTIVE,
                "Selected photo ($mime): ${uri.lastPathSegment ?: uri}"
            )
            NexaBus.setStatus("Selected photo from Photo Picker.")
        }
    }

    val pickerRequest by NexaBus.pickerRequest.collectAsState()
    LaunchedEffect(pickerRequest) {
        when (pickerRequest) {
            "document" -> {
                documentPickerLauncher.launch(arrayOf("*/*"))
                NexaBus.consumePickerRequest()
            }
            "photo" -> {
                photoPickerLauncher.launch(
                    androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
                NexaBus.consumePickerRequest()
            }
        }
    }

    val deepLinkRequest by NexaBus.deepLinkRequest.collectAsState()
    LaunchedEffect(deepLinkRequest) {
        val link = deepLinkRequest?.lowercase()
        if (link != null) {
            when {
                link.contains("ota") || link.contains("settings") || link.contains("notification") -> {
                    showProfileSettings = true
                }
                link.contains("reminder") -> {
                    showReminderDetail = true
                }
                link.contains("calendar") -> {
                    showCalendar = true
                }
                link.contains("plugin") -> {
                    showPluginCenter = true
                }
                link.contains("automation") || link.contains("mission") -> {
                    showAutomations = true
                }
                link.contains("vision") || link.contains("camera") -> {
                    visionInitialMode = "auto"
                    showVisionModal = true
                }
                link.contains("translate") -> {
                    typed = "Translate: "
                    showType = true
                }
                link.contains("type") -> {
                    showType = true
                }
                link.contains("memory") -> {
                    showSavedMemoryDetail = true
                }
                link.contains("call_shield") -> {
                    showCallModal = true
                }
                link.contains("talk") -> {
                    NexaWakeService.talk(context)
                }
            }
            NexaBus.consumeDeepLinkRequest()
        }
    }

    // Keep Android system Back consistent with the visible in-app navigation.
    val hasOverlay = !showOnboarding && (showSettings || showType || showProfile || showSelfTest ||
        showPermissions || showReport || showProfileSettings || showSavedMemoryDetail ||
        showReminderDetail || showCalendar || showPluginCenter || showAutomations || showHeyModal ||
        showCallModal || showVisionModal || showReactionTray || showProactiveHub || showAmbientDesk)
    BackHandler(enabled = hasOverlay) {
        when {
            showAmbientDesk -> showAmbientDesk = false
            showProactiveHub -> showProactiveHub = false
            showVisionModal -> showVisionModal = false
            showCalendar -> showCalendar = false
            showPluginCenter -> { showPluginCenter = false; showSettings = false }
            showSavedMemoryDetail -> { showSavedMemoryDetail = false; showProfileSettings = true }
            showReminderDetail -> { showReminderDetail = false; showProfileSettings = true }
            showProfileSettings -> { showProfileSettings = false; showProfile = true }
            showSelfTest -> { showSelfTest = false; showProfile = true }
            showPermissions -> { showPermissions = false; showProfile = true }
            showReport -> { showReport = false; showProfile = true }
            showProfile -> showProfile = false
            showAutomations -> showAutomations = false
            // Hey NEXA is rendered above Settings, so dismiss it first.
            showHeyModal -> showHeyModal = false
            showCallModal -> showCallModal = false
            showSettings -> showSettings = false
            showType -> showType = false
            showReactionTray -> showReactionTray = false
        }
    }
    var reactionEmoji by remember { mutableStateOf("❤️") }

    val micGranted = NexaPerms.mic(context)
    val live = state != NexaState.PASSIVE_WAKE

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { tick++ }

    LaunchedEffect(Unit) {
        while (true) {
            delay(NexaColorThemes.AUTO_CYCLE_INTERVAL_MS)
            if (NexaPrefs.orbAutoCycle && !showSettings) {
                val next = NexaColorThemes.nextAfter(activeThemeId)
                activeThemeId = next.id
                NexaPrefs.themeId = next.id
                NexaPrefs.orbColor = next.primaryHex
                NexaPrefs.orbSecondaryColor = next.secondaryHex
            }
        }
    }

    LaunchedEffect(orbReaction) {
        if (orbReaction.isNotBlank()) {
            val parts = orbReaction.split("|", limit = 2)
            val kind = parts.firstOrNull().orEmpty()
            reactionEmoji = when (kind) {
                "hug" -> "🤗"
                "kiss" -> "😘"
                "like" -> "👍"
                "thanks" -> "🙏"
                "celebrate" -> "🎉"
                "laugh" -> "😂"
                "comfort" -> "🫶"
                "cheer" -> "✨"
                "surprise" -> "😮"
                "thinking" -> "💭"
                "heart", "love" -> "❤️"
                else -> "💖"
            }
            reactionNote = parts.getOrNull(1).orEmpty().ifBlank { "I’m right here with you." }
            showReactionTray = false
            delay(5200)
            reactionNote = ""
            NexaBus.clearOrbReaction()
        }
    }
    LaunchedEffect(reactionNote) { if (reactionNote.isNotBlank()) { delay(5200); if (orbReaction.isBlank()) reactionNote = "" } }

    LaunchedEffect(showSettings, showProfile, showSelfTest, showPermissions, showReport, showHeyModal, showAutomations) {
        while (showSettings || showProfile || showSelfTest || showPermissions || showReport || showHeyModal || showAutomations) {
            tick++
            delay(900)
        }
    }

    fun askPermissions() {
        permissionLauncher.launch(
            arrayOf(
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.POST_NOTIFICATIONS,
                Manifest.permission.READ_CONTACTS,
                Manifest.permission.CALL_PHONE,
                Manifest.permission.READ_CALL_LOG,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        )
    }

    CompositionLocalProvider(LocalNexaAccent provides accent, LocalNexaTheme provides activeTheme) {
    MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(primary = accent, secondary = secondaryAccent, tertiary = secondaryAccent)) {
    if (showOnboarding) {
        OnboardingScreen(
            accent = accent,
            secondaryAccent = secondaryAccent,
            initialStep = onboardingInitialStep,
            onFinished = {
                NexaPrefs.markOnboardingCompleted()
                showOnboarding = false
            }
        )
        return@MaterialTheme
    }
    Box(modifier = Modifier.fillMaxSize().background(NexaGlassTokens.ScreenBg)) {
        NexaBackdropGlow(primary = accent, secondary = secondaryAccent, lowEndDevice = lowEndDevice)
        AmbientGlow(accent = accent, secondaryAccent = secondaryAccent, state = state)

        LaunchedEffect(Unit) {
            ai.nexa.personal.audio.NexaSoundFeedback.playCue(context, ai.nexa.personal.audio.NexaCueType.BOOT)
        }

        val executing by NexaBus.executing.collectAsState()
        val taskOutcome by NexaBus.taskOutcome.collectAsState()
        LaunchedEffect(taskOutcome) {
            if (taskOutcome != NexaBus.NexaTaskOutcome.NONE) {
                delay(2200)
                NexaBus.clearTaskOutcome()
            }
        }
        val reducedMotion = remember(context) { NexaHomeTelemetry.isReducedMotion(context) }
        val powerManager = remember(context) { context.getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager }
        val batterySaver = powerManager?.isPowerSaveMode == true
        val batteryRestricted = remember(context, tick) { NexaCommandCenterLogic.isBatteryRestricted(context) }
        val livingState = remember(state, executing, taskOutcome, isOnlineVerified, guardianState.thermalWarning) {
            mapNexaStateToLivingState(
                state = state,
                executing = executing,
                isOffline = !isOnlineVerified,
                isError = taskOutcome == NexaBus.NexaTaskOutcome.FAILED,
                isSuccess = taskOutcome == NexaBus.NexaTaskOutcome.SUCCESS,
                isAlert = guardianState.thermalWarning != null,
                isOnline = isOnlineVerified
            )
        }
        val currentHour = remember(tick) { java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) }
        val greeting = remember(NexaPrefs.language, currentHour, guardianState.batteryPct, guardianState.isCharging, dayTimeline) {
            NexaCommandCenterLogic.buildLivingGreeting(
                languageCode = NexaPrefs.language,
                hour24 = currentHour,
                batteryPct = guardianState.batteryPct,
                isCharging = guardianState.isCharging,
                activeRemindersCount = dayTimeline.count { !it.isNowMarker }
            )
        }
        val suggestionChips = remember(currentHour, guardianState.batteryPct, guardianState.isCharging) {
            NexaCommandCenterLogic.buildContextSuggestionChips(
                hour24 = currentHour,
                batteryPct = guardianState.batteryPct,
                isCharging = guardianState.isCharging
            )
        }
        val heyNexaStatusUi = remember(micGranted, wakeRunning, NexaPrefs.heyNexa, NexaPrefs.wakeModelReady, batteryRestricted) {
            NexaCommandCenterLogic.evaluateHeyNexaStatus(
                micGranted = micGranted,
                wakeRunning = wakeRunning,
                heyNexaEnabled = NexaPrefs.heyNexa,
                wakeModelReady = NexaPrefs.wakeModelReady,
                batteryRestricted = batteryRestricted
            )
        }
        val missionProgress = activeMission?.let { m ->
            val total = m.steps.size.coerceAtLeast(1)
            m.completedSteps.toFloat() / total.toFloat()
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 18.dp)
        ) {
            NexaTopBar(
                accent = accent,
                wakeRunning = wakeRunning,
                onHistory = { showAutomations = true },
                onType = { showType = !showType },
                onSettings = { showSettings = !showSettings },
                onProfile = { showProfile = true },
                onTooltip = { label -> commandResultBanner = label }
            )

            Spacer(Modifier.height(4.dp))

            NexaHomeWeatherCard(
                context = context,
                accent = accent,
                secondaryAccent = secondaryAccent,
                batteryPct = guardianState.batteryPct,
                isCharging = guardianState.isCharging,
                reducedMotion = reducedMotion || batterySaver
            )

            Box(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Box(contentAlignment = Alignment.Center) {
                    OrbHalo(
                        accent = accent,
                        secondaryAccent = secondaryAccent,
                        amplitude = amplitude,
                        state = state,
                        reducedMotion = reducedMotion,
                        batterySaver = batterySaver
                    )
                    NexaOrb2HudStage(
                        state = state,
                        amplitude = amplitude,
                        accent = accent,
                        secondaryAccent = secondaryAccent,
                        muted = muted,
                        livingState = livingState,
                        reducedMotion = reducedMotion,
                        batterySaver = batterySaver,
                        orbSizeDp = 290f,
                        hudSizeDp = 316f,
                        taskProgress = missionProgress,
                        onLongPress = {
                            visionInitialMode = "auto"
                            showVisionModal = true
                        },
                        onSwipeLeft = {
                            val modes = CommandCenterMode.entries
                            val next = modes[(modes.indexOf(activeCommandMode) + 1) % modes.size]
                            activeCommandMode = next
                            NexaBus.setStatus("Mode: ${next.title}")
                        },
                        onSwipeRight = {
                            val modes = CommandCenterMode.entries
                            val prevIdx = (modes.indexOf(activeCommandMode) - 1 + modes.size) % modes.size
                            val prev = modes[prevIdx]
                            activeCommandMode = prev
                            NexaBus.setStatus("Mode: ${prev.title}")
                        },
                        onTap = {
                            if (!micGranted) {
                                askPermissions()
                            } else {
                                ai.nexa.personal.audio.NexaSoundFeedback.playCue(context, ai.nexa.personal.audio.NexaCueType.LISTENING)
                                NexaWakeService.talk(context)
                            }
                        }
                    )
                }
            }

            val isSpokenGreetingSpeech = recognizedSpeech.contains("Core mode:", ignoreCase = true)
            if (NexaPrefs.showWhatNexaHeard && recognizedSpeech.isNotBlank() && !isSpokenGreetingSpeech) {
                Text(
                    "Heard: $recognizedSpeech",
                    color = NexaText,
                    fontSize = 11.5.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                        .nexaGlassRow(accent, selected = false, radius = 14.dp)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
                Spacer(Modifier.height(4.dp))
            }
            if (!commandResultBanner.isNullOrBlank()) {
                Text(
                    text = commandResultBanner!!,
                    color = NexaText,
                    fontSize = 11.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                        .nexaGlassRow(accent, selected = true, radius = 14.dp)
                        .clickable { commandResultBanner = null }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
                Spacer(Modifier.height(4.dp))
            }
            StatusRow(status = status, accent = accent, state = state, wakeRunning = wakeRunning)

            Spacer(Modifier.height(8.dp))

            val runningMission = activeMission
            if (runningMission != null) {
                NexaActiveMissionLiveCard(
                    mission = runningMission,
                    accent = accent,
                    secondaryAccent = secondaryAccent,
                    onStop = {
                        ai.nexa.personal.power.MissionAgentEngine.setStatus(
                            runningMission.id,
                            ai.nexa.personal.power.MissionStatus.CANCELLED
                        )
                        refreshCommandCenterData()
                    },
                    onOpenStudio = { showAutomations = true }
                )
            } else if (briefingPages.isNotEmpty()) {
                NexaBriefingCarouselCard(
                    pages = briefingPages,
                    accent = accent,
                    secondaryAccent = secondaryAccent,
                    onAction = { item ->
                        when (item.actionCommand) {
                            "open_calendar" -> showCalendar = true
                            "open_reminders" -> showReminderDetail = true
                            "open_missions" -> showAutomations = true
                            "open_memory" -> showSavedMemoryDetail = true
                            "open_type" -> showType = true
                            "open_vision" -> {
                                visionInitialMode = "auto"
                                showVisionModal = true
                            }
                            else -> showProactiveHub = true
                        }
                    }
                )
            } else {
                NexaUpcomingReminderGlassPanel(
                    accent = accent,
                    secondaryAccent = secondaryAccent,
                    onClick = { showReminderDetail = true }
                )
            }

            Spacer(Modifier.height(8.dp))

            WaveformPill(
                amplitude = amplitude,
                state = state,
                accent = accent,
                secondaryAccent = secondaryAccent,
                muted = muted,
                isError = taskOutcome == NexaBus.NexaTaskOutcome.FAILED,
                isSuccess = taskOutcome == NexaBus.NexaTaskOutcome.SUCCESS,
                isCharging = guardianState.isCharging,
                reducedMotion = reducedMotion
            )

            Spacer(Modifier.height(14.dp))

            BottomControls(
                live = live,
                muted = muted,
                cameraActive = showVisionModal,
                accent = accent,
                secondaryAccent = secondaryAccent,
                onMic = {
                    if (!micGranted) {
                        askPermissions()
                        showSelfTest = true
                    } else {
                        ai.nexa.personal.audio.NexaSoundFeedback.playCue(context, ai.nexa.personal.audio.NexaCueType.LISTENING)
                        NexaWakeService.talk(context)
                    }
                },
                onMute = { NexaWakeService.toggleMute(context) },
                onHangUp = { NexaWakeService.hangUp(context) },
                onCamera = {
                    visionInitialMode = "auto"
                    showVisionModal = true
                }
            )

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            if (wakeRunning) accent.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.05f)
                        )
                        .border(
                            0.9.dp,
                            if (wakeRunning) accent.copy(alpha = 0.36f) else NexaMuted.copy(alpha = 0.25f),
                            RoundedCornerShape(999.dp)
                        )
                        .nexaInteractivePress(accent = accent, pressedScale = 0.94f) {
                            when {
                                !micGranted -> askPermissions()
                                wakeRunning -> showHeyModal = true
                                !NexaPrefs.heyNexa -> {
                                    NexaPrefs.heyNexa = true
                                    NexaWakeService.start(context)
                                    tick++
                                }
                                else -> showHeyModal = true
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = when {
                            !micGranted -> "Microphone permission needed"
                            wakeRunning -> "Hey NEXA is on"
                            NexaPrefs.heyNexa && !NexaPrefs.wakeModelReady -> "Wake-word pack not installed"
                            NexaPrefs.heyNexa -> "Starting wake listener"
                            else -> "Hey NEXA is off"
                        },
                        color = if (wakeRunning) accent else NexaMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        val motionPolicy = rememberNexaMotionPolicy()
        val navMs = motionPolicy.normalDurationMs
        val sheetEnter = NexaMotionTransitions.missionSheetEnter(motionPolicy)
        val sheetExit = NexaMotionTransitions.missionSheetExit(motionPolicy)
        val modalEnter = fadeIn(tween(navMs)) + scaleIn(tween(navMs), initialScale = 0.96f)
        val modalExit = fadeOut(tween(navMs)) + scaleOut(tween(navMs), targetScale = 0.96f)

        AnimatedVisibility(
            visible = showType,
            enter = NexaMotionTransitions.orbToChatEnter(motionPolicy),
            exit = NexaMotionTransitions.orbToChatExit(motionPolicy)
        ) {
            NexaChatGlassScreen(
                onClose = { showType = false },
                onOpenProfile = { showType = false; showProfile = true },
                onOpenAutomations = { showType = false; showAutomations = true }
            )
        }

        AnimatedVisibility(
            visible = showAutomations,
            enter = NexaMotionTransitions.missionSheetEnter(motionPolicy),
            exit = NexaMotionTransitions.missionSheetExit(motionPolicy)
        ) {
            NexaAutomationsPanel(onClose = { showAutomations = false })
        }

        AnimatedVisibility(visible = showSettings, enter = modalEnter, exit = modalExit) {
            SettingsPopover(
                accent = accent,
                themeId = activeThemeId,
                wakeRunning = wakeRunning,
                onSelectTheme = { selected ->
                    activeThemeId = selected.id
                    NexaPrefs.themeId = selected.id
                    NexaPrefs.orbColor = selected.primaryHex
                    NexaPrefs.orbSecondaryColor = selected.secondaryHex
                },
                onClose = { showSettings = false },
                onOpenProfile = { showSettings = false; showProfile = true },
                onHeyModal = { showHeyModal = true },
                onCallModal = { showSettings = false; showCallModal = true },
                tick = tick,
                onOpenPlugins = { showSettings = false; showPluginCenter = true }
            )
        }

        AnimatedVisibility(visible = showHeyModal, enter = modalEnter, exit = modalExit) {
            HeyNexaModal(onClose = { showHeyModal = false }, tick = tick)
        }

        AnimatedVisibility(visible = showCallModal, enter = modalEnter, exit = modalExit) {
            CallAssistantModal(onClose = { showCallModal = false }, tick = tick, onRefresh = { tick++ })
        }

        AnimatedVisibility(
            visible = showProfile,
            enter = NexaMotionTransitions.drillInEnter(motionPolicy),
            exit = NexaMotionTransitions.drillInExit(motionPolicy)
        ) {
            ProfileScreen(
                onClose = { showProfile = false },
                onSelfTest = {
                    showProfile = false
                    showSelfTest = true
                },
                onPermissions = { showProfile = false; showPermissions = true },
                onReport = { showProfile = false; showReport = true },
                onSettings = { showProfile = false; showProfileSettings = true },
                onSignOut = {
                    appScope.launch {
                        val res = ai.nexa.personal.auth.NexaAuthManager.signOutAndClearSession(context)
                        if (res is ai.nexa.personal.auth.AuthResult.Success) {
                            navigateToSignInAfterSignOut()
                        }
                    }
                },
                onOpenPlugins = { showProfile = false; showPluginCenter = true }
            )
        }

        if (showSelfTest) {
            SelfTestScreen(
                onBack = { showSelfTest = false; showProfile = true },
                onClose = { showSelfTest = false },
                onRequestMic = { askPermissions() },
                tick = tick
            )
        }

        if (showPermissions) {
            PermissionsScreen(
                onBack = { showPermissions = false; showProfile = true },
                onClose = { showPermissions = false },
                tick = tick,
                onRefresh = { tick++ }
            )
        }

        if (showReport) {
            ReportScreen(onBack = { showReport = false; showProfile = true }, onClose = { showReport = false })
        }
        if (showProfileSettings) {
            ProfileSettingsScreen(
                onBack = { showProfileSettings = false; showProfile = true },
                onClose = { showProfileSettings = false },
                onRunAgain = { showProfileSettings = false; showSelfTest = true; tick++ },
                onFeedback = { showProfileSettings = false; showReport = true },
                onSavedMemory = { showProfileSettings = false; showSavedMemoryDetail = true },
                onReminders = { showProfileSettings = false; showReminderDetail = true },
                onSignIn = {
                    showProfileSettings = false
                    onboardingInitialStep = OnboardingFlowLogic.STEP_AUTH
                    showOnboarding = true
                },
                onSignOutSuccess = {
                    navigateToSignInAfterSignOut()
                },
                onReplayOnboarding = {
                    showProfileSettings = false
                    onboardingInitialStep = 0
                    NexaPrefs.onboardingStep = 0
                    showOnboarding = true
                }
            )
        }
        AnimatedVisibility(
            visible = showSavedMemoryDetail,
            enter = NexaMotionTransitions.drillInEnter(motionPolicy),
            exit = NexaMotionTransitions.drillInExit(motionPolicy)
        ) {
            SavedByNexaScreen(
                onBack = { showSavedMemoryDetail = false; showProfileSettings = true },
                onClose = { showSavedMemoryDetail = false; showProfileSettings = false; showProfile = false }
            )
        }
        if (showReminderDetail) {
            RemindersDetailScreen(
                onBack = { showReminderDetail = false; showProfileSettings = true },
                onClose = { showReminderDetail = false; showProfileSettings = false; showProfile = false },
                onOpenCalendar = { showReminderDetail = false; showCalendar = true }
            )
        }
        AnimatedVisibility(visible = showCalendar, enter = sheetEnter, exit = sheetExit) {
            NexaCalendarScreen(
                onBack = { showCalendar = false },
                onClose = { showCalendar = false; showProfileSettings = false; showProfile = false }
            )
        }
        AnimatedVisibility(visible = showPluginCenter, enter = sheetEnter, exit = sheetExit) {
            NexaPluginCenterScreen(
                onBack = { showPluginCenter = false },
                onClose = { showPluginCenter = false }
            )
        }
        AnimatedVisibility(
            visible = showVisionModal,
            enter = NexaMotionTransitions.cameraFadeEnter(motionPolicy),
            exit = NexaMotionTransitions.cameraFadeExit(motionPolicy)
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable(onClick = { showVisionModal = false }),
                contentAlignment = Alignment.Center
            ) {
                Box(Modifier.clickable(enabled = false, onClick = {})) {
                    NexaVisionModal(initialMode = visionInitialMode, onClose = { showVisionModal = false })
                }
            }
        }
        NexaProactiveHubModal(
            visible = showProactiveHub,
            accent = accent,
            secondaryAccent = secondaryAccent,
            activeMode = activeCommandMode,
            guardian = guardianState,
            stage3 = stage3Snapshot,
            timeline = dayTimeline,
            memoryCount = memoryCount,
            latestMemory = latestMemoryText,
            onSelectMode = { mode ->
                activeCommandMode = mode
                showProactiveHub = false
                when (mode) {
                    CommandCenterMode.TALK -> if (micGranted) NexaWakeService.talk(context) else askPermissions()
                    CommandCenterMode.VISION -> { visionInitialMode = "auto"; showVisionModal = true }
                    CommandCenterMode.TYPE -> showType = true
                    CommandCenterMode.MISSION -> showAutomations = true
                    CommandCenterMode.STUDY -> { typed = "Study note: "; showType = true }
                    CommandCenterMode.CREATOR -> { typed = "Draft: "; showType = true }
                }
            },
            onOpenAmbientDesk = {
                showProactiveHub = false
                showAmbientDesk = true
            },
            onForgetLatestMemory = {
                val key = latestMemoryKey ?: return@NexaProactiveHubModal
                appScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { ai.nexa.personal.memory.room.RoomBackedNexaMemory(context).deleteFact(key) }
                    refreshCommandCenterData()
                }
            },
            onOpenPermissions = { showProactiveHub = false; showPermissions = true },
            onOpenCallShield = { showProactiveHub = false; showCallModal = true },
            onOpenVisionHistory = { showProactiveHub = false; visionInitialMode = "auto"; showVisionModal = true },
            onOpenMissions = { showProactiveHub = false; showAutomations = true },
            onOpenTypeWithPrompt = { prefix -> showProactiveHub = false; typed = prefix; showType = true },
            onDismiss = { showProactiveHub = false }
        )
        NexaAmbientDeskOverlay(
            visible = showAmbientDesk,
            accent = accent,
            greeting = greeting,
            weatherLine = briefingPages.firstOrNull()?.headline ?: "Ready",
            onTalk = {
                showAmbientDesk = false
                if (micGranted) NexaWakeService.talk(context) else askPermissions()
            },
            onExit = { showAmbientDesk = false }
        )
        val pendingGoogleCard by NexaBus.pendingGoogleSearch.collectAsState()
        if (pendingGoogleCard != null && !showOnboarding) {
            val card = pendingGoogleCard!!
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .systemBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 20.dp)
                    .fillMaxWidth()
                    .nexaGlassPanel(accent = accent, secondary = accent.copy(alpha = 0.78f), radius = 22.dp)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Google Search Ready",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Query: \"${card.query}\" (${card.reason})",
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 12.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .nexaLiquidGlass(accent = accent, secondary = accent.copy(alpha = 0.78f), radius = 16.dp, selected = true)
                            .clickable {
                                runCatching {
                                    context.startActivity(
                                        android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(card.searchUrl))
                                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                                NexaBus.clearPendingGoogleSearch()
                            }
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Google pe kholo", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    Box(
                        modifier = Modifier
                            .nexaLiquidGlass(accent = accent, secondary = accent.copy(alpha = 0.78f), radius = 16.dp)
                            .clickable { NexaBus.clearPendingGoogleSearch() }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Dismiss", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
                    }
                }
            }
        }
        val syncUi by ai.nexa.personal.auth.NexaCloudAccountSync.uiState.collectAsState()
        LaunchedEffect(syncUi.restoreRevision) {
            if (syncUi.restoreRevision > 0) activeThemeId = NexaPrefs.themeId
        }
        if (syncUi.isRestoring && !showOnboarding) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .systemBarsPadding()
                    .padding(top = 10.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFF0A1628).copy(alpha = 0.92f))
                    .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text("Restoring your account securely…", color = NexaText, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
    }
    }
}

/** The obsidian canvas with the accent bloom behind the orb, exactly where the orb sits. */
@Composable
private fun AmbientGlow(accent: Color, secondaryAccent: Color, state: NexaState) {
    val transition = rememberInfiniteTransition(label = "ambient")
    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(7000, easing = LinearEasing), RepeatMode.Reverse),
        label = "drift"
    )
    val boost = if (state == NexaState.SPEAKING_WITH_BARGE_IN || state == NexaState.ACTIVE_LISTENING) 1.18f else 1f
    val starCoords = remember {
        List(32) { i ->
            val fx = ((i * 73 + 19) % 100) / 100f
            val fy = ((i * 41 + 11) % 100) / 100f
            val fr = if (i % 4 == 0) 2.2f else 1.2f
            Triple(fx, fy, fr)
        }
    }
    Canvas(modifier = Modifier.fillMaxSize()) {
        val center = Offset(size.width * (0.5f + (drift - 0.5f) * 0.05f), size.height * 0.38f)
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    accent.copy(alpha = 0.20f * boost),
                    secondaryAccent.copy(alpha = 0.14f * boost),
                    Color.Transparent
                ),
                center = center,
                radius = size.minDimension * 0.92f
            )
        )
        starCoords.forEachIndexed { idx, (fx, fy, fr) ->
            drawCircle(
                color = (if (idx % 2 == 0) accent else secondaryAccent).copy(alpha = 0.22f + (idx % 3) * 0.10f),
                radius = fr,
                center = Offset(size.width * fx, size.height * fy)
            )
        }
    }
}

@Composable
private fun NexaTopBar(
    accent: Color,
    wakeRunning: Boolean,
    onHistory: () -> Unit,
    onType: () -> Unit,
    onSettings: () -> Unit,
    onProfile: () -> Unit,
    onTooltip: (String) -> Unit = {}
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(56.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        NexaGlassButton(
            kind = NexaGlyphKind.MENU,
            tint = NexaText,
            contentDescription = "Mission Studio & Automations",
            onLongClick = { onTooltip("Menu: Mission Studio & Automations") },
            onClick = onHistory
        )
        Spacer(Modifier.width(10.dp))
        NexaGlassButton(
            kind = NexaGlyphKind.KEYBOARD,
            tint = NexaText,
            contentDescription = "Type to NEXA",
            onLongClick = { onTooltip("Keyboard: Type to NEXA (Local-Only)") },
            onClick = onType
        )
        Spacer(Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                androidx.compose.foundation.Image(
                    painter = androidx.compose.ui.res.painterResource(ai.nexa.personal.R.drawable.nexa_brand_logo),
                    contentDescription = "NEXA ONE",
                    modifier = Modifier
                        .size(22.dp)
                        .clip(RoundedCornerShape(6.dp))
                )
                Text(
                    text = "N E X A",
                    color = NexaText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 4.sp
                )
            }
            Spacer(Modifier.height(3.dp))
            Box(
                modifier = Modifier
                    .size(4.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
        }
        Spacer(Modifier.weight(1f))
        NexaGlassButton(
            kind = NexaGlyphKind.DOTS,
            tint = NexaText,
            badge = if (wakeRunning) accent else null,
            contentDescription = "Settings",
            onLongClick = { onTooltip("More: Settings & Appearance") },
            onClick = onSettings
        )
        Spacer(Modifier.width(10.dp))
        NexaGlassButton(
            kind = NexaGlyphKind.PROFILE,
            tint = NexaText,
            contentDescription = "Profile & Memory",
            onLongClick = { onTooltip("Profile: Identity, Memory & Privacy") },
            onClick = onProfile
        )
    }
}

/** Inner 72-tick ring, energy circulation arcs, 4 module nodes, and outer 96-dot orbit. */
@Composable
private fun OrbHalo(
    accent: Color,
    secondaryAccent: Color,
    amplitude: Float,
    state: NexaState,
    reducedMotion: Boolean = false,
    batterySaver: Boolean = false
) {
    val transition = rememberInfiniteTransition(label = "halo")
    val spin by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            tween(if (reducedMotion) 1 else if (batterySaver) 42000 else 24000, easing = LinearEasing),
            RepeatMode.Restart
        ),
        label = "haloSpin"
    )
    val counter by transition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            tween(if (reducedMotion) 1 else if (batterySaver) 60000 else 38000, easing = LinearEasing),
            RepeatMode.Restart
        ),
        label = "haloCounter"
    )
    val listening = state == NexaState.ACTIVE_LISTENING || state == NexaState.FOLLOWUP_4S
    val thinking = state == NexaState.THINKING_OR_EXECUTING
    Canvas(modifier = Modifier.size(360.dp)) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val base = size.minDimension / 2f
        val ring = base * (0.86f + amplitude * 0.04f)

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(accent.copy(alpha = 0.30f), secondaryAccent.copy(alpha = 0.08f), Color.Transparent),
                center = c,
                radius = ring * 1.08f
            ),
            radius = ring * 1.08f,
            center = c
        )

        drawCircle(
            color = accent.copy(alpha = if (listening) 0.85f else 0.45f),
            radius = ring,
            center = c,
            style = Stroke(width = size.minDimension * 0.006f)
        )

        // Subtle moving light segment (energy circulation) on the HUD ring
        rotate(if (reducedMotion) 0f else spin * (if (thinking) 2f else 1f), pivot = c) {
            drawArc(
                brush = Brush.sweepGradient(listOf(Color.Transparent, accent.copy(alpha = 0.85f), secondaryAccent.copy(alpha = 0.70f), Color.Transparent)),
                startAngle = 0f,
                sweepAngle = 72f,
                useCenter = false,
                topLeft = Offset(c.x - ring, c.y - ring),
                size = Size(ring * 2f, ring * 2f),
                style = Stroke(width = size.minDimension * 0.009f, cap = StrokeCap.Round)
            )
            val ticks = 72
            for (i in 0 until ticks) {
                val angle = (i.toFloat() / ticks) * 2f * Math.PI.toFloat()
                val long = i % 6 == 0
                val inner = ring * (if (long) 0.90f else 0.93f)
                val outer = ring * 0.965f
                drawLine(
                    color = accent.copy(alpha = if (long) 0.75f else 0.30f),
                    start = Offset(c.x + cos(angle) * inner, c.y + sin(angle) * inner),
                    end = Offset(c.x + cos(angle) * outer, c.y + sin(angle) * outer),
                    strokeWidth = size.minDimension * (if (long) 0.0055f else 0.0035f),
                    cap = StrokeCap.Round
                )
            }
        }

        rotate(if (reducedMotion) 0f else counter, pivot = c) {
            val dots = 96
            val r = base * 0.995f
            for (i in 0 until dots) {
                val angle = (i.toFloat() / dots) * 2f * Math.PI.toFloat()
                val alpha = 0.18f + 0.55f * abs(sin((i.toFloat() / dots) * 3f * PI.toFloat()))
                drawCircle(
                    color = secondaryAccent.copy(alpha = alpha),
                    radius = size.minDimension * 0.006f,
                    center = Offset(c.x + cos(angle) * r, c.y + sin(angle) * r)
                )
            }
            // 4 glowing orbital nodes representing MEMORY, VISION, VOICE, SYSTEM
            listOf(45f, 135f, 225f, 315f).forEachIndexed { idx, deg ->
                val rad = deg * (PI.toFloat() / 180f)
                val nodeCenter = Offset(c.x + cos(rad) * r, c.y + sin(rad) * r)
                val nodeColor = if (idx % 2 == 0) accent else secondaryAccent
                drawCircle(color = nodeColor.copy(alpha = 0.35f), radius = size.minDimension * 0.022f, center = nodeCenter)
                drawCircle(color = Color.White.copy(alpha = 0.92f), radius = size.minDimension * 0.009f, center = nodeCenter)
            }
        }
    }
}

@Composable
private fun StatusRow(status: String, accent: Color, state: NexaState, wakeRunning: Boolean = false) {
    val dot = when (state) {
        NexaState.SPEAKING_WITH_BARGE_IN -> accent
        NexaState.THINKING_OR_EXECUTING -> LocalNexaTheme.current.secondaryColor
        NexaState.PASSIVE_WAKE -> NexaMuted
        else -> accent
    }
    val isGreetingText = status.contains("Core mode:", ignoreCase = true) ||
        status.startsWith("Good morning.", ignoreCase = true) ||
        status.startsWith("Good afternoon.", ignoreCase = true) ||
        status.startsWith("Good evening.", ignoreCase = true) ||
        status.startsWith("Good night.", ignoreCase = true)
    val displayStatus = when {
        state == NexaState.PASSIVE_WAKE && (isGreetingText || status.isBlank() || status.contains("hey nexa", ignoreCase = true)) ->
            if (wakeRunning) "Hey NEXA is listening offline" else "Tap mic to talk"
        state == NexaState.ACTIVE_LISTENING && (status.isBlank() || isGreetingText) -> "Listening…"
        state == NexaState.THINKING_OR_EXECUTING && (status.isBlank() || isGreetingText) -> "Thinking…"
        state == NexaState.SPEAKING_WITH_BARGE_IN && (status.isBlank() || isGreetingText) -> "Speaking…"
        status.isBlank() -> "Tap mic to talk"
        else -> status
    }
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 24.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(8.dp))
        Text(
            text = displayStatus,
            color = if (state == NexaState.PASSIVE_WAKE) Color(0xFFCBD5E1) else NexaText,
            fontSize = 13.5.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun WaveformPill(
    amplitude: Float,
    state: NexaState,
    accent: Color,
    secondaryAccent: Color,
    muted: Boolean = false,
    isError: Boolean = false,
    isSuccess: Boolean = false,
    isCharging: Boolean = false,
    reducedMotion: Boolean = false
) {
    val mode = remember(state, muted, isError, isSuccess, isCharging) {
        NexaCommandCenterLogic.resolveWaveformMode(
            state = state,
            muted = muted,
            isError = isError,
            isSuccess = isSuccess,
            isCharging = isCharging
        )
    }
    val transition = rememberInfiniteTransition(label = "wave")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(
            tween(if (reducedMotion) 1 else 1400, easing = LinearEasing),
            RepeatMode.Restart
        ),
        label = "phase"
    )
    val bars = 36
    val pillAccent = when (mode) {
        NexaCommandCenterLogic.NexaWaveformMode.ERROR -> Color(0xFFEF4444)
        NexaCommandCenterLogic.NexaWaveformMode.SUCCESS -> Color(0xFF34D399)
        NexaCommandCenterLogic.NexaWaveformMode.MUTED -> NexaMuted
        else -> accent
    }
    val pillSecondary = when (mode) {
        NexaCommandCenterLogic.NexaWaveformMode.ERROR -> Color(0xFFF97316)
        NexaCommandCenterLogic.NexaWaveformMode.SUCCESS -> accent
        NexaCommandCenterLogic.NexaWaveformMode.MUTED -> Color(0xFF475569)
        else -> secondaryAccent
    }
    NexaErrorShakeContainer(errorKey = if (mode == NexaCommandCenterLogic.NexaWaveformMode.ERROR) mode else null) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .height(32.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            pillAccent.copy(alpha = if (muted) 0.05f else 0.16f),
                            Color(0xCC0A1329),
                            pillSecondary.copy(alpha = if (muted) 0.04f else 0.16f)
                        )
                    )
                )
                .border(
                    1.dp,
                    Brush.linearGradient(
                        listOf(
                            Color.White.copy(alpha = if (muted) 0.14f else 0.38f),
                            pillAccent.copy(alpha = if (muted) 0.22f else 0.62f),
                            pillSecondary.copy(alpha = if (muted) 0.18f else 0.52f),
                            Color.White.copy(alpha = if (muted) 0.10f else 0.22f)
                        )
                    ),
                    RoundedCornerShape(999.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            // Liquid Glass top specular sheen
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(11.dp)
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = if (muted) 0.05f else 0.20f),
                                pillAccent.copy(alpha = if (muted) 0.02f else 0.06f),
                                Color.Transparent
                            )
                        )
                    )
            )
            // Soft center Glassmorphism radial bloom
            if (!muted) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.radialGradient(
                                listOf(
                                    pillAccent.copy(alpha = 0.16f),
                                    pillSecondary.copy(alpha = 0.08f),
                                    Color.Transparent
                                )
                            )
                        )
                )
            }
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp)
                    .padding(horizontal = 16.dp)
            ) {
                val gap = size.width / bars
                val mid = (bars - 1) / 2f
                val strokeW = (gap * 0.46f).coerceIn(2.4f, 3.6f)
                for (i in 0 until bars) {
                    val t = i.toFloat() / (bars - 1).coerceAtLeast(1)
                    val factor = NexaCommandCenterLogic.computeWaveformBarFactor(
                        mode = mode,
                        barIndex = i,
                        barCount = bars,
                        phase = phase,
                        amplitude = amplitude,
                        reducedMotion = reducedMotion
                    )
                    val h = (size.height * factor).coerceIn(3.5f, size.height)
                    val x = gap * i + gap / 2f
                    val baseColor = when (mode) {
                        NexaCommandCenterLogic.NexaWaveformMode.MUTED -> NexaMuted
                        NexaCommandCenterLogic.NexaWaveformMode.ERROR -> Color(0xFFEF4444)
                        NexaCommandCenterLogic.NexaWaveformMode.SUCCESS ->
                            androidx.compose.ui.graphics.lerp(Color(0xFF34D399), accent, t * 0.45f)
                        NexaCommandCenterLogic.NexaWaveformMode.CHARGING_IDLE ->
                            androidx.compose.ui.graphics.lerp(accent, Color(0xFF34D399), 0.25f + 0.35f * t)
                        else -> androidx.compose.ui.graphics.lerp(accent, secondaryAccent, t)
                    }
                    val centerWeight = 1f - (abs(i - mid) / mid) * 0.38f
                    val barAlpha = when (mode) {
                        NexaCommandCenterLogic.NexaWaveformMode.MUTED -> 0.34f
                        NexaCommandCenterLogic.NexaWaveformMode.IDLE_BREATHING -> (0.72f * centerWeight + 0.16f).coerceIn(0.42f, 0.94f)
                        else -> (0.72f + 0.28f * factor).coerceIn(0.55f, 1f)
                    }
                    val startY = (size.height - h) / 2f
                    val endY = (size.height + h) / 2f
                    // Outer soft glow aura
                    if (!muted) {
                        drawLine(
                            color = baseColor.copy(alpha = barAlpha * 0.28f),
                            start = Offset(x, startY),
                            end = Offset(x, endY),
                            strokeWidth = strokeW * 2.2f,
                            cap = StrokeCap.Round
                        )
                    }
                    // Crisp inner bar with subtle liquid-white peak highlight
                    val peakTint = if (muted) baseColor else androidx.compose.ui.graphics.lerp(
                        baseColor,
                        Color.White,
                        (factor * 0.32f * centerWeight).coerceIn(0f, 0.34f)
                    )
                    drawLine(
                        color = peakTint.copy(alpha = barAlpha),
                        start = Offset(x, startY),
                        end = Offset(x, endY),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    }
}

@Composable
private fun BottomControls(
    live: Boolean,
    muted: Boolean,
    cameraActive: Boolean,
    accent: Color,
    secondaryAccent: Color,
    onMic: () -> Unit,
    onMute: () -> Unit,
    onHangUp: () -> Unit,
    onCamera: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (live) {
            LiquidGlassSideControl(
                kind = if (muted) NexaGlyphKind.MIC_OFF else NexaGlyphKind.MIC,
                active = muted,
                activeTint = NexaAmber,
                accent = accent,
                secondaryAccent = secondaryAccent,
                contentLabel = if (muted) "Unmute microphone" else "Mute microphone",
                stateLabel = if (muted) "Muted" else "Unmuted",
                onClick = onMute
            )
            Spacer(Modifier.width(16.dp))
        }
        val interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        val isPressed by interactionSource.collectIsPressedAsState()
        val pressScale by androidx.compose.animation.core.animateFloatAsState(
            targetValue = if (isPressed) 0.93f else 1f,
            animationSpec = androidx.compose.animation.core.tween(120),
            label = "mic_press"
        )

        val auraColor = when {
            live -> Color(0xFFEF4444)
            muted -> Color(0xFF64748B)
            else -> accent
        }
        val secondaryTint = when {
            live -> Color(0xFF991B1B)
            muted -> Color(0xFF334155)
            else -> secondaryAccent
        }
        val micTint = when {
            live -> Color.White
            muted -> Color(0xFF94A3B8)
            else -> Color.White.copy(alpha = 0.96f)
        }

        Box(
            modifier = Modifier
                .size(100.dp)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                },
            contentAlignment = Alignment.Center
        ) {
            // Outer Glassmorphism frosted cushion + ambient aura
            Canvas(modifier = Modifier.matchParentSize()) {
                val r = size.minDimension / 2f
                val c = Offset(size.width / 2f, size.height / 2f)
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(
                            auraColor.copy(alpha = if (muted) 0.14f else if (isPressed) 0.52f else 0.36f),
                            secondaryTint.copy(alpha = if (muted) 0.05f else 0.22f),
                            Color.Transparent
                        ),
                        center = c,
                        radius = r
                    ),
                    radius = r,
                    center = c
                )
                // Frosted Glassmorphism outer ring
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(
                            Color.White.copy(alpha = if (muted) 0.04f else 0.10f),
                            Color.White.copy(alpha = if (muted) 0.02f else 0.05f)
                        ),
                        center = c,
                        radius = r * 0.90f
                    ),
                    radius = r * 0.90f,
                    center = c
                )
                drawCircle(
                    brush = Brush.sweepGradient(
                        listOf(
                            Color.White.copy(alpha = if (muted) 0.16f else 0.42f),
                            auraColor.copy(alpha = if (muted) 0.20f else 0.62f),
                            secondaryTint.copy(alpha = if (muted) 0.20f else 0.62f),
                            Color.White.copy(alpha = if (muted) 0.16f else 0.42f)
                        ),
                        center = c
                    ),
                    radius = r * 0.90f,
                    center = c,
                    style = Stroke(width = 1.4f)
                )
            }

            // Inner Liquid Glass Dome
            Box(
                modifier = Modifier
                    .size(74.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                auraColor.copy(alpha = if (muted) 0.24f else 0.62f),
                                secondaryTint.copy(alpha = if (muted) 0.22f else 0.56f),
                                Color(0xCC0A1128)
                            ),
                            start = Offset(0f, 0f),
                            end = Offset(160f, 160f)
                        )
                    )
                    .border(
                        width = 1.6.dp,
                        brush = Brush.sweepGradient(
                            listOf(
                                Color.White.copy(alpha = if (muted) 0.30f else 0.86f),
                                auraColor.copy(alpha = if (muted) 0.30f else 0.90f),
                                secondaryTint.copy(alpha = if (muted) 0.28f else 0.84f),
                                Color.White.copy(alpha = if (muted) 0.20f else 0.48f),
                                Color.White.copy(alpha = if (muted) 0.30f else 0.86f)
                            )
                        ),
                        shape = CircleShape
                    )
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null
                    ) { if (live) onHangUp() else onMic() },
                contentAlignment = Alignment.Center
            ) {
                // Liquid glass specular top sheen + bottom caustic refraction
                Canvas(modifier = Modifier.matchParentSize()) {
                    val w = size.width
                    val h = size.height
                    drawOval(
                        brush = Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = if (muted) 0.16f else 0.44f),
                                Color.Transparent
                            )
                        ),
                        topLeft = Offset(w * 0.14f, h * 0.05f),
                        size = androidx.compose.ui.geometry.Size(w * 0.72f, h * 0.40f)
                    )
                    drawArc(
                        color = auraColor.copy(alpha = if (muted) 0.14f else 0.45f),
                        startAngle = 25f,
                        sweepAngle = 130f,
                        useCenter = false,
                        topLeft = Offset(w * 0.08f, h * 0.08f),
                        size = androidx.compose.ui.geometry.Size(w * 0.84f, h * 0.84f),
                        style = Stroke(width = 2.2f, cap = StrokeCap.Round)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(
                                Color.White.copy(alpha = if (muted) 0.08f else 0.24f),
                                auraColor.copy(alpha = if (muted) 0.06f else 0.22f),
                                Color.Transparent
                            )
                        ),
                        radius = w * 0.38f
                    )
                }
                NexaGlyph(
                    kind = when {
                        live -> NexaGlyphKind.CALL
                        muted -> NexaGlyphKind.MIC_OFF
                        else -> NexaGlyphKind.MIC
                    },
                    tint = micTint,
                    size = 27.dp
                )
            }
        }
        if (live) {
            Spacer(Modifier.width(16.dp))
            LiquidGlassSideControl(
                kind = NexaGlyphKind.CAMERA,
                active = cameraActive,
                activeTint = accent,
                accent = accent,
                secondaryAccent = secondaryAccent,
                contentLabel = if (cameraActive) "CameraX active" else "Open CameraX",
                stateLabel = if (cameraActive) "Active" else "Inactive",
                onClick = onCamera
            )
        }
    }
}

@Composable
private fun LiquidGlassSideControl(
    kind: NexaGlyphKind,
    active: Boolean,
    activeTint: Color,
    accent: Color,
    secondaryAccent: Color,
    contentLabel: String,
    stateLabel: String,
    onClick: () -> Unit
) {
    val policy = rememberNexaMotionPolicy()
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed && !policy.disableMotion) 0.91f else 1f,
        animationSpec = androidx.compose.animation.core.tween(if (policy.disableMotion) 0 else 110),
        label = "side_control_scale"
    )
    val rimColor = if (active) activeTint else accent
    val glyphTint = if (active) activeTint else Color.White.copy(alpha = 0.94f)

    Box(
        modifier = Modifier
            .size(54.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        rimColor.copy(alpha = if (active) 0.30f else 0.14f),
                        secondaryAccent.copy(alpha = if (active) 0.24f else 0.10f),
                        Color(0xB80A1128)
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(120f, 120f)
                )
            )
            .border(
                width = if (active) 1.4.dp else 1.dp,
                brush = Brush.sweepGradient(
                    listOf(
                        Color.White.copy(alpha = if (active) 0.72f else 0.42f),
                        rimColor.copy(alpha = if (active) 0.85f else 0.52f),
                        secondaryAccent.copy(alpha = if (active) 0.75f else 0.42f),
                        Color.White.copy(alpha = if (active) 0.72f else 0.42f)
                    )
                ),
                shape = CircleShape
            )
            .semantics {
                contentDescription = contentLabel
                stateDescription = stateLabel
                role = Role.Button
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null
            ) {
                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        // Liquid glass top specular sheen & subtle caustic highlight
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            drawOval(
                brush = Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = if (active) 0.36f else 0.24f),
                        Color.Transparent
                    )
                ),
                topLeft = Offset(w * 0.16f, h * 0.06f),
                size = androidx.compose.ui.geometry.Size(w * 0.68f, h * 0.36f)
            )
            if (active || pressed) {
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(rimColor.copy(alpha = 0.26f), Color.Transparent)
                    ),
                    radius = w * 0.44f
                )
            }
        }
        NexaGlyph(kind = kind, tint = glyphTint, size = 21.dp)
        if (active) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 5.dp)
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(activeTint)
            )
        }
    }
}

@Composable
internal fun GlassCard(
    modifier: Modifier = Modifier,
    accent: Color = LocalNexaAccent.current,
    content: @Composable () -> Unit
) {
    val secondary = LocalNexaTheme.current.secondaryColor
    Box(
        modifier = modifier
            .nexaGlassPanel(accent = accent, secondary = secondary, radius = NexaGlassTokens.PanelRadius)
            .padding(18.dp)
    ) {
        content()
    }
}

@Composable
internal fun NexaHomeWeatherCard(
    context: android.content.Context,
    accent: Color,
    secondaryAccent: Color,
    batteryPct: Int = -1,
    isCharging: Boolean = false,
    reducedMotion: Boolean = false,
    modifier: Modifier = Modifier
) {
    var snapshot by remember { mutableStateOf(ai.nexa.personal.power.NexaWeatherEngine.getCachedSnapshot(context)) }
    var loading by remember { mutableStateOf(snapshot == null) }
    var missingPerm by remember { mutableStateOf(false) }
    var locationDisabled by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var forceRefresh by remember { mutableStateOf(false) }
    var showCityDialog by remember { mutableStateOf(false) }
    var showWeatherDetails by remember { mutableStateOf(false) }
    var cityInput by remember { mutableStateOf(ai.nexa.personal.power.NexaWeatherEngine.getSavedCity(context)) }

    val locLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        forceRefresh = true
        refreshTick++
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                refreshTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    androidx.compose.runtime.DisposableEffect(context) {
        val cm = context.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
        val callback = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) {
                if (snapshot?.isCached == true || snapshot == null) {
                    forceRefresh = true
                    refreshTick++
                }
            }
        }
        runCatching { cm?.registerDefaultNetworkCallback(callback) }
        onDispose { runCatching { cm?.unregisterNetworkCallback(callback) } }
    }

    LaunchedEffect(refreshTick) {
        loading = snapshot == null
        val doForce = forceRefresh
        forceRefresh = false
        val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            ai.nexa.personal.power.NexaWeatherEngine.fetchWeather(context, forceRefresh = doForce)
        }
        loading = false
        if (res.snapshot != null) {
            snapshot = res.snapshot
            missingPerm = res.missingLocationPermission
            locationDisabled = res.locationDisabled
            errorMsg = if (res.ok) null else res.message
        } else {
            missingPerm = res.missingLocationPermission
            locationDisabled = res.locationDisabled
            errorMsg = res.message
        }
    }

    val cardShape = RoundedCornerShape(20.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(
                Brush.linearGradient(
                    listOf(
                        Color(0xDB081022),
                        Color(0xCE0D1730),
                        Color(0xD8070B18)
                    )
                )
            )
            .background(
                Brush.linearGradient(
                    listOf(
                        accent.copy(alpha = 0.16f),
                        secondaryAccent.copy(alpha = 0.10f),
                        Color.White.copy(alpha = 0.04f)
                    )
                )
            )
            .border(
                1.dp,
                Brush.linearGradient(
                    listOf(
                        accent.copy(alpha = 0.55f),
                        Color.White.copy(alpha = 0.24f),
                        secondaryAccent.copy(alpha = 0.45f)
                    )
                ),
                cardShape
            )
            .nexaInteractivePress(accent = accent, pressedScale = 0.985f) {
                when {
                    snapshot != null -> showWeatherDetails = true
                    missingPerm -> locLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_COARSE_LOCATION,
                            Manifest.permission.ACCESS_FINE_LOCATION
                        )
                    )
                    else -> {
                        forceRefresh = true
                        refreshTick++
                    }
                }
            }
    ) {
        // Top specular liquid-glass edge highlight
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = 0.30f),
                            accent.copy(alpha = 0.42f),
                            Color.Transparent
                        )
                    )
                )
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val snap = snapshot
            if (snap != null) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            Brush.radialGradient(
                                listOf(
                                    accent.copy(alpha = 0.22f),
                                    secondaryAccent.copy(alpha = 0.10f),
                                    Color.White.copy(alpha = 0.04f)
                                )
                            )
                        )
                        .border(
                            0.9.dp,
                            Brush.linearGradient(
                                listOf(
                                    Color.White.copy(alpha = 0.28f),
                                    accent.copy(alpha = 0.35f)
                                )
                            ),
                            RoundedCornerShape(12.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = ai.nexa.personal.power.NexaWeatherEngine.weatherCodeToEmoji(snap.weatherCode),
                        fontSize = 19.sp
                    )
                }
                Spacer(Modifier.width(10.dp))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                when {
                    snap != null -> {
                        Text(
                            text = "${snap.city} · ${snap.temperatureC.toInt()}°C · ${snap.condition}",
                            color = NexaText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val timeStr = remember(snap.updatedAtMillis) {
                            ai.nexa.personal.power.NexaWeatherEngine.formatUpdatedTime(snap.updatedAtMillis)
                        }
                        val statusTag = when {
                            snap.isCached -> "Updated $timeStr · Offline cache"
                            else -> "Live · $timeStr"
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            if (!snap.isCached) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(accent)
                                )
                            }
                            Text(
                                text = "Rain ${snap.todayRainProbPct}% · $statusTag",
                                color = if (snap.isCached) NexaMuted else accent,
                                fontSize = 10.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    loading -> {
                        Text("Weather: Loading…", color = NexaText, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                        Text("Checking location & forecast", color = NexaMuted, fontSize = 10.5.sp)
                    }
                    missingPerm -> {
                        Text("Weather: Location needed", color = NexaText, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                        Text("Tap to grant location or set city", color = accent, fontSize = 10.5.sp)
                    }
                    locationDisabled -> {
                        Text("Weather: Location (GPS) off", color = NexaText, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                        Text("Enable GPS or tap City to set manually", color = NexaAmber, fontSize = 10.5.sp, maxLines = 1)
                    }
                    else -> {
                        Text("Weather unavailable", color = NexaText, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                        Text(errorMsg ?: "Offline — tap to retry", color = NexaMuted, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (batteryPct >= 0) {
                    NexaBatteryLiquidPill(
                        batteryPct = batteryPct,
                        isCharging = isCharging,
                        accent = accent,
                        secondaryAccent = secondaryAccent,
                        reducedMotion = reducedMotion
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    accent.copy(alpha = 0.22f),
                                    secondaryAccent.copy(alpha = 0.16f)
                                )
                            )
                        )
                        .border(
                            1.dp,
                            Brush.linearGradient(
                                listOf(
                                    Color.White.copy(alpha = 0.32f),
                                    accent.copy(alpha = 0.48f)
                                )
                            ),
                            RoundedCornerShape(12.dp)
                        )
                        .nexaInteractivePress(accent = accent, pressedScale = 0.94f) {
                            showCityDialog = true
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "City",
                        color = NexaText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }

    if (showWeatherDetails && snapshot != null) {
        val snap = snapshot!!
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showWeatherDetails = false },
            containerColor = Color(0xFF0E1324),
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(ai.nexa.personal.power.NexaWeatherEngine.weatherCodeToEmoji(snap.weatherCode), fontSize = 24.sp)
                    Column {
                        Text("${snap.city} · ${snap.temperatureC.toInt()}°C", color = NexaText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "${snap.condition} · Feels like ${snap.feelsLikeC.toInt()}°C",
                            color = NexaMuted,
                            fontSize = 12.sp
                        )
                    }
                }
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (snap.isCached) {
                        Text(
                            "Offline / Cached data from ${ai.nexa.personal.power.NexaWeatherEngine.formatUpdatedTime(snap.updatedAtMillis)}",
                            color = NexaAmber,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (!snap.alertText.isNullOrBlank()) {
                        Text(
                            "⚠️ ${snap.alertText}",
                            color = Color(0xFFFCA5A5),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(NexaRed.copy(alpha = 0.16f))
                                .padding(8.dp)
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Humidity: ${snap.humidityPct}%", color = NexaText, fontSize = 12.sp)
                        Text("Wind: ${snap.windKmh.toInt()} km/h", color = NexaText, fontSize = 12.sp)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Today Rain: ${snap.todayRainProbPct}%", color = accent, fontSize = 12.sp)
                        Text("Tomorrow: ${snap.tomorrowRainProbPct}%", color = secondaryAccent, fontSize = 12.sp)
                    }
                    if (snap.sunrise.isNotBlank() || snap.sunset.isNotBlank()) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Sunrise: ${snap.sunrise}", color = NexaMuted, fontSize = 11.5.sp)
                            Text("Sunset: ${snap.sunset}", color = NexaMuted, fontSize = 11.5.sp)
                        }
                    }
                    if (snap.hourly.isNotEmpty()) {
                        Text("HOURLY", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            snap.hourly.forEach { h ->
                                Column(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color.White.copy(alpha = 0.06f))
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(h.timeLabel, color = NexaMuted, fontSize = 10.sp)
                                    Text(ai.nexa.personal.power.NexaWeatherEngine.weatherCodeToEmoji(h.weatherCode), fontSize = 14.sp)
                                    Text("${h.temperatureC.toInt()}°", color = NexaText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Text("${h.rainProbPct}%", color = accent, fontSize = 9.5.sp)
                                }
                            }
                        }
                    }
                    if (snap.daily.isNotEmpty()) {
                        Text("5-DAY FORECAST", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                        snap.daily.forEach { d ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("${ai.nexa.personal.power.NexaWeatherEngine.weatherCodeToEmoji(d.weatherCode)} ${d.dayLabel}", color = NexaText, fontSize = 12.sp)
                                Text("${d.rainProbPct}% rain", color = accent, fontSize = 11.sp)
                                Text("${d.minTempC.toInt()}° / ${d.maxTempC.toInt()}°", color = NexaText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    forceRefresh = true
                    refreshTick++
                    showWeatherDetails = false
                }) { Text("Refresh", color = accent) }
            },
            dismissButton = {
                Row {
                    androidx.compose.material3.TextButton(onClick = {
                        showWeatherDetails = false
                        showCityDialog = true
                    }) { Text("City", color = secondaryAccent) }
                    androidx.compose.material3.TextButton(onClick = { showWeatherDetails = false }) { Text("Close", color = NexaMuted) }
                }
            }
        )
    }

    if (showCityDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showCityDialog = false },
            containerColor = Color(0xFF0E1324),
            title = { Text("Weather City", color = NexaText) },
            text = {
                androidx.compose.material3.OutlinedTextField(
                    value = cityInput,
                    onValueChange = { cityInput = it },
                    label = { Text("City name (leave blank for GPS)") },
                    singleLine = true
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    ai.nexa.personal.power.NexaWeatherEngine.saveManualCity(context, cityInput)
                    showCityDialog = false
                    forceRefresh = true
                    refreshTick++
                }) { Text("Save", color = accent) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showCityDialog = false }) { Text("Cancel", color = NexaMuted) }
            }
        )
    }
}

@Composable
internal fun NexaBatteryLiquidPill(
    batteryPct: Int,
    isCharging: Boolean,
    accent: Color,
    secondaryAccent: Color,
    reducedMotion: Boolean = false
) {
    val pillShape = RoundedCornerShape(12.dp)
    val clampedPct = batteryPct.coerceIn(0, 100)
    val chargeGreen = Color(0xFF34D399)

    val shimmerFrac: Float
    val pulse: Float
    if (isCharging && !reducedMotion) {
        val infinite = rememberInfiniteTransition(label = "battery_charge")
        shimmerFrac = infinite.animateFloat(
            initialValue = -0.35f,
            targetValue = 1.35f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1500, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "charge_shimmer"
        ).value
        pulse = infinite.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900, easing = androidx.compose.animation.core.FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "charge_pulse"
        ).value
    } else {
        shimmerFrac = 0.5f
        pulse = 0.5f
    }

    val borderBrush = if (isCharging) {
        Brush.linearGradient(
            listOf(
                chargeGreen.copy(alpha = 0.55f + 0.35f * pulse),
                Color.White.copy(alpha = 0.35f),
                accent.copy(alpha = 0.55f + 0.25f * pulse)
            )
        )
    } else if (clampedPct <= 15) {
        Brush.linearGradient(listOf(NexaAmber.copy(alpha = 0.65f), NexaAmber.copy(alpha = 0.35f)))
    } else {
        Brush.linearGradient(listOf(Color.White.copy(alpha = 0.24f), accent.copy(alpha = 0.30f)))
    }

    Box(
        modifier = Modifier
            .clip(pillShape)
            .background(
                if (isCharging) Color(0xCC0B1A24) else Color.White.copy(alpha = 0.07f)
            )
            .border(if (isCharging) 1.dp else 0.8.dp, borderBrush, pillShape),
        contentAlignment = Alignment.Center
    ) {
        if (isCharging) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val fillW = (size.width * (clampedPct.coerceAtLeast(8) / 100f)).coerceIn(0f, size.width)
                drawRect(
                    brush = Brush.horizontalGradient(
                        listOf(
                            chargeGreen.copy(alpha = 0.38f),
                            accent.copy(alpha = 0.42f),
                            secondaryAccent.copy(alpha = 0.34f)
                        ),
                        startX = 0f,
                        endX = fillW.coerceAtLeast(1f)
                    ),
                    size = androidx.compose.ui.geometry.Size(fillW, size.height)
                )
                if (!reducedMotion) {
                    val waveCenter = size.width * shimmerFrac
                    val waveWidth = size.width * 0.45f
                    drawRect(
                        brush = Brush.horizontalGradient(
                            listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.28f),
                                chargeGreen.copy(alpha = 0.32f),
                                Color.Transparent
                            ),
                            startX = waveCenter - waveWidth,
                            endX = waveCenter + waveWidth
                        ),
                        size = size
                    )
                }
            }
        }
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            if (isCharging) {
                Text(
                    text = "⚡",
                    color = chargeGreen,
                    fontSize = 10.5.sp,
                    modifier = Modifier.graphicsLayer {
                        val s = if (reducedMotion) 1f else (0.96f + 0.18f * pulse)
                        scaleX = s
                        scaleY = s
                        alpha = if (reducedMotion) 1f else (0.80f + 0.20f * pulse)
                    }
                )
            }
            Text(
                text = "$clampedPct%",
                color = when {
                    isCharging -> Color(0xFFECFEFF)
                    clampedPct <= 15 -> NexaAmber
                    else -> Color(0xFFE2E8F0)
                },
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}


