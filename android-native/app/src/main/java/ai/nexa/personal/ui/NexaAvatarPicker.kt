package ai.nexa.personal.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.nexa.personal.core.NexaAvatarCatalog
import ai.nexa.personal.core.NexaAvatarDrawables
import ai.nexa.personal.core.NexaAvatarSpec

/**
 * Circular built-in NEXA AI avatar portrait used across Profile, 3-dot Menu,
 * and Settings so the user's selected identity stays consistent everywhere offline.
 */
@Composable
internal fun NexaAvatarImage(
    avatarId: String?,
    size: Dp,
    modifier: Modifier = Modifier,
    ringWidth: Dp = 1.5.dp,
    ringColor: Color? = null
) {
    val spec = NexaAvatarCatalog.resolveOrDefault(avatarId)
    val accent = ringColor ?: Color(spec.accentHex)
    val resId = NexaAvatarDrawables.resFor(spec.id)
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(Color(0xFF0A1020))
            .border(ringWidth, Brush.sweepGradient(listOf(accent, accent.copy(alpha = 0.35f), accent)), CircleShape)
            .padding(2.dp),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(id = resId),
            contentDescription = spec.displayName,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
        )
    }
}

/**
 * Premium glassmorphism avatar selector featuring:
 * - Flagship circular preview + truthful sync status pill
 * - All 10 unique built-in selectable AI avatars (offline, zero upload required)
 * - Smooth selection scale/glow animations and optional reset back to the default flagship avatar
 */
@Composable
internal fun NexaAvatarSelectorSection(
    selectedAvatarId: String,
    syncStateLabel: String,
    onSelectAvatar: (NexaAvatarSpec) -> Unit
) {
    val active = NexaAvatarCatalog.resolveOrDefault(selectedAvatarId)
    val activeAccent = Color(active.accentHex)
    val pillColor = when (syncStateLabel) {
        "Synced to cloud" -> Color(0xFF34D399)
        "Sync failed" -> Color(0xFFF87171)
        "Sync pending", "Restore in progress" -> Color(0xFFFBBF24)
        else -> Color(0xFF93C5FD)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.08f),
                        Color.White.copy(alpha = 0.03f)
                    )
                )
            )
            .border(1.dp, activeAccent.copy(alpha = 0.28f), RoundedCornerShape(22.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Selected Avatar Preview Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(92.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(activeAccent.copy(alpha = 0.42f), Color.Transparent)
                            )
                        )
                )
                NexaAvatarImage(
                    avatarId = active.id,
                    size = 82.dp,
                    ringWidth = 2.dp,
                    ringColor = activeAccent
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    if (active.isDefault) "FLAGSHIP DEFAULT" else "SELECTED AVATAR",
                    color = activeAccent,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.4.sp
                )
                Text(
                    active.displayName,
                    color = NexaText,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    active.tagline,
                    color = NexaMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(pillColor.copy(alpha = 0.16f))
                            .border(1.dp, pillColor.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                            .padding(horizontal = 9.dp, vertical = 3.dp)
                    ) {
                        Text(
                            syncStateLabel.ifBlank { "Saved locally" },
                            color = pillColor,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (!active.isDefault) {
                        Text(
                            "Use default",
                            color = NexaMuted,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clickable { onSelectAvatar(NexaAvatarCatalog.DEFAULT_AVATAR) }
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }

        // Section Label
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "CHOOSE YOUR AI AVATAR (10 BUILT-IN)",
                color = NexaMuted,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp
            )
            Text(
                "Auto-synced",
                color = activeAccent.copy(alpha = 0.85f),
                fontSize = 9.sp,
                fontWeight = FontWeight.Medium
            )
        }

        // 2x5 Responsive Glassmorphism Grid of all 10 selectable avatars
        NexaAvatarCatalog.SELECTABLE_AVATARS.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                pair.forEach { spec ->
                    AvatarSelectionCard(
                        spec = spec,
                        selected = active.id == spec.id,
                        modifier = Modifier.weight(1f),
                        onClick = { onSelectAvatar(spec) }
                    )
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }

        Text(
            "Built-in offline avatars sync per Google account automatically. Existing profile data stays safe.",
            color = NexaMuted,
            fontSize = 10.sp,
            textAlign = TextAlign.Start
        )
    }
}

@Composable
private fun AvatarSelectionCard(
    spec: NexaAvatarSpec,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val accent = Color(spec.accentHex)
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.02f else 1f,
        animationSpec = tween(durationMillis = 180),
        label = "avatarCardScale"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) accent else Color.White.copy(alpha = 0.12f),
        animationSpec = tween(durationMillis = 200),
        label = "avatarCardBorder"
    )
    val bgAlpha = if (selected) 0.16f else 0.04f

    Row(
        modifier = modifier
            .scale(scale)
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (selected) accent.copy(alpha = bgAlpha) else Color.White.copy(alpha = bgAlpha)
            )
            .border(if (selected) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Box {
            NexaAvatarImage(
                avatarId = spec.id,
                size = 46.dp,
                ringWidth = if (selected) 2.dp else 1.dp,
                ringColor = if (selected) accent else Color.White.copy(alpha = 0.25f)
            )
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(17.dp)
                        .align(Alignment.BottomEnd)
                        .clip(CircleShape)
                        .background(Color(0xFF10B981))
                        .border(1.5.dp, Color(0xFF0A1020), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text("✓", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                spec.displayName.removePrefix("NEXA "),
                color = NexaText,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                spec.tagline,
                color = NexaMuted,
                fontSize = 9.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
