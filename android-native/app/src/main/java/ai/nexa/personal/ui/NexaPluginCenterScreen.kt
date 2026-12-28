package ai.nexa.personal.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import ai.nexa.personal.auth.NexaCloudAccountSync
import ai.nexa.personal.core.NexaCapabilityRegistry
import ai.nexa.personal.plugins.NexaPluginDefinition
import ai.nexa.personal.plugins.NexaPluginRegistry
import ai.nexa.personal.plugins.NexaPluginRunner
import ai.nexa.personal.plugins.NexaPluginRuntimeState
import ai.nexa.personal.plugins.NexaPluginStateStore
import ai.nexa.personal.plugins.NexaPluginStatus
import kotlinx.coroutines.launch

private val EmeraldActive = Color(0xFF10B981)
private val EmeraldLight = Color(0xFF34D399)
private val AmberPerm = Color(0xFFF59E0B)
private val RedError = Color(0xFFEF4444)
private val TealAccent = Color(0xFF22D3EE)
private val SlateNeutral = Color(0xFF94A3B8)
private val GlassSurface = Color(0xFF0E162B).copy(alpha = 0.78f)
private val GlassBorder = Color.White.copy(alpha = 0.11f)

private enum class PluginFilter(val label: String) {
    ALL("All"),
    ACTIVE("Active"),
    ADD("Add"),
    PERMISSION("Permissions"),
    ERROR("Errors"),
    UNSUPPORTED("N/A")
}

private fun pluginGlyph(id: String): String = when (id) {
    "voice" -> "🎙"
    "memory" -> "🧠"
    "live_info" -> "🌐"
    "app_control" -> "⌘"
    "alarm" -> "⏰"
    "reminder" -> "🔔"
    "file_photo" -> "📄"
    "study" -> "📚"
    "screen_camera" -> "👁"
    "briefing" -> "☀"
    "automation" -> "⚡"
    "mail_calendar" -> "✉"
    "offline" -> "✈"
    "expense" -> "₹"
    "learning" -> "🎓"
    "personality" -> "✦"
    "emergency" -> "🆘"
    "privacy" -> "🔒"
    "proactive" -> "💡"
    "multi_step" -> "⇢"
    "notifications" -> "▣"
    "voice_note" -> "♫"
    "smart_search" -> "🔎"
    "shopping" -> "🛒"
    "local_info" -> "📍"
    "health" -> "❤"
    "fun" -> "☺"
    "todo" -> "☑"
    "notes" -> "✎"
    "timer" -> "⏱"
    "weather" -> "☁"
    "news" -> "📰"
    "translate" -> "⇄"
    "calculator" -> "÷"
    "converter" -> "⇆"
    "currency" -> "💱"
    "maps" -> "🧭"
    "nearby" -> "◎"
    "music" -> "♪"
    "youtube" -> "▶"
    "camera" -> "📷"
    "gallery" -> "🖼"
    "torch" -> "🔦"
    "volume" -> "🔊"
    "settings" -> "⚙"
    "battery" -> "🔋"
    "contacts" -> "👤"
    "sms" -> "💬"
    "whatsapp" -> "✆"
    "clipboard" -> "📋"
    "qr" -> "▦"
    "password" -> "⚿"
    "recipe" -> "🍳"
    "story" -> "📖"
    "quiz" -> "?"
    "festival" -> "🎉"
    else -> "❖"
}

private fun statusPalette(status: NexaPluginStatus): Triple<Color, String, String> = when (status) {
    NexaPluginStatus.ACTIVE -> Triple(EmeraldActive, "● ACTIVE", "Operational")
    NexaPluginStatus.PERMISSION_REQUIRED -> Triple(AmberPerm, "● PERM", "Needs permission")
    NexaPluginStatus.ERROR -> Triple(RedError, "● ERROR", "Last run failed")
    NexaPluginStatus.ADD -> Triple(SlateNeutral, "○ ADD", "Not enabled")
    NexaPluginStatus.UNSUPPORTED -> Triple(Color(0xFF64748B), "✕ N/A", "Unavailable")
}

private sealed class PluginListItem(val key: String) {
    data class CategoryHeader(val name: String, val count: Int) : PluginListItem("hdr_$name")
    data class PluginRow(
        val def: NexaPluginDefinition,
        val runtime: NexaPluginRuntimeState?,
        val status: NexaPluginStatus
    ) : PluginListItem(def.id)
}

@Composable
internal fun NexaPluginCenterScreen(onBack: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var refreshTick by remember { mutableIntStateOf(0) }
    var activeTab by remember { mutableStateOf("plugins") }
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(PluginFilter.ALL) }
    var selectedPlugin by remember { mutableStateOf<NexaPluginDefinition?>(null) }
    var testInput by remember { mutableStateOf("") }
    var statusBanner by remember { mutableStateOf("") }
    var statusBannerOk by remember { mutableStateOf(true) }
    var runningPluginId by remember { mutableStateOf("") }
    var confirmPendingPlugin by remember { mutableStateOf<Pair<NexaPluginDefinition, String>?>(null) }

    // Recalculate dynamic plugin statuses whenever returning from Android Settings or resuming.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val syncUi by NexaCloudAccountSync.uiState.collectAsState()
    val runtimeStates = remember(refreshTick, syncUi.restoreRevision) { NexaPluginStateStore.loadAll() }
    val allEntries = remember(refreshTick, syncUi.restoreRevision) {
        NexaPluginRegistry.allPlugins.map { def ->
            val rt = runtimeStates[def.id]
            Triple(def, rt, NexaPluginRegistry.computeStatus(context, def, rt))
        }
    }

    val totalCount = allEntries.size
    val activeCount = allEntries.count { it.third == NexaPluginStatus.ACTIVE }
    val permCount = allEntries.count { it.third == NexaPluginStatus.PERMISSION_REQUIRED }
    val errCount = allEntries.count { it.third == NexaPluginStatus.ERROR }
    val implCount = NexaPluginRegistry.implementedCount()
    val unsupCount = allEntries.count { it.third == NexaPluginStatus.UNSUPPORTED }

    val listItems = remember(allEntries, searchQuery, activeFilter) {
        val filtered = allEntries.filter { (def, _, st) ->
            val qMatch = searchQuery.isBlank() ||
                def.name.contains(searchQuery, ignoreCase = true) ||
                def.id.contains(searchQuery, ignoreCase = true) ||
                def.description.contains(searchQuery, ignoreCase = true) ||
                def.functionName.contains(searchQuery, ignoreCase = true) ||
                def.providerMode.contains(searchQuery, ignoreCase = true) ||
                def.category.contains(searchQuery, ignoreCase = true)
            val fMatch = when (activeFilter) {
                PluginFilter.ALL -> true
                PluginFilter.ACTIVE -> st == NexaPluginStatus.ACTIVE
                PluginFilter.ADD -> st == NexaPluginStatus.ADD
                PluginFilter.PERMISSION -> st == NexaPluginStatus.PERMISSION_REQUIRED
                PluginFilter.ERROR -> st == NexaPluginStatus.ERROR
                PluginFilter.UNSUPPORTED -> st == NexaPluginStatus.UNSUPPORTED
            }
            qMatch && fMatch
        }
        if (searchQuery.isBlank() && activeFilter == PluginFilter.ALL) {
            buildList<PluginListItem> {
                filtered.groupBy { it.first.category }
                    .entries
                    .sortedBy { it.key }
                    .forEach { (cat, rows) ->
                        add(PluginListItem.CategoryHeader(cat, rows.size))
                        rows.forEach { (def, rt, st) -> add(PluginListItem.PluginRow(def, rt, st)) }
                    }
            }
        } else {
            filtered.map { (def, rt, st) -> PluginListItem.PluginRow(def, rt, st) }
        }
    }

    fun runPlugin(plugin: NexaPluginDefinition, input: String, confirmed: Boolean) {
        runningPluginId = plugin.id
        statusBannerOk = true
        statusBanner = "Running ${plugin.name}…"
        scope.launch {
            val res = NexaPluginRunner.executeAsync(context, plugin.id, input, confirmed = confirmed)
            NexaCloudAccountSync.markDirtyAndSaveVault(context)
            statusBannerOk = res.success
            statusBanner = if (res.success) {
                "${plugin.name}: ${res.message}"
            } else {
                "${plugin.name} (${res.errorCode}): ${res.message}"
            }
            runningPluginId = ""
            refreshTick++
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF040711), Color(0xFF0A1128), Color(0xFF060A16))
                )
            )
    ) {
        // Subtle ambient orb lighting behind top dashboard
        Box(
            Modifier
                .size(260.dp)
                .align(Alignment.TopEnd)
                .background(
                    Brush.radialGradient(
                        listOf(TealAccent.copy(alpha = 0.14f), Color.Transparent)
                    )
                )
        )
        Box(
            Modifier
                .size(240.dp)
                .align(Alignment.TopStart)
                .background(
                    Brush.radialGradient(
                        listOf(EmeraldActive.copy(alpha = 0.11f), Color.Transparent)
                    )
                )
        )

        Column(
            Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(10.dp))

            // Clean single-line Header (zero wrapping)
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassIconButton("‹", onBack)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "Plugin Control Center",
                        color = Color(0xFFF8FAFC),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "$implCount/$totalCount implemented · native Compose & free APIs",
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                GlassIconButton("×", onClose)
            }

            Spacer(Modifier.height(14.dp))

            // Polished 5-metric responsive summary bar (Emerald Green for Active!)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DashboardMetric("Total", "$totalCount", Color(0xFFE2E8F0), Modifier.weight(1f))
                DashboardMetric("Active", "$activeCount", EmeraldActive, Modifier.weight(1f))
                DashboardMetric("Perm", "$permCount", AmberPerm, Modifier.weight(1f))
                DashboardMetric("Errors", "$errCount", RedError, Modifier.weight(1f))
                DashboardMetric("Ready", "$implCount", TealAccent, Modifier.weight(1f))
            }

            Spacer(Modifier.height(12.dp))

            // Segmented glass tabs
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White.copy(alpha = 0.04f))
                    .border(1.dp, GlassBorder, RoundedCornerShape(14.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                SegmentTab("Plugins ($totalCount)", activeTab == "plugins", Modifier.weight(1f)) { activeTab = "plugins" }
                SegmentTab("Permissions", activeTab == "permissions", Modifier.weight(1f)) { activeTab = "permissions"; refreshTick++ }
            }

            AnimatedVisibility(visible = statusBanner.isNotBlank(), enter = fadeIn(), exit = fadeOut()) {
                val bColor = if (statusBannerOk) EmeraldActive else RedError
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(bColor.copy(alpha = 0.13f))
                        .border(1.dp, bColor.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (statusBannerOk) "●" else "▲",
                        color = bColor,
                        fontSize = 11.sp
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        statusBanner,
                        color = Color(0xFFF1F5F9),
                        fontSize = 11.sp,
                        modifier = Modifier.weight(1f),
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "×",
                        color = Color(0xFF94A3B8),
                        fontSize = 15.sp,
                        modifier = Modifier.clickable { statusBanner = "" }.padding(start = 6.dp)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            if (activeTab == "permissions") {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(key = "perm_header") {
                        Text(
                            "Permissions are requested only when needed. Special Android access opens system Settings.",
                            color = Color(0xFF94A3B8),
                            fontSize = 11.sp,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                    }
                    items(NexaCapabilityRegistry.inspectAll(context), key = { it.id.name }) { cap ->
                        val cColor = if (cap.granted) EmeraldActive else AmberPerm
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(GlassSurface)
                                .border(1.dp, cColor.copy(alpha = 0.32f), RoundedCornerShape(18.dp))
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(cColor)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(cap.title, color = Color(0xFFF8FAFC), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text(cap.description, color = Color(0xFF94A3B8), fontSize = 11.sp)
                                Text("Used by: ${cap.requiredFor}", color = TealAccent.copy(alpha = 0.85f), fontSize = 10.sp)
                            }
                            Spacer(Modifier.width(8.dp))
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(cColor.copy(alpha = 0.16f))
                                    .border(1.dp, cColor.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                    .clickable { NexaCapabilityRegistry.launchSettingsIntent(context, cap.id) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    if (cap.granted) "Granted" else "Grant →",
                                    color = if (cap.granted) EmeraldLight else Color(0xFFFCD34D),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            } else {
                // Single-line glass search field
                NexaField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = "Search 56 plugins…",
                    accent = TealAccent,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))

                // Non-clipping scrollable filter chips
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PluginFilter.entries.forEach { f ->
                        val chipCount = when (f) {
                            PluginFilter.ALL -> totalCount
                            PluginFilter.ACTIVE -> activeCount
                            PluginFilter.ADD -> allEntries.count { it.third == NexaPluginStatus.ADD }
                            PluginFilter.PERMISSION -> permCount
                            PluginFilter.ERROR -> errCount
                            PluginFilter.UNSUPPORTED -> unsupCount
                        }
                        FilterChipPill(
                            label = if (f == PluginFilter.ALL) "All ($chipCount)" else "${f.label} ($chipCount)",
                            selected = activeFilter == f,
                            accent = when (f) {
                                PluginFilter.ACTIVE -> EmeraldActive
                                PluginFilter.PERMISSION -> AmberPerm
                                PluginFilter.ERROR -> RedError
                                else -> TealAccent
                            }
                        ) { activeFilter = f }
                    }
                }
                Spacer(Modifier.height(10.dp))

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    // Confirmation banner for sensitive actions
                    confirmPendingPlugin?.let { (p, inp) ->
                        item(key = "confirm_gate") {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(AmberPerm.copy(alpha = 0.14f))
                                    .border(1.dp, AmberPerm.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
                                    .padding(14.dp)
                            ) {
                                Text("Confirm sensitive action: ${p.name}", color = Color(0xFFFDE68A), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Text("Input: ${inp.ifBlank { "(default)" }}", color = Color(0xFFFEF3C7), fontSize = 11.sp)
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    GlassActionPill("Confirm & Run", EmeraldActive, true) {
                                        confirmPendingPlugin = null
                                        runPlugin(p, inp, confirmed = true)
                                    }
                                    GlassActionPill("Cancel", SlateNeutral, false) { confirmPendingPlugin = null }
                                }
                            }
                        }
                    }

                    // Selected plugin interactive Details / Test panel
                    selectedPlugin?.let { sel ->
                        item(key = "selected_detail_${sel.id}") {
                            val selState = runtimeStates[sel.id]
                            val selStatus = NexaPluginRegistry.computeStatus(context, sel, selState)
                            val (sColor, sLabel, _) = statusPalette(selStatus)
                            val isBusy = runningPluginId == sel.id
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(Color(0xFF10203A), Color(0xFF0B1426))
                                        )
                                    )
                                    .border(1.dp, sColor.copy(alpha = 0.55f), RoundedCornerShape(20.dp))
                                    .padding(16.dp)
                            ) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(pluginGlyph(sel.id), fontSize = 20.sp)
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(sel.name, color = Color(0xFFF8FAFC), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                        Text("${sel.id} · ${sel.functionName}() · ${sel.providerMode}", color = TealAccent, fontSize = 10.sp)
                                    }
                                    Text(
                                        "Close",
                                        color = SlateNeutral,
                                        fontSize = 11.sp,
                                        modifier = Modifier.clickable { selectedPlugin = null }.padding(6.dp)
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(sel.description, color = Color(0xFFE2E8F0), fontSize = 12.sp)
                                Spacer(Modifier.height(4.dp))
                                Text("Input: ${sel.inputDescription}", color = SlateNeutral, fontSize = 11.sp)
                                Text("Permission: ${sel.permissionLabel} · $sLabel", color = sColor, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                                if (sel.requiresConfirmation) {
                                    Text("⚠ Requires explicit confirmation before executing.", color = Color(0xFFFDE68A), fontSize = 10.sp)
                                }
                                Spacer(Modifier.height(10.dp))
                                NexaField(
                                    value = testInput,
                                    onValueChange = { testInput = it },
                                    placeholder = "Test input…",
                                    accent = TealAccent,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    GlassActionPill(if (isBusy) "Running…" else "Run Test", EmeraldActive, true) {
                                        if (isBusy) return@GlassActionPill
                                        if (sel.requiresConfirmation) {
                                            confirmPendingPlugin = sel to testInput
                                        } else {
                                            runPlugin(sel, testInput, confirmed = false)
                                        }
                                    }
                                    if (sel.requiredCapabilities.isNotEmpty()) {
                                        GlassActionPill("Permissions", AmberPerm, false) {
                                            NexaCapabilityRegistry.launchSettingsIntent(context, sel.requiredCapabilities.first())
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (listItems.isEmpty()) {
                        item(key = "empty_filter") {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(GlassSurface)
                                    .border(1.dp, GlassBorder, RoundedCornerShape(20.dp))
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text("No plugins match this filter", color = Color(0xFFE2E8F0), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(4.dp))
                                Text("Try clearing the search query or selecting All.", color = SlateNeutral, fontSize = 11.sp)
                            }
                        }
                    }

                    items(listItems, key = { it.key }) { item ->
                        when (item) {
                            is PluginListItem.CategoryHeader -> {
                                Row(
                                    Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp, start = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        item.name.uppercase(),
                                        color = TealAccent.copy(alpha = 0.85f),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 1.6.sp
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("${item.count}", color = Color(0xFF64748B), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            is PluginListItem.PluginRow -> {
                                val def = item.def
                                val rt = item.runtime
                                val status = item.status
                                val (badgeColor, badgeText, _) = statusPalette(status)
                                val borderColor by animateColorAsState(
                                    targetValue = when (status) {
                                        NexaPluginStatus.ACTIVE -> EmeraldActive.copy(alpha = 0.55f)
                                        NexaPluginStatus.PERMISSION_REQUIRED -> AmberPerm.copy(alpha = 0.45f)
                                        NexaPluginStatus.ERROR -> RedError.copy(alpha = 0.5f)
                                        else -> GlassBorder
                                    },
                                    animationSpec = tween(220),
                                    label = "pluginCardBorder"
                                )
                                val isEnabled = rt?.enabled == true
                                val isBusy = runningPluginId == def.id

                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(20.dp))
                                        .background(
                                            Brush.verticalGradient(
                                                if (status == NexaPluginStatus.ACTIVE) {
                                                    listOf(EmeraldActive.copy(alpha = 0.09f), GlassSurface)
                                                } else {
                                                    listOf(GlassSurface, Color(0xFF0A1022).copy(alpha = 0.9f))
                                                }
                                            )
                                        )
                                        .border(1.dp, borderColor, RoundedCornerShape(20.dp))
                                        .padding(14.dp)
                                ) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        // Icon badge
                                        Box(
                                            Modifier
                                                .size(42.dp)
                                                .clip(RoundedCornerShape(13.dp))
                                                .background(
                                                    if (status == NexaPluginStatus.ACTIVE) EmeraldActive.copy(alpha = 0.16f)
                                                    else Color.White.copy(alpha = 0.06f)
                                                )
                                                .border(
                                                    1.dp,
                                                    if (status == NexaPluginStatus.ACTIVE) EmeraldActive.copy(alpha = 0.45f)
                                                    else Color.White.copy(alpha = 0.10f),
                                                    RoundedCornerShape(13.dp)
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(pluginGlyph(def.id), fontSize = 18.sp)
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                def.name,
                                                color = Color(0xFFF8FAFC),
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                "${def.id} · ${def.providerMode}",
                                                color = TealAccent.copy(alpha = 0.8f),
                                                fontSize = 10.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        // Real-time status badge (EMERALD GREEN when truly ACTIVE!)
                                        Box(
                                            Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(badgeColor.copy(alpha = 0.16f))
                                                .border(1.dp, badgeColor.copy(alpha = 0.48f), RoundedCornerShape(999.dp))
                                                .padding(horizontal = 9.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                if (isBusy) "… RUN" else badgeText,
                                                color = if (status == NexaPluginStatus.ACTIVE) EmeraldLight else badgeColor,
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1
                                            )
                                        }
                                    }

                                    Spacer(Modifier.height(8.dp))
                                    Text(def.description, color = Color(0xFFCBD5E1), fontSize = 12.sp, lineHeight = 16.sp)
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "Perm: ${def.permissionLabel}",
                                        color = Color(0xFF64748B),
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )

                                    if (!rt?.lastError.isNullOrBlank()) {
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            "Error (${rt?.lastError}): ${rt?.lastResultSummary}",
                                            color = Color(0xFFFCA5A5),
                                            fontSize = 10.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(RedError.copy(alpha = 0.10f))
                                                .padding(horizontal = 8.dp, vertical = 5.dp)
                                        )
                                    } else if (!rt?.lastResultSummary.isNullOrBlank()) {
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            "Last: ${rt?.lastResultSummary}",
                                            color = Color(0xFFA7F3D0).copy(alpha = 0.9f),
                                            fontSize = 10.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(EmeraldActive.copy(alpha = 0.08f))
                                                .padding(horizontal = 8.dp, vertical = 5.dp)
                                        )
                                    }

                                    Spacer(Modifier.height(10.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        GlassActionPill(
                                            label = if (isEnabled) "Enabled" else "＋ Add",
                                            accent = if (isEnabled) EmeraldActive else TealAccent,
                                            filled = isEnabled
                                        ) {
                                            NexaPluginStateStore.setEnabled(def.id, !isEnabled)
                                            NexaCloudAccountSync.markDirtyAndSaveVault(context, ai.nexa.personal.auth.SyncCategory.PLUGINS)
                                            statusBannerOk = true
                                            statusBanner = "${def.name} ${if (!isEnabled) "enabled" else "disabled"}."
                                            refreshTick++
                                        }
                                        GlassActionPill("Details / Test", SlateNeutral, false) {
                                            selectedPlugin = def
                                            testInput = def.defaultTestInput
                                        }
                                        if (status == NexaPluginStatus.PERMISSION_REQUIRED && def.requiredCapabilities.isNotEmpty()) {
                                            GlassActionPill("Grant →", AmberPerm, false) {
                                                NexaCapabilityRegistry.launchSettingsIntent(context, def.requiredCapabilities.first())
                                            }
                                        }
                                    }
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
private fun GlassIconButton(glyph: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(glyph, color = Color(0xFFF1F5F9), fontSize = 18.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun DashboardMetric(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(GlassSurface)
            .border(1.dp, color.copy(alpha = 0.30f), RoundedCornerShape(14.dp))
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, color = color, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(label, color = Color(0xFF94A3B8), fontSize = 9.sp, maxLines = 1)
    }
}

@Composable
private fun SegmentTab(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(11.dp))
            .background(
                if (selected) Brush.horizontalGradient(listOf(TealAccent.copy(alpha = 0.24f), EmeraldActive.copy(alpha = 0.22f)))
                else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
            )
            .border(1.dp, if (selected) TealAccent.copy(alpha = 0.55f) else Color.Transparent, RoundedCornerShape(11.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (selected) Color(0xFFF8FAFC) else Color(0xFF94A3B8),
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

@Composable
private fun FilterChipPill(label: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) accent.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.05f))
            .border(1.dp, if (selected) accent.copy(alpha = 0.65f) else GlassBorder, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (selected) Color(0xFFF8FAFC) else Color(0xFF94A3B8),
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

@Composable
private fun GlassActionPill(label: String, accent: Color, filled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (filled) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f))
            .border(1.dp, if (filled) accent.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (filled) Color(0xFFECFEFF) else Color(0xFFE2E8F0),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}
