package ai.nexa.personal.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import kotlinx.coroutines.delay
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.nexa.personal.power.NexaMission
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun NexaLivingGreetingHeader(
    greeting: LivingGreeting,
    activeMode: CommandCenterMode,
    accent: Color,
    secondaryAccent: Color,
    onOpenModeSwitcher: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = greeting.headline,
                    color = NexaText,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = greeting.dateLine,
                    color = Color(0xFFCBD5E1),
                    fontSize = 11.5.sp,
                    maxLines = 1
                )
            }
            Text(
                text = greeting.contextLine,
                color = accent.copy(alpha = 0.90f),
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            modifier = Modifier
                .heightIn(min = 32.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(accent.copy(alpha = 0.12f))
                .border(1.dp, accent.copy(alpha = 0.30f), RoundedCornerShape(999.dp))
                .clickable(onClick = onOpenModeSwitcher)
                .padding(horizontal = 10.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "${activeMode.title} ▾",
                color = NexaText,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
fun NexaBriefingCarouselCard(
    pages: List<BriefingCardItem>,
    accent: Color,
    secondaryAccent: Color,
    onAction: (BriefingCardItem) -> Unit
) {
    if (pages.isEmpty()) return
    val pagerState = rememberPagerState(pageCount = { pages.size })
    val isDragged by pagerState.interactionSource.collectIsDraggedAsState()
    val cardInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val isPressed by cardInteraction.collectIsPressedAsState()
    LaunchedEffect(pagerState, pages.size, isDragged, isPressed, pagerState.isScrollInProgress) {
        if (pages.size <= 1 || isDragged || isPressed || pagerState.isScrollInProgress) return@LaunchedEffect
        delay(4500L)
        val next = (pagerState.currentPage + 1) % pages.size
        pagerState.animateScrollToPage(next)
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth()
        ) { pageIdx ->
            val item = pages[pageIdx]
            val pageOffset = kotlin.math.abs((pagerState.currentPage - pageIdx) + pagerState.currentPageOffsetFraction).coerceIn(0f, 1f)
            val iconGlyph = when (item.kind) {
                BriefingPageKind.NEXT_EVENT -> "🕒"
                BriefingPageKind.MISSION -> "⚡"
                BriefingPageKind.MEMORY -> "🧠"
                BriefingPageKind.BRIEFING -> "✦"
                BriefingPageKind.SUGGESTION -> "☁️"
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        val s = 1f - pageOffset * 0.04f
                        scaleX = s
                        scaleY = s
                        alpha = 1f - pageOffset * 0.25f
                    }
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(
                                accent.copy(alpha = 0.14f),
                                Color(0xCC0A1228),
                                secondaryAccent.copy(alpha = 0.12f)
                            )
                        )
                    )
                    .border(
                        1.dp,
                        Brush.linearGradient(
                            listOf(
                                Color.White.copy(alpha = 0.24f),
                                accent.copy(alpha = 0.36f),
                                secondaryAccent.copy(alpha = 0.26f)
                            )
                        ),
                        RoundedCornerShape(16.dp)
                    )
                    .clickable(interactionSource = cardInteraction, indication = null) { onAction(item) }
            ) {
                // Inner top glass highlight
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(14.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.White.copy(alpha = 0.09f), Color.Transparent)
                            )
                        )
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 60.dp)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.14f))
                            .border(1.dp, accent.copy(alpha = 0.38f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(text = iconGlyph, fontSize = 14.sp)
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = item.title.uppercase(Locale.US),
                                color = accent,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.sp
                            )
                            if (item.badge.isNotBlank()) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(
                                            (if (item.isRealData) accent else NexaMuted).copy(alpha = 0.18f)
                                        )
                                        .padding(horizontal = 6.dp, vertical = 1.dp)
                                ) {
                                    Text(
                                        text = item.badge,
                                        color = if (item.isRealData) accent else Color(0xFFCBD5E1),
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                        Text(
                            text = item.headline,
                            color = NexaText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = item.detail,
                            color = Color(0xFFCBD5E1),
                            fontSize = 11.5.sp,
                            lineHeight = 14.5.sp,
                            maxLines = 2
                        )
                    }
                    if (item.actionLabel.isNotBlank()) {
                        Text(
                            text = item.actionLabel,
                            color = NexaText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(accent.copy(alpha = 0.22f), secondaryAccent.copy(alpha = 0.18f))
                                    )
                                )
                                .border(0.9.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                                .nexaInteractivePress(accent = accent, pressedScale = 0.92f) { onAction(item) }
                                .padding(horizontal = 11.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }
        if (pages.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                pages.forEachIndexed { idx, _ ->
                    val selected = idx == pagerState.currentPage
                    val dotWidth by animateDpAsState(
                        targetValue = if (selected) 18.dp else 6.dp,
                        animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
                        label = "liquidDotWidth"
                    )
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .size(width = dotWidth, height = 5.dp)
                            .clip(CircleShape)
                            .background(
                                if (selected) accent else Color(0xFF64748B).copy(alpha = 0.50f)
                            )
                    )
                }
            }
        }
    }
}

@Composable
fun NexaActiveMissionLiveCard(
    mission: NexaMission,
    accent: Color,
    secondaryAccent: Color,
    onStop: () -> Unit,
    onOpenStudio: () -> Unit
) {
    val total = mission.steps.size.coerceAtLeast(1)
    val done = mission.completedSteps.coerceIn(0, total)
    val progress = done.toFloat() / total.toFloat()
    val currentStep = mission.steps.getOrNull(done) ?: if (done >= total) "Finalizing" else "Running"
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(accent.copy(alpha = 0.16f), secondaryAccent.copy(alpha = 0.12f))
                )
            )
            .border(1.dp, accent.copy(alpha = 0.40f), RoundedCornerShape(16.dp))
            .clickable(onClick = onOpenStudio)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "MISSION · $done/$total",
                color = accent,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(NexaRed.copy(alpha = 0.20f))
                    .border(1.dp, NexaRed.copy(alpha = 0.50f), RoundedCornerShape(999.dp))
                    .clickable(onClick = onStop)
                    .padding(horizontal = 10.dp, vertical = 3.dp)
            ) {
                Text("Stop", color = Color(0xFFFCA5A5), fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Text(
            text = mission.goal,
            color = NexaText,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "Current: $currentStep",
            color = NexaMuted,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
            color = accent,
            trackColor = Color.White.copy(alpha = 0.12f)
        )
    }
}

@Composable
fun NexaSuggestionChipsRow(
    chips: List<ContextSuggestionChip>,
    accent: Color,
    onChipClick: (ContextSuggestionChip) -> Unit
) {
    if (chips.isEmpty()) return
    val haptic = LocalHapticFeedback.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        chips.take(NexaCommandCenterLogic.MAX_SUGGESTION_CHIPS).forEach { chip ->
            Box(
                modifier = Modifier
                    .heightIn(min = 38.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(accent.copy(alpha = 0.11f))
                    .border(1.dp, accent.copy(alpha = 0.30f), RoundedCornerShape(999.dp))
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onChipClick(chip)
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = chip.label,
                    color = NexaText,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NexaQuickActionPillsRow(
    order: List<QuickActionPillId>,
    accent: Color,
    secondaryAccent: Color,
    onPillClick: (QuickActionPillId) -> Unit,
    onReorder: (Int, Int) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var editingOrder by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (editingOrder) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Tap a pill to move it left",
                    color = accent,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Done",
                    color = accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(accent.copy(alpha = 0.16f))
                        .clickable { editingOrder = false }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            order.take(NexaCommandCenterLogic.MAX_QUICK_ACTION_PILLS).forEachIndexed { idx, pill ->
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.White.copy(alpha = 0.08f),
                                    secondaryAccent.copy(alpha = 0.08f)
                                )
                            )
                        )
                        .border(
                            1.dp,
                            (if (editingOrder) accent else accent.copy(alpha = 0.34f)),
                            RoundedCornerShape(14.dp)
                        )
                        .combinedClickable(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                if (editingOrder) {
                                    val target = if (idx > 0) idx - 1 else (order.size - 1)
                                    onReorder(idx, target)
                                } else {
                                    onPillClick(pill)
                                }
                            },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                editingOrder = !editingOrder
                            }
                        )
                        .semantics {
                            role = Role.Button
                            contentDescription = pill.defaultLabel
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (editingOrder && idx > 0) "◀ ${pill.defaultLabel}" else pill.defaultLabel,
                        color = NexaText,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
fun NexaUnifiedSmartActionRow(
    chips: List<ContextSuggestionChip>,
    quickOrder: List<QuickActionPillId>,
    accent: Color,
    secondaryAccent: Color,
    onChipClick: (ContextSuggestionChip) -> Unit,
    onPillClick: (QuickActionPillId) -> Unit,
    onReorder: (Int, Int) -> Unit
) {
    var showQuickTools by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .heightIn(min = 42.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (showQuickTools) secondaryAccent.copy(alpha = 0.22f) else accent.copy(alpha = 0.16f))
                .border(1.dp, (if (showQuickTools) secondaryAccent else accent).copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                .clickable { showQuickTools = !showQuickTools }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (showQuickTools) "Quick ⇄" else "For You ⇄",
                color = NexaText,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    drawRect(
                        brush = Brush.horizontalGradient(
                            0.84f to Color.Black,
                            1.0f to Color.Transparent
                        ),
                        blendMode = BlendMode.DstIn
                    )
                }
        ) {
            if (showQuickTools) {
                NexaQuickActionPillsRow(
                    order = quickOrder,
                    accent = accent,
                    secondaryAccent = secondaryAccent,
                    onPillClick = onPillClick,
                    onReorder = onReorder
                )
            } else {
                NexaSuggestionChipsRow(
                    chips = chips,
                    accent = accent,
                    onChipClick = onChipClick
                )
            }
        }
    }
}

@Composable
fun NexaHeyNexaStatusPill(
    statusUi: HeyNexaStatusUi,
    accent: Color,
    onClick: () -> Unit,
    onOpenCommandCenterDrawer: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 42.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(
                    when {
                        statusUi.isListening -> accent.copy(alpha = 0.16f)
                        statusUi.isWarning -> NexaAmber.copy(alpha = 0.14f)
                        else -> Color.White.copy(alpha = 0.06f)
                    }
                )
                .border(
                    1.dp,
                    when {
                        statusUi.isListening -> accent.copy(alpha = 0.48f)
                        statusUi.isWarning -> NexaAmber.copy(alpha = 0.45f)
                        else -> NexaMuted.copy(alpha = 0.30f)
                    },
                    RoundedCornerShape(999.dp)
                )
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            statusUi.isListening -> Color(0xFF34D399)
                            statusUi.isWarning -> NexaAmber
                            else -> NexaMuted
                        }
                    )
            )
            Text(
                text = statusUi.label,
                color = when {
                    statusUi.isListening -> NexaText
                    statusUi.isWarning -> NexaAmber
                    else -> NexaMuted
                },
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            modifier = Modifier
                .heightIn(min = 42.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(accent.copy(alpha = 0.14f))
                .border(1.dp, accent.copy(alpha = 0.36f), RoundedCornerShape(999.dp))
                .clickable(onClick = onOpenCommandCenterDrawer)
                .padding(horizontal = 14.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "✦ Command Hub",
                color = accent,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
fun NexaProactiveHubModal(
    visible: Boolean,
    accent: Color,
    secondaryAccent: Color,
    activeMode: CommandCenterMode,
    guardian: GuardianStripState,
    stage3: Stage3StatusSnapshot,
    timeline: List<DayTimelineEntry>,
    memoryCount: Int,
    latestMemory: String?,
    onSelectMode: (CommandCenterMode) -> Unit,
    onOpenAmbientDesk: () -> Unit,
    onForgetLatestMemory: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenCallShield: () -> Unit,
    onOpenVisionHistory: () -> Unit,
    onOpenMissions: () -> Unit,
    onOpenTypeWithPrompt: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically()
    ) {
        var guardianExpanded by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = Color(0xFF0A1022),
            title = {
                Column {
                    Text(
                        text = "Living Command Hub",
                        color = NexaText,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Modes · Guardian · Memory · Timeline",
                        color = NexaMuted,
                        fontSize = 11.sp
                    )
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 1. Mode Switcher (including Ambient Desk Mode)
                    Text("MODES", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CommandCenterMode.entries.forEach { mode ->
                            val selected = mode == activeMode
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) accent.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.06f))
                                    .border(1.dp, if (selected) accent else Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                                    .clickable { onSelectMode(mode) }
                                    .padding(horizontal = 10.dp, vertical = 7.dp)
                            ) {
                                Text(mode.title, color = NexaText, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(secondaryAccent.copy(alpha = 0.16f))
                                .border(1.dp, secondaryAccent.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                                .clickable(onClick = onOpenAmbientDesk)
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        ) {
                            Text("Desk", color = NexaText, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    // 2. Guardian Strip (Expandable)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.05f))
                            .border(1.dp, accent.copy(alpha = 0.26f), RoundedCornerShape(14.dp))
                            .clickable { guardianExpanded = !guardianExpanded }
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("GUARDIAN STRIP", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Text(if (guardianExpanded) "Hide" else "Expand", color = NexaMuted, fontSize = 10.5.sp)
                        }
                        Text(
                            text = "Call Shield: ${if (guardian.callShieldActive) "On" else "Off"} (${guardian.blockedCount} blocked) · Mic: ${if (guardian.micGranted) "OK" else "Missing"}",
                            color = NexaText,
                            fontSize = 11.5.sp
                        )
                        if (guardianExpanded) {
                            Text(
                                text = "Notifications: ${guardian.latestMaskedNotification}",
                                color = NexaMuted,
                                fontSize = 11.sp
                            )
                            Text(
                                text = "Calendar: ${if (guardian.calendarGranted) "Authorized" else "Not granted"} · Battery: ${if (guardian.batteryPct >= 0) "${guardian.batteryPct}%" else "Unknown"}",
                                color = NexaMuted,
                                fontSize = 11.sp
                            )
                            if (guardian.thermalWarning != null) {
                                Text(guardian.thermalWarning, color = NexaAmber, fontSize = 11.sp)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Call Shield", color = accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = onOpenCallShield))
                                Text("Permissions", color = accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = onOpenPermissions))
                            }
                        }
                    }

                    // 3. Memory Recall
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.05f))
                            .border(1.dp, secondaryAccent.copy(alpha = 0.26f), RoundedCornerShape(14.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("MEMORY RECALL ($memoryCount)", color = secondaryAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Text(
                            text = latestMemory ?: "No personal memories stored locally yet.",
                            color = NexaText,
                            fontSize = 11.5.sp
                        )
                        if (latestMemory != null) {
                            Text(
                                text = "Forget latest memory",
                                color = Color(0xFFFCA5A5),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable(onClick = onForgetLatestMemory)
                            )
                        }
                    }

                    // 4. Day Timeline
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.05f))
                            .border(1.dp, accent.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("DAY TIMELINE", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        timeline.take(5).forEach { entry ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = if (entry.isNowMarker) "● ${entry.timeLabel} — Now" else "${entry.timeLabel} · ${entry.title}",
                                    color = if (entry.isNowMarker) accent else NexaText,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (entry.isNowMarker) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(entry.sourceKind, color = NexaMuted, fontSize = 10.sp)
                            }
                        }
                    }

                    // 5. Stage 3 JARVIS Integrations
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.05f))
                            .border(1.dp, accent.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("JARVIS INTEGRATIONS", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Text(
                            text = "Media: ${if (stage3.mediaPlaying) "Audio active" else "Idle"} · Gestures: ${if (stage3.handGestureEnabled) "On" else "Off"} · Vision history: ${stage3.visionHistoryCount}",
                            color = NexaText,
                            fontSize = 11.sp
                        )
                        Text(
                            text = "Money Guardian: ${stage3.moneySummary} · Learned macros: ${stage3.teachableCount}",
                            color = NexaMuted,
                            fontSize = 11.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 2.dp)) {
                            Text("Translate", color = accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { onOpenTypeWithPrompt("Translate: ") })
                            Text("Vision", color = accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = onOpenVisionHistory))
                            Text("Missions", color = accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = onOpenMissions))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onDismiss) {
                    Text("Close", color = accent, fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }
}

@Composable
fun NexaAmbientDeskOverlay(
    visible: Boolean,
    accent: Color,
    greeting: LivingGreeting,
    weatherLine: String,
    onTalk: () -> Unit,
    onExit: () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut()
    ) {
        val timeText = remember { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()) }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF040712))
                .systemBarsPadding()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("AMBIENT DESK MODE", color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp)
                Text(timeText, color = NexaText, fontSize = 56.sp, fontWeight = FontWeight.Light)
                Text("${greeting.headline} · ${greeting.dateLine}", color = NexaMuted, fontSize = 14.sp)
                Text(weatherLine, color = accent.copy(alpha = 0.88f), fontSize = 13.sp)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(accent.copy(alpha = 0.22f))
                            .border(1.dp, accent, RoundedCornerShape(999.dp))
                            .clickable(onClick = onTalk)
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Talk to NEXA", color = NexaText, fontWeight = FontWeight.SemiBold)
                    }
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .border(1.dp, Color.White.copy(alpha = 0.20f), RoundedCornerShape(999.dp))
                            .clickable(onClick = onExit)
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Exit", color = NexaMuted, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}
