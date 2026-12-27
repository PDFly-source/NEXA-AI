package ai.nexa.personal.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ai.nexa.personal.core.NexaAvatarCatalog
import ai.nexa.personal.core.NexaAvatarDrawables
import ai.nexa.personal.core.NexaAvatarSpec
import ai.nexa.personal.core.NexaGlassPreset
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

private fun glassColorsFor(spec: NexaAvatarSpec, preset: NexaGlassPreset): Pair<Color, Color> {
    val c1 = preset.c1Hex?.let { Color(it) } ?: Color(spec.accent1Hex)
    val c2 = preset.c2Hex?.let { Color(it) } ?: Color(spec.accent2Hex)
    return c1 to c2
}

/**
 * Circular frosted-glass portrait of any of the 34 built-in 3D Glassmorphism Avatar Studio
 * characters. Renders 100% offline everywhere the user's profile appears.
 */
@Composable
internal fun NexaAvatarImage(
    avatarId: String?,
    size: Dp,
    modifier: Modifier = Modifier,
    ringWidth: Dp = 1.6.dp,
    ringColor: Color? = null,
    glassPresetId: String? = null
) {
    val spec = NexaAvatarCatalog.resolveOrDefault(avatarId)
    val preset = NexaAvatarCatalog.resolveGlassPreset(glassPresetId)
    val (c1, c2) = glassColorsFor(spec, preset)
    val rim = ringColor ?: c1
    val resId = NexaAvatarDrawables.resFor(spec.id)
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    listOf(
                        c1.copy(alpha = preset.alpha1),
                        c2.copy(alpha = preset.alpha2),
                        Color.White.copy(alpha = 0.08f)
                    )
                )
            )
            .border(
                ringWidth,
                Brush.sweepGradient(listOf(rim, c2.copy(alpha = 0.65f), rim)),
                CircleShape
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        // Subtle radial inner glow orb
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        listOf(Color.White.copy(alpha = 0.30f), Color.Transparent)
                    )
                )
        )
        Image(
            painter = painterResource(id = resId),
            contentDescription = "${spec.displayName} avatar",
            contentScale = ContentScale.Fit,
            alignment = Alignment.BottomCenter,
            modifier = Modifier
                .fillMaxSize(0.92f)
                .padding(top = 2.dp)
        )
        // Diagonal glass reflection sheen
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        0f to Color.White.copy(alpha = 0.24f),
                        0.42f to Color.White.copy(alpha = 0.04f),
                        0.65f to Color.Transparent
                    )
                )
        )
    }
}

/**
 * Full-screen native Jetpack Compose 3D Glassmorphism Avatar Studio (zero WebView / JS bridge).
 * Opens whenever the user taps their profile DP!
 */
@Composable
internal fun NexaAvatarStudioDialog(
    currentAvatarId: String,
    currentGlassPreset: String,
    syncStateLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (NexaAvatarSpec, NexaGlassPreset) -> Unit
) {
    val scope = rememberCoroutineScope()
    var filter by remember { mutableStateOf("all") }
    var viewMode by remember { mutableStateOf("swipe") } // "swipe" | "grid"
    var activePresetId by remember { mutableStateOf(NexaAvatarCatalog.resolveGlassPreset(currentGlassPreset).id) }
    var previewSpec by remember { mutableStateOf(NexaAvatarCatalog.resolveOrDefault(currentAvatarId)) }

    val filtered = remember(filter) { NexaAvatarCatalog.filterBy(filter) }
    val preset = NexaAvatarCatalog.resolveGlassPreset(activePresetId)
    val (targetC1, targetC2) = glassColorsFor(previewSpec, preset)
    val animC1 by animateColorAsState(targetC1, tween(500), label = "studioOrb1")
    val animC2 by animateColorAsState(targetC2, tween(500), label = "studioOrb2")

    // Keep preview inside the filtered list when switching filters
    LaunchedEffect(filter) {
        if (filtered.none { it.id == previewSpec.id } && filtered.isNotEmpty()) {
            previewSpec = filtered.first()
        }
    }

    val initialPage = remember(filtered, previewSpec.id) {
        filtered.indexOfFirst { it.id == previewSpec.id }.coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(initialPage = initialPage) { filtered.size }

    LaunchedEffect(pagerState.currentPage, filter) {
        val item = filtered.getOrNull(pagerState.currentPage)
        if (item != null && viewMode == "swipe") {
            previewSpec = item
        }
    }
    LaunchedEffect(filter) {
        val idx = filtered.indexOfFirst { it.id == previewSpec.id }.coerceAtLeast(0)
        if (pagerState.currentPage != idx && filtered.isNotEmpty()) {
            pagerState.scrollToPage(idx)
        }
    }

    // 3D touch-tilt state for the spotlight portrait card
    var tiltX by remember { mutableFloatStateOf(0f) }
    var tiltY by remember { mutableFloatStateOf(0f) }
    val animTiltX by animateFloatAsState(tiltX, tween(140), label = "tiltX")
    val animTiltY by animateFloatAsState(tiltY, tween(140), label = "tiltY")

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = true)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF1D1236), Color(0xFF0D0919), Color(0xFF07060D))
                    )
                )
        ) {
            // Ambient glowing floating orbs tinted to the active avatar
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(animC1.copy(alpha = 0.40f), Color.Transparent),
                        center = Offset(size.width * 0.14f, size.height * 0.10f),
                        radius = size.width * 0.72f
                    ),
                    center = Offset(size.width * 0.14f, size.height * 0.10f),
                    radius = size.width * 0.72f
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(animC2.copy(alpha = 0.36f), Color.Transparent),
                        center = Offset(size.width * 0.88f, size.height * 0.88f),
                        radius = size.width * 0.70f
                    ),
                    center = Offset(size.width * 0.88f, size.height * 0.88f),
                    radius = size.width * 0.70f
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(animC1.copy(alpha = 0.18f), Color.Transparent),
                        center = Offset(size.width * 0.50f, size.height * 0.45f),
                        radius = size.width * 0.46f
                    ),
                    center = Offset(size.width * 0.50f, size.height * 0.45f),
                    radius = size.width * 0.46f
                )
            }

            Scaffold(
                containerColor = Color.Transparent,
                topBar = {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .displayCutoutPadding()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Brush.linearGradient(listOf(animC1, animC2)))
                                    .border(1.dp, Color.White.copy(alpha = 0.32f), RoundedCornerShape(12.dp))
                                    .clickable(onClick = onDismiss),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("←", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            }
                            Column {
                                Text("3D Glassmorphism Avatar Studio", color = Color(0xFFF8F7FC), fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("34 unique characters · Tap or swipe", color = Color(0xFFA8A2BE), fontSize = 11.sp)
                            }
                        }
                        // View mode toggle (Swipe | Grid)
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(12.dp))
                                .padding(3.dp)
                        ) {
                            listOf("swipe" to "Swipe", "grid" to "Grid").forEach { (id, label) ->
                                val active = viewMode == id
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(if (active) Color.White.copy(alpha = 0.18f) else Color.Transparent)
                                        .clickable { viewMode = id }
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Text(label, color = if (active) Color.White else Color(0xFFA8A2BE), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                },
                bottomBar = {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF0B0716).copy(alpha = 0.94f))
                            .border(width = 0.5.dp, color = Color.White.copy(alpha = 0.12f))
                            .navigationBarsPadding()
                            .displayCutoutPadding()
                            .imePadding()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(0.36f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White.copy(alpha = 0.10f))
                                .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(16.dp))
                                .clickable(onClick = onDismiss)
                                .testTag("avatar_studio_close_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Close", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Box(
                            modifier = Modifier
                                .weight(0.64f)
                                .height(48.dp)
                                .shadow(16.dp, RoundedCornerShape(16.dp), ambientColor = animC1, spotColor = animC1)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Brush.linearGradient(listOf(animC1, animC2)))
                                .border(1.dp, Color.White.copy(alpha = 0.34f), RoundedCornerShape(16.dp))
                                .clickable { onConfirm(previewSpec, preset) }
                                .testTag("avatar_studio_confirm_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Use ${previewSpec.displayName}", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {

                // Spotlight Selected Character Panel
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.03f))
                            )
                        )
                        .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(24.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Interactive 3D tiltable glass portrait frame
                        Box(
                            modifier = Modifier
                                .size(116.dp)
                                .graphicsLayer {
                                    rotationX = animTiltX
                                    rotationY = animTiltY
                                    cameraDistance = 12f * density
                                }
                                .pointerInput(Unit) {
                                    detectDragGestures(
                                        onDragEnd = { tiltX = 0f; tiltY = 0f },
                                        onDragCancel = { tiltX = 0f; tiltY = 0f }
                                    ) { _, drag ->
                                        tiltY = (tiltY + drag.x * 0.18f).coerceIn(-18f, 18f)
                                        tiltX = (tiltX - drag.y * 0.18f).coerceIn(-18f, 18f)
                                    }
                                }
                                .shadow(18.dp, RoundedCornerShape(24.dp), ambientColor = animC1, spotColor = animC1)
                                .clip(RoundedCornerShape(24.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(
                                            animC1.copy(alpha = preset.alpha1),
                                            animC2.copy(alpha = preset.alpha2),
                                            Color.White.copy(alpha = 0.08f)
                                        )
                                    )
                                )
                                .border(1.4.dp, Color.White.copy(alpha = 0.36f), RoundedCornerShape(24.dp)),
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            Image(
                                painter = painterResource(id = NexaAvatarDrawables.resFor(previewSpec.id)),
                                contentDescription = previewSpec.displayName,
                                contentScale = ContentScale.Fit,
                                alignment = Alignment.BottomCenter,
                                modifier = Modifier.fillMaxSize(0.94f)
                            )
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.linearGradient(
                                            0f to Color.White.copy(alpha = 0.28f),
                                            0.44f to Color.White.copy(alpha = 0.04f),
                                            0.68f to Color.Transparent
                                        )
                                    )
                            )
                        }

                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(Brush.linearGradient(listOf(animC1, animC2)))
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text(previewSpec.vibe.uppercase(), color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                }
                                Text(
                                    "#${previewSpec.number.toString().padStart(2, '0')} / ${NexaAvatarCatalog.ALL_AVATARS.size}",
                                    color = Color(0xFFA8A2BE),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Text(previewSpec.displayName, color = Color(0xFFF8F7FC), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                            Text("${previewSpec.gender} · ${previewSpec.hair}", color = Color(0xFFD7D2E8), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(previewSpec.outfit, color = Color(0xFFA8A2BE), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val pillColor = when (syncStateLabel) {
                                "Synced to cloud" -> Color(0xFF34D399)
                                "Sync failed" -> Color(0xFFF87171)
                                "Sync pending", "Restore in progress" -> Color(0xFFFBBF24)
                                else -> Color(0xFF93C5FD)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Box(Modifier.size(6.dp).clip(CircleShape).background(pillColor))
                                Text(syncStateLabel.ifBlank { "Saved locally" }, color = pillColor, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    // Glass Tint Swatches + Actions
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text("Glass", color = Color(0xFFA8A2BE), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            NexaAvatarCatalog.GLASS_PRESETS.forEach { gp ->
                                val active = activePresetId == gp.id
                                val swC1 = gp.c1Hex?.let { Color(it) } ?: Color(previewSpec.accent1Hex)
                                val swC2 = gp.c2Hex?.let { Color(it) } ?: Color(previewSpec.accent2Hex)
                                Box(
                                    modifier = Modifier
                                        .size(if (active) 24.dp else 20.dp)
                                        .clip(CircleShape)
                                        .background(Brush.linearGradient(listOf(swC1, swC2)))
                                        .border(if (active) 2.dp else 1.dp, if (active) Color.White else Color.White.copy(alpha = 0.28f), CircleShape)
                                        .clickable { activePresetId = gp.id }
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(10.dp))
                                .clickable {
                                    val pick = filtered.randomOrNull() ?: NexaAvatarCatalog.DEFAULT_AVATAR
                                    previewSpec = pick
                                    val idx = filtered.indexOfFirst { it.id == pick.id }.coerceAtLeast(0)
                                    scope.launch { pagerState.animateScrollToPage(idx) }
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text("↻ Random", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                // Filter Pills Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf("all" to "All (34)", "Female" to "Female", "Male" to "Male", "Glasses" to "Glasses", "Headwear" to "Headwear").forEach { (id, label) ->
                        val active = filter == id
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (active) Color.White.copy(alpha = 0.94f) else Color.White.copy(alpha = 0.07f))
                                .border(1.dp, if (active) Color.White else Color.White.copy(alpha = 0.16f), CircleShape)
                                .clickable { filter = id }
                                .padding(horizontal = 13.dp, vertical = 7.dp)
                        ) {
                            Text(
                                label,
                                color = if (active) Color(0xFF110C1F) else Color(0xFFA8A2BE),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                // Main Content Area: Horizontal Swipe Carousel OR Grid
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (viewMode == "swipe") {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                HorizontalPager(
                                    state = pagerState,
                                    contentPadding = PaddingValues(horizontal = 72.dp),
                                    pageSpacing = 12.dp,
                                    modifier = Modifier.fillMaxWidth()
                                ) { pageIdx ->
                                    val spec = filtered[pageIdx]
                                    val pageOffset = ((pagerState.currentPage - pageIdx) + pagerState.currentPageOffsetFraction).coerceIn(-2f, 2f)
                                    val absOff = pageOffset.absoluteValue
                                    val scale = (1.04f - absOff * 0.15f).coerceIn(0.84f, 1.04f)
                                    val alphaVal = (1f - absOff * 0.35f).coerceIn(0.55f, 1f)
                                    val rotY = (pageOffset * -12f).coerceIn(-16f, 16f)
                                    val selected = spec.id == previewSpec.id
                                    StudioAvatarCard(
                                        spec = spec,
                                        preset = preset,
                                        selected = selected,
                                        modifier = Modifier
                                            .graphicsLayer {
                                                scaleX = scale
                                                scaleY = scale
                                                alpha = alphaVal
                                                rotationY = rotY
                                                cameraDistance = 12f * density
                                            },
                                        onClick = {
                                            previewSpec = spec
                                            scope.launch { pagerState.animateScrollToPage(pageIdx) }
                                        }
                                    )
                                }

                                // Prev / Next quick-tap glass arrows
                                if (pagerState.currentPage > 0) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.CenterStart)
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFF120D20).copy(alpha = 0.78f))
                                            .border(1.dp, Color.White.copy(alpha = 0.24f), CircleShape)
                                            .clickable {
                                                scope.launch { pagerState.animateScrollToPage((pagerState.currentPage - 1).coerceAtLeast(0)) }
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("‹", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                if (pagerState.currentPage < filtered.lastIndex) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.CenterEnd)
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFF120D20).copy(alpha = 0.78f))
                                            .border(1.dp, Color.White.copy(alpha = 0.24f), CircleShape)
                                            .clickable {
                                                scope.launch { pagerState.animateScrollToPage((pagerState.currentPage + 1).coerceAtMost(filtered.lastIndex)) }
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("›", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }

                            Spacer(Modifier.height(14.dp))
                            Text(
                                "← Swipe horizontally through ${filtered.size} avatars →",
                                color = Color(0xFFA8A2BE),
                                fontSize = 11.sp
                            )
                            Spacer(Modifier.height(8.dp))
                            // Compact animated dot indicator window
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                                val start = (pagerState.currentPage - 4).coerceAtLeast(0)
                                val end = (start + 9).coerceAtMost(filtered.lastIndex)
                                for (i in start..end) {
                                    val active = i == pagerState.currentPage
                                    val w by animateDpAsState(if (active) 24.dp else 7.dp, tween(220), label = "dotW")
                                    Box(
                                        Modifier
                                            .height(7.dp)
                                            .width(w)
                                            .clip(CircleShape)
                                            .background(
                                                if (active) Brush.horizontalGradient(listOf(animC1, animC2))
                                                else Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.24f)))
                                            )
                                            .clickable { scope.launch { pagerState.animateScrollToPage(i) } }
                                    )
                                }
                            }
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 8.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(filtered, key = { it.id }) { spec ->
                                StudioAvatarCard(
                                    spec = spec,
                                    preset = preset,
                                    selected = spec.id == previewSpec.id,
                                    onClick = { previewSpec = spec }
                                )
                            }
                        }
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun StudioAvatarCard(
    spec: NexaAvatarSpec,
    preset: NexaGlassPreset,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val (c1, c2) = glassColorsFor(spec, preset)
    val borderColor by animateColorAsState(
        targetValue = if (selected) Color.White.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.16f),
        animationSpec = tween(220),
        label = "cardBorder"
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.linearGradient(
                    listOf(Color.White.copy(alpha = if (selected) 0.15f else 0.09f), Color.White.copy(alpha = 0.03f))
                )
            )
            .border(if (selected) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(24.dp))
            .clickable(onClick = onClick)
            .padding(11.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(18.dp))
                .background(
                    Brush.linearGradient(
                        listOf(
                            c1.copy(alpha = preset.alpha1),
                            c2.copy(alpha = preset.alpha2),
                            Color.White.copy(alpha = 0.07f)
                        )
                    )
                )
                .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(18.dp)),
            contentAlignment = Alignment.BottomCenter
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            listOf(Color.White.copy(alpha = 0.32f), Color.Transparent)
                        )
                    )
            )
            Image(
                painter = painterResource(id = NexaAvatarDrawables.resFor(spec.id)),
                contentDescription = spec.displayName,
                contentScale = ContentScale.Fit,
                alignment = Alignment.BottomCenter,
                modifier = Modifier.fillMaxSize(0.92f)
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            0f to Color.White.copy(alpha = 0.26f),
                            0.42f to Color.White.copy(alpha = 0.04f),
                            0.65f to Color.Transparent
                        )
                    )
            )
            // Number badge
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(7.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF0C0916).copy(alpha = 0.56f))
                    .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text("#${spec.number.toString().padStart(2, '0')}", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
            // Selected emerald checkmark
            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(Color(0xFF22C55E), Color(0xFF10B981))))
                        .border(1.5.dp, Color.White.copy(alpha = 0.9f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text("✓", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(spec.displayName, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(spec.tagline, color = Color(0xFFA8A2BE), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 2.dp)) {
                spec.tags.take(2).forEach { tag ->
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.08f))
                            .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(tag, color = Color(0xFFE4DEF7), fontSize = 9.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}
