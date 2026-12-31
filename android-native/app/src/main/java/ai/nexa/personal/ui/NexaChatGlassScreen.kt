package ai.nexa.personal.ui

import android.net.Uri
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.nexa.personal.ai.LocalChatMessage
import ai.nexa.personal.ai.NexaLocalChatEngine
import ai.nexa.personal.core.NexaPrefs
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sin

private data class SheetToolItem(
    val icon: String,
    val label: String,
    val prompt: String,
    val isOnline: Boolean = false
)

/**
 * Native Jetpack Compose port of `nexa-chat-glass-9bd2pp.html` for "Type to NEXA".
 *
 * - ZERO WebView, HTML rendering, or JavaScript bridge.
 * - Dynamic ambient blurred orb background tinted with the user's selected
 *   [NexaPrefs.orbColor] and [NexaPrefs.orbSecondaryColor].
 * - STRICTLY LOCAL-ONLY execution via [NexaLocalChatEngine] (ZERO Gemini/OpenAI/API calls).
 */
@Composable
internal fun NexaChatGlassScreen(
    onClose: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenReminders: () -> Unit = {},
    onOpenAutomations: () -> Unit = {}
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    // Dynamic colors pulled straight from the user's selected Appearance theme
    val orbPrimary = LocalNexaAccent.current
    val orbSecondary = LocalNexaTheme.current.secondaryColor
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    val messages = remember { mutableStateListOf<LocalChatMessage>() }
    var nextId by remember { mutableLongStateOf(1L) }
    var inputText by remember { mutableStateOf("") }
    var sheetOpen by remember { mutableStateOf(false) }
    var micActive by remember { mutableStateOf(false) }
    var attachedLabel by remember { mutableStateOf<String?>(null) }
    var attachedUri by remember { mutableStateOf<Uri?>(null) }
    var attachedBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var copiedId by remember { mutableStateOf<Long?>(null) }
    var toastText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        ai.nexa.personal.audio.NexaMainVoice.prepare(context)
    }

    // Native Camera capture, Photo Picker & SAF document picker (zero broad storage permissions)
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bmp ->
        if (bmp != null) {
            attachedBitmap = bmp
            attachedUri = null
            attachedLabel = "Camera capture (${bmp.width}x${bmp.height})"
            sheetOpen = false
        }
    }
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            attachedUri = uri
            attachedBitmap = null
            attachedLabel = "Photo (${uri.lastPathSegment?.takeLast(18) ?: "image"})"
            sheetOpen = false
        }
    }
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            attachedUri = uri
            attachedBitmap = null
            attachedLabel = "File (${uri.lastPathSegment?.takeLast(18) ?: "document"})"
            sheetOpen = false
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }
    LaunchedEffect(toastText) {
        if (toastText != null) {
            kotlinx.coroutines.delay(1800)
            toastText = null
        }
    }

    fun sendMessage(raw: String) {
        val text = raw.trim()
        val attach = attachedLabel
        val uriSnapshot = attachedUri
        val bmpSnapshot = attachedBitmap
        if (text.isEmpty() && attach == null) return
        val display = if (text.isNotEmpty()) text else "Scan & analyze attached item"
        messages.add(
            LocalChatMessage(
                id = nextId++,
                isUser = true,
                text = display,
                timestampLabel = NexaLocalChatEngine.nowTimeLabel(),
                attachmentSummary = attach
            )
        )
        attachedLabel = null
        attachedUri = null
        attachedBitmap = null
        inputText = ""
        sheetOpen = false

        scope.launch {
            val response = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                NexaLocalChatEngine.processWithAttachments(
                    context = context,
                    rawInput = display,
                    attachedUri = uriSnapshot,
                    attachedBitmap = bmpSnapshot,
                    localOnlyMode = true,
                    onOpenReminders = onOpenReminders,
                    onOpenAutomations = onOpenAutomations,
                    onOpenProfile = onOpenProfile
                )
            }
            messages.add(
                LocalChatMessage(
                    id = nextId++,
                    isUser = false,
                    text = response.text,
                    timestampLabel = NexaLocalChatEngine.nowTimeLabel(),
                    sourceTag = response.sourceTag,
                    blockedOnline = response.blockedOnline,
                    originalQuery = response.originalQuery
                )
            )
        }
    }

    // Continuous ambient animation matching HTML drifting orbs + breathing hero + waveform
    val infinite = rememberInfiniteTransition(label = "chatGlass")
    val drift by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(9000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "drift"
    )
    val spin by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(14000, easing = LinearEasing), RepeatMode.Restart),
        label = "spin"
    )
    val breathe by infinite.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(tween(2800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "breathe"
    )
    val plusRot by animateFloatAsState(if (sheetOpen) 45f else 0f, tween(220), label = "plusRot")

    val quickRow1 = remember {
        listOf(
            "🌐" to "Translate",
            "📄" to "Summarize",
            "📷" to "Scan text",
            "⏰" to "Reminder",
            "⚡" to "Routines"
        )
    }
    val quickRow2 = remember {
        listOf(
            "✍️" to "Write",
            "🎨" to "Edit image",
            "✨" to "AI Creation",
            "📚" to "Homework"
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0E091A), Color(0xFF080611), Color(0xFF05040A))
                )
            )
            .testTag("type_to_nexa_glass_screen")
    ) {
        // 3 Drifting Blurred Ambient Orbs tinted directly from user's selected Orb Colors!
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val c1 = Offset(w * (0.16f + drift * 0.14f), h * (0.14f + drift * 0.08f))
            val c2 = Offset(w * (0.86f - drift * 0.12f), h * (0.82f - drift * 0.10f))
            val c3 = Offset(w * (0.52f + (drift - 0.5f) * 0.18f), h * (0.48f + (drift - 0.5f) * 0.10f))
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(orbPrimary.copy(alpha = 0.44f), orbPrimary.copy(alpha = 0.10f), Color.Transparent),
                    center = c1,
                    radius = w * 0.78f
                ),
                center = c1,
                radius = w * 0.78f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(orbSecondary.copy(alpha = 0.40f), orbSecondary.copy(alpha = 0.08f), Color.Transparent),
                    center = c2,
                    radius = w * 0.80f
                ),
                center = c2,
                radius = w * 0.80f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(orbPrimary.copy(alpha = 0.22f), orbSecondary.copy(alpha = 0.14f), Color.Transparent),
                    center = c3,
                    radius = w * 0.62f
                ),
                center = c3,
                radius = w * 0.62f
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .displayCutoutPadding()
                .imePadding()
        ) {
            // ── Header Glass Pill ─────────────────────────────────────────
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(24.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GlassIconButton(label = "←", onClick = onClose, testTag = "chat_back_button")
                MiniOrb(primary = orbPrimary, secondary = orbSecondary, size = 34.dp)
                Column(Modifier.weight(1f)) {
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.ExtraBold)) {
                                append("Type to ")
                            }
                            withStyle(SpanStyle(color = orbPrimary, fontWeight = FontWeight.ExtraBold)) {
                                append("NEXA")
                            }
                        },
                        fontSize = 15.5.sp,
                        maxLines = 1
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Box(
                            Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF34D399))
                        )
                        Text(
                            "Your private AI assistant · Local Only",
                            color = Color(0xFFBDB7D0),
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                GlassIconButton(label = "✕", onClick = onClose, testTag = "chat_close_button")
            }

            // ── Messages / Hero Area ──────────────────────────────────────
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (messages.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(164.dp)) {
                            // Spinning gradient halo + dotted orbit ring
                            Canvas(Modifier.fillMaxSize()) {
                                rotate(spin) {
                                    drawCircle(
                                        brush = Brush.sweepGradient(
                                            listOf(orbPrimary.copy(alpha = 0.72f), orbSecondary.copy(alpha = 0.72f), Color.Transparent, orbPrimary.copy(alpha = 0.72f))
                                        ),
                                        radius = size.minDimension * 0.46f,
                                        style = Stroke(width = 2.5.dp.toPx())
                                    )
                                }
                                rotate(-spin * 0.6f) {
                                    drawCircle(
                                        color = Color.White.copy(alpha = 0.24f),
                                        radius = size.minDimension * 0.39f,
                                        style = Stroke(
                                            width = 1.2.dp.toPx(),
                                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 12f), 0f)
                                        )
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .size(98.dp)
                                    .scale(breathe)
                                    .shadow(28.dp, CircleShape, ambientColor = orbPrimary, spotColor = orbSecondary)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.radialGradient(
                                            listOf(Color.White.copy(alpha = 0.85f), orbPrimary, orbSecondary, Color(0xFF0A0618))
                                        )
                                    )
                                    .border(1.5.dp, Color.White.copy(alpha = 0.48f), CircleShape)
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(
                            "Hi, I'm NEXA",
                            color = Color.White,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Runs 100% locally in Type to NEXA — zero Gemini, OpenAI, or paid AI API calls.\nAsk about my 56 plugins, 34 avatars, reminders, or try a quick chip below.",
                            color = Color(0xFFC4BED6),
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(12.dp))
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(orbPrimary.copy(alpha = 0.16f))
                                .border(1.dp, orbPrimary.copy(alpha = 0.45f), CircleShape)
                                .padding(horizontal = 12.dp, vertical = 5.dp)
                        ) {
                            Text("● STRICT LOCAL-ONLY MODE", color = Color(0xFF34D399), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item {
                            Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    "Today · Local Only",
                                    color = Color(0xFFA8A2BE),
                                    fontSize = 10.5.sp,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.08f))
                                        .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                                        .padding(horizontal = 12.dp, vertical = 4.dp)
                                )
                            }
                        }
                        items(messages, key = { it.id }) { msg ->
                            if (msg.isUser) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    Column(
                                        modifier = Modifier
                                            .widthIn(max = 285.dp)
                                            .clip(RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp))
                                            .background(Brush.linearGradient(listOf(orbPrimary.copy(alpha = 0.90f), orbSecondary.copy(alpha = 0.88f))))
                                            .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp))
                                            .padding(horizontal = 13.dp, vertical = 9.dp)
                                    ) {
                                        msg.attachmentSummary?.let { att ->
                                            Text("📎 $att", color = Color.White.copy(alpha = 0.92f), fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                                            Spacer(Modifier.height(3.dp))
                                        }
                                        Text(msg.text, color = Color.White, fontSize = 13.5.sp, lineHeight = 19.sp)
                                        Spacer(Modifier.height(2.dp))
                                        Text(msg.timestampLabel, color = Color.White.copy(alpha = 0.72f), fontSize = 9.5.sp, modifier = Modifier.align(Alignment.End))
                                    }
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    MiniOrb(primary = orbPrimary, secondary = orbSecondary, size = 28.dp)
                                    Column(
                                        modifier = Modifier
                                            .weight(1f, fill = false)
                                            .widthIn(max = 295.dp)
                                            .clip(RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp))
                                            .background(Color.White.copy(alpha = 0.09f))
                                            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp))
                                            .padding(horizontal = 13.dp, vertical = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            msg.sourceTag,
                                            color = orbPrimary,
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(msg.text, color = Color(0xFFF3F1FA), fontSize = 13.sp, lineHeight = 19.sp)
                                        if (msg.blockedOnline && msg.originalQuery.isNotBlank()) {
                                            Text(
                                                "🌐 Switch to Online for this query",
                                                color = Color(0xFF060916),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .background(Brush.linearGradient(listOf(orbPrimary, orbSecondary)))
                                                    .clickable {
                                                        val q = msg.originalQuery
                                                        scope.launch {
                                                            val onlineRes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                                NexaLocalChatEngine.executeExplicitOnlineQuery(context, q)
                                                            }
                                                            messages.add(
                                                                LocalChatMessage(
                                                                    id = nextId++,
                                                                    isUser = false,
                                                                    text = onlineRes.text,
                                                                    timestampLabel = NexaLocalChatEngine.nowTimeLabel(),
                                                                    sourceTag = onlineRes.sourceTag
                                                                )
                                                            )
                                                        }
                                                    }
                                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                                            )
                                        }
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                if (copiedId == msg.id) "✓ Copied" else "⧉ Copy",
                                                color = if (copiedId == msg.id) Color(0xFF34D399) else Color(0xFFBDB7D0),
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .background(Color.White.copy(alpha = 0.06f))
                                                    .clickable {
                                                        clipboard.setText(AnnotatedString(msg.text))
                                                        copiedId = msg.id
                                                        toastText = "Copied to clipboard"
                                                    }
                                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                            Text(
                                                "🔊 Listen",
                                                color = Color(0xFFBDB7D0),
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .background(Color.White.copy(alpha = 0.06f))
                                                    .clickable {
                                                        ai.nexa.personal.audio.NexaMainVoice.speak(
                                                            context = context,
                                                            text = msg.text.take(400)
                                                        )
                                                    }
                                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                            Spacer(Modifier.weight(1f))
                                            Text(msg.timestampLabel, color = Color(0xFF8E88A6), fontSize = 9.5.sp)
                                        }
                                    }
                                }
                            }
                        }
                        item { Spacer(Modifier.height(6.dp)) }
                    }
                }

                // Animated 26-bar Waveform Pill overlay when mic toggled
                androidx.compose.animation.AnimatedVisibility(
                    visible = micActive,
                    enter = fadeIn() + slideInVertically { it / 2 },
                    exit = fadeOut() + slideOutVertically { it / 2 },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color(0xFF140D26).copy(alpha = 0.90f))
                            .border(1.dp, orbPrimary.copy(alpha = 0.55f), CircleShape)
                            .clickable { micActive = false }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        for (i in 0 until 26) {
                            val amp = 0.30f + 0.70f * abs(sin((drift * 18f) + i * 0.55f))
                            Box(
                                Modifier
                                    .width(3.dp)
                                    .height((6 + amp * 20).dp)
                                    .clip(CircleShape)
                                    .background(Brush.verticalGradient(listOf(orbPrimary, orbSecondary)))
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Text("Tap to stop", color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                // Ephemeral toast
                toastText?.let { msg ->
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 8.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF120C22).copy(alpha = 0.92f))
                            .border(1.dp, orbPrimary.copy(alpha = 0.5f), CircleShape)
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text(msg, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            // ── 2-Row Horizontally Scrollable Quick Chips (9 Chips) ───────
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    quickRow1.forEach { (icon, label) ->
                        GlassQuickChip(icon = icon, label = label, accent = orbPrimary) {
                            sendMessage(label)
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    quickRow2.forEach { (icon, label) ->
                        GlassQuickChip(icon = icon, label = label, accent = orbSecondary) {
                            sendMessage(label)
                        }
                    }
                }
            }

            // Attachment preview chip
            attachedLabel?.let { att ->
                Row(
                    modifier = Modifier
                        .padding(horizontal = 14.dp, vertical = 2.dp)
                        .clip(CircleShape)
                        .background(orbPrimary.copy(alpha = 0.18f))
                        .border(1.dp, orbPrimary.copy(alpha = 0.45f), CircleShape)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("📎 $att", color = Color.White, fontSize = 10.5.sp)
                    Text("✕", color = Color.White.copy(alpha = 0.78f), fontSize = 11.sp, modifier = Modifier.clickable {
                        attachedLabel = null
                        attachedUri = null
                        attachedBitmap = null
                    })
                }
            }

            // ── Liquid Glass Input Bar ───────────────────────────────────
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .nexaLiquidGlass(accent = orbPrimary, secondary = orbSecondary, radius = 28.dp, selected = true)
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.10f))
                        .border(1.dp, Color.White.copy(alpha = 0.20f), CircleShape)
                        .clickable { sheetOpen = !sheetOpen }
                        .testTag("chat_attach_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Text("+", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Medium, modifier = Modifier.rotate(plusRot))
                }
                Box(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                    if (inputText.isEmpty()) {
                        Text("Message NEXA (Local Only)", color = Color(0xFF9E97B4), fontSize = 13.5.sp)
                    }
                    BasicTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 13.5.sp),
                        cursorBrush = SolidColor(orbPrimary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { sendMessage(inputText) }),
                        modifier = Modifier.fillMaxWidth().testTag("chat_input_field")
                    )
                }
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.08f))
                        .clickable {
                            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text("📷", fontSize = 15.sp)
                }
                val hasText = inputText.isNotBlank() || attachedLabel != null
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .shadow(10.dp, CircleShape, ambientColor = orbPrimary, spotColor = orbSecondary)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(orbPrimary, orbSecondary)))
                        .border(1.dp, Color.White.copy(alpha = 0.34f), CircleShape)
                        .clickable {
                            if (hasText) sendMessage(inputText) else micActive = !micActive
                        }
                        .testTag("chat_send_or_mic_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(if (hasText) "➤" else "🎤", color = Color.White, fontSize = if (hasText) 15.sp else 16.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // ── "Add to NEXA" Glass Bottom Sheet Overlay ──────────────────────
        AnimatedVisibility(
            visible = sheetOpen,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(Color(0xFF120C22).copy(alpha = 0.96f))
                    .border(1.dp, orbPrimary.copy(alpha = 0.34f), RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Add to NEXA", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                    Text("✕", color = Color(0xFFA8A2BE), fontSize = 18.sp, modifier = Modifier.clickable { sheetOpen = false }.padding(4.dp))
                }
                // Attachments row: Camera, Photos, Files
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    SheetAttachCircle("📷", "Camera", orbPrimary, orbSecondary) {
                        cameraLauncher.launch(null)
                    }
                    SheetAttachCircle("🖼️", "Photos", orbPrimary, orbSecondary) {
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                    SheetAttachCircle("📁", "Files", orbPrimary, orbSecondary) {
                        filePicker.launch(arrayOf("*/*"))
                    }
                }
                SheetGroup(
                    title = "Quick tools",
                    items = listOf(
                        SheetToolItem("📷", "Scan text", "Scan text"),
                        SheetToolItem("🔍", "Identify object", "Identify object"),
                        SheetToolItem("🌐", "Translate", "Translate hello"),
                        SheetToolItem("📄", "Summarize", "Summarize:"),
                        SheetToolItem("⏰", "Reminder", "Reminder"),
                        SheetToolItem("⚡", "Routines", "Routines"),
                        SheetToolItem("🧠", "Save to memory", "Save to memory:"),
                        SheetToolItem("📍", "Location", "Location")
                    ),
                    accent = orbPrimary,
                    onPick = { sendMessage(it.prompt) }
                )
                SheetGroup(
                    title = "Create",
                    items = listOf(
                        SheetToolItem("✍️", "Write message", "Write message"),
                        SheetToolItem("✉️", "Email draft", "Email draft"),
                        SheetToolItem("📝", "Notes", "Save to memory:"),
                        SheetToolItem("💡", "Ideas", "Ideas"),
                        SheetToolItem("📚", "Homework help", "Homework help")
                    ),
                    accent = orbSecondary,
                    onPick = { sendMessage(it.prompt) }
                )
                SheetGroup(
                    title = "Phone control",
                    items = listOf(
                        SheetToolItem("📞", "Call", "Call"),
                        SheetToolItem("📱", "Open apps", "Open apps"),
                        SheetToolItem("🔦", "Torch", "Torch"),
                        SheetToolItem("☀️", "Brightness", "Brightness"),
                        SheetToolItem("🔊", "Volume", "Volume up")
                    ),
                    accent = orbPrimary,
                    onPick = { sendMessage(it.prompt) }
                )
                SheetGroup(
                    title = "Explore (Online tools blocked in Local-Only mode)",
                    items = listOf(
                        SheetToolItem("🔎", "Web search", "Web search", isOnline = true),
                        SheetToolItem("🌤️", "Weather", "Weather today", isOnline = true),
                        SheetToolItem("📰", "News", "Latest news", isOnline = true),
                        SheetToolItem("🗺️", "Maps", "Maps"),
                        SheetToolItem("🎵", "Music", "Music")
                    ),
                    accent = orbSecondary,
                    onPick = { sendMessage(it.prompt) }
                )
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

@Composable
private fun GlassIconButton(label: String, onClick: () -> Unit, testTag: String) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.09f))
            .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
            .clickable(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun MiniOrb(primary: Color, secondary: Color, size: Dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.85f), primary, secondary)))
            .border(1.dp, Color.White.copy(alpha = 0.42f), CircleShape)
    )
}

@Composable
private fun GlassQuickChip(icon: String, label: String, accent: Color, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.09f))
            .border(1.dp, accent.copy(alpha = 0.36f), CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(icon, fontSize = 12.sp)
        Text(label, color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun SheetAttachCircle(icon: String, label: String, primary: Color, secondary: Color, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(primary.copy(alpha = 0.86f), secondary.copy(alpha = 0.86f))))
                .border(1.dp, Color.White.copy(alpha = 0.32f), CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Text(icon, fontSize = 22.sp)
        }
        Text(label, color = Color(0xFFD7D2E8), fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SheetGroup(
    title: String,
    items: List<SheetToolItem>,
    accent: Color,
    onPick: (SheetToolItem) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, color = Color(0xFFA8A2BE), fontSize = 11.sp, fontWeight = FontWeight.Bold)
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            items.forEach { item ->
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .border(1.dp, if (item.isOnline) Color(0xFFFBBF24).copy(alpha = 0.45f) else accent.copy(alpha = 0.30f), RoundedCornerShape(14.dp))
                        .clickable { onPick(item) }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(item.icon, fontSize = 12.sp)
                    Text(item.label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    if (item.isOnline) {
                        Text(
                            "Online",
                            color = Color(0xFFFBBF24),
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color(0xFFFBBF24).copy(alpha = 0.16f))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
            }
        }
    }
}
