package ai.nexa.personal.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import ai.nexa.personal.core.NexaCapabilityRegistry
import ai.nexa.personal.plugins.NexaPluginDefinition
import ai.nexa.personal.plugins.NexaPluginRegistry
import ai.nexa.personal.plugins.NexaPluginRunner
import ai.nexa.personal.plugins.NexaPluginStateStore
import ai.nexa.personal.plugins.NexaPluginStatus
import kotlinx.coroutines.launch

private enum class PluginFilter(val label: String) {
    ALL("All (56)"),
    ACTIVE("Active"),
    ADD("Add"),
    PERMISSION("Need Perm"),
    ERROR("Errors"),
    UNSUPPORTED("Unsupported")
}

@Composable
internal fun NexaPluginCenterScreen(onBack: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val accent = LocalNexaAccent.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var refreshTick by remember { mutableIntStateOf(0) }
    var activeTab by remember { mutableStateOf("plugins") }
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(PluginFilter.ALL) }
    var selectedPlugin by remember { mutableStateOf<NexaPluginDefinition?>(null) }
    var testInput by remember { mutableStateOf("") }
    var statusBanner by remember { mutableStateOf("") }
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

    val runtimeStates = remember(refreshTick) { NexaPluginStateStore.loadAll() }
    val allEntries = remember(refreshTick) {
        NexaPluginRegistry.allPlugins.map { def ->
            val rt = runtimeStates[def.id]
            Triple(def, rt, NexaPluginRegistry.computeStatus(context, def, rt))
        }
    }
    val activeCount = allEntries.count { it.third == NexaPluginStatus.ACTIVE }
    val permCount = allEntries.count { it.third == NexaPluginStatus.PERMISSION_REQUIRED }
    val errCount = allEntries.count { it.third == NexaPluginStatus.ERROR }
    val implCount = NexaPluginRegistry.implementedCount()
    val unsupCount = allEntries.count { it.third == NexaPluginStatus.UNSUPPORTED }

    val filtered = allEntries.filter { (def, _, st) ->
        val qMatch = searchQuery.isBlank() ||
            def.name.contains(searchQuery, ignoreCase = true) ||
            def.id.contains(searchQuery, ignoreCase = true) ||
            def.description.contains(searchQuery, ignoreCase = true) ||
            def.functionName.contains(searchQuery, ignoreCase = true) ||
            def.providerMode.contains(searchQuery, ignoreCase = true)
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

    fun runPlugin(plugin: NexaPluginDefinition, input: String, confirmed: Boolean) {
        runningPluginId = plugin.id
        statusBanner = "[${plugin.name}] Running…"
        scope.launch {
            val res = NexaPluginRunner.executeAsync(context, plugin.id, input, confirmed = confirmed)
            statusBanner = if (res.success) {
                "[${plugin.name}] OK: ${res.message}"
            } else {
                "[${plugin.name}] ERROR (${res.errorCode}): ${res.message}"
            }
            runningPluginId = ""
            refreshTick++
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF070713), Color(0xFF15102A), Color(0xFF090B1A))
                )
            )
            .systemBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .verticalScroll(rememberScrollState())
    ) {
        // Header
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Choice("← Back", false, onBack)
            Spacer(Modifier.weight(1f))
            Text("Plugin Control Center", color = NexaText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Choice("×", false, onClose)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "$implCount/${allEntries.size} implemented · native Kotlin/Compose + free HTTPS APIs (zero WebView, zero fake success)",
            color = NexaMuted,
            fontSize = 11.sp
        )

        Spacer(Modifier.height(10.dp))

        // Dynamic Summary Strip (accurate real-time state, never misleading green badges)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SummaryMetric("Active", "$activeCount", Color(0xFF38BDF8), Modifier.weight(1f))
            SummaryMetric("Need Perm", "$permCount", Color(0xFFF59E0B), Modifier.weight(1f))
            SummaryMetric("Errors", "$errCount", NexaRed, Modifier.weight(1f))
            SummaryMetric("Impl", "$implCount/56", accent, Modifier.weight(1f))
        }

        Spacer(Modifier.height(10.dp))

        // Tabs: Plugins vs Central Permissions
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TabPill("Plugins (${allEntries.size})", activeTab == "plugins", Modifier.weight(1f)) { activeTab = "plugins" }
            TabPill("Permissions", activeTab == "permissions", Modifier.weight(1f)) { activeTab = "permissions"; refreshTick++ }
        }

        if (statusBanner.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.14f))
                    .border(1.dp, accent.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                    .padding(10.dp)
            ) {
                Text(statusBanner, color = Color(0xFFF8FAFC), fontSize = 12.sp)
            }
        }

        Spacer(Modifier.height(10.dp))

        if (activeTab == "permissions") {
            Text(
                "Permissions are requested only when required. Special Android access must be granted in system Settings.",
                color = NexaMuted, fontSize = 11.sp, modifier = Modifier.padding(bottom = 8.dp)
            )
            NexaCapabilityRegistry.inspectAll(context).forEach { cap ->
                val capColor = if (cap.granted) Color(0xFF38BDF8) else Color(0xFFF59E0B)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .border(1.dp, Color.White.copy(alpha = 0.13f), RoundedCornerShape(16.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(cap.title, color = NexaText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(cap.description, color = NexaMuted, fontSize = 11.sp)
                        Text("Used by: ${cap.requiredFor}", color = accent, fontSize = 10.sp)
                    }
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(capColor.copy(alpha = 0.18f))
                            .clickable { NexaCapabilityRegistry.launchSettingsIntent(context, cap.id) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(if (cap.granted) "Granted" else "Open Settings", color = capColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else {
            NexaField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = "Search 56 plugins by name, ID, provider, or function…",
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PluginFilter.entries.forEach { f ->
                    val label = if (f == PluginFilter.UNSUPPORTED && unsupCount > 0) "Unsupported ($unsupCount)" else f.label
                    TabPill(label, activeFilter == f) { activeFilter = f }
                }
            }
            Spacer(Modifier.height(10.dp))

            // Quick test/detail panel for selected plugin
            selectedPlugin?.let { sel ->
                val selState = runtimeStates[sel.id]
                val selStatus = NexaPluginRegistry.computeStatus(context, sel, selState)
                val isBusy = runningPluginId == sel.id
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Brush.verticalGradient(listOf(accent.copy(alpha = 0.16f), Color(0xFF8B5CF6).copy(alpha = 0.12f))))
                        .border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                        .padding(14.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("${sel.name} (${sel.id})", color = NexaText, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text("Close", color = NexaMuted, fontSize = 11.sp, modifier = Modifier.clickable { selectedPlugin = null }.padding(4.dp))
                    }
                    Text(sel.description, color = Color(0xFFE2E8F0), fontSize = 12.sp)
                    Text("Function: ${sel.functionName}() · Provider: ${sel.providerMode}", color = accent, fontSize = 11.sp)
                    Text("Input: ${sel.inputDescription}", color = NexaMuted, fontSize = 11.sp)
                    Text("Permission: ${sel.permissionLabel} · Status: ${selStatus.label}", color = Color(0xFFCBD5E1), fontSize = 11.sp)
                    if (sel.requiresConfirmation) {
                        Text("⚠ Sensitive action — explicit confirmation required before execution.", color = Color(0xFFFDE68A), fontSize = 10.sp)
                    }
                    if (!sel.implemented || selStatus == NexaPluginStatus.UNSUPPORTED) {
                        Spacer(Modifier.height(6.dp))
                        Text(sel.unavailableReason.ifBlank { "Not supported on this device hardware." }, color = Color(0xFFFCA5A5), fontSize = 11.sp)
                    } else {
                        Spacer(Modifier.height(8.dp))
                        NexaField(
                            value = testInput,
                            onValueChange = { testInput = it },
                            placeholder = "Input (${sel.inputDescription})",
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Choice(if (isBusy) "Running…" else "Run Test", !isBusy) {
                                if (isBusy) return@Choice
                                if (sel.requiresConfirmation) {
                                    confirmPendingPlugin = sel to testInput
                                } else {
                                    runPlugin(sel, testInput, confirmed = false)
                                }
                            }
                            if (sel.requiredCapabilities.isNotEmpty()) {
                                Choice("Permission Settings", false) {
                                    NexaCapabilityRegistry.launchSettingsIntent(context, sel.requiredCapabilities.first())
                                }
                            }
                        }
                    }
                }
            }

            // Explicit confirmation gate for sensitive actions
            confirmPendingPlugin?.let { (p, inp) ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFFF59E0B).copy(alpha = 0.16f))
                        .border(1.dp, Color(0xFFF59E0B).copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                        .padding(12.dp)
                ) {
                    Text("Confirm sensitive action: ${p.name}", color = Color(0xFFFDE68A), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text("Input: ${inp.ifBlank { "(default)" }}", color = Color(0xFFFef3C7), fontSize = 11.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Choice("Confirm & Run", true) {
                            confirmPendingPlugin = null
                            runPlugin(p, inp, confirmed = true)
                        }
                        Choice("Cancel", false) { confirmPendingPlugin = null }
                    }
                }
            }

            filtered.forEach { (def, rt, status) ->
                val badgeColor = when (status) {
                    NexaPluginStatus.ACTIVE -> Color(0xFF38BDF8)
                    NexaPluginStatus.ADD -> accent
                    NexaPluginStatus.PERMISSION_REQUIRED -> Color(0xFFF59E0B)
                    NexaPluginStatus.UNSUPPORTED -> Color(0xFF94A3B8)
                    NexaPluginStatus.ERROR -> NexaRed
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White.copy(alpha = 0.055f))
                        .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
                        .padding(12.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(def.name, color = NexaText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Text("${def.id} · ${def.providerMode}", color = accent, fontSize = 10.sp)
                        }
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(badgeColor.copy(alpha = 0.18f))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(status.label, color = badgeColor, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(def.description, color = Color(0xFFCBD5E1), fontSize = 11.sp)
                    Text("Input: ${def.inputDescription} · Perm: ${def.permissionLabel}", color = NexaMuted, fontSize = 10.sp)
                    if (!rt?.lastError.isNullOrBlank()) {
                        Text("Last error (${rt?.lastError}): ${rt?.lastResultSummary}", color = Color(0xFFFCA5A5), fontSize = 10.sp)
                    } else if (!rt?.lastResultSummary.isNullOrBlank()) {
                        Text("Last: ${rt?.lastResultSummary}", color = Color(0xFF94A3B8), fontSize = 10.sp)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (status == NexaPluginStatus.UNSUPPORTED) {
                            Text(
                                def.unavailableReason.ifBlank { "Hardware feature not available on this device." },
                                color = Color(0xFF94A3B8), fontSize = 10.sp
                            )
                        } else {
                            val isEnabled = rt?.enabled == true
                            Text(
                                if (isEnabled) "Enabled (Disable)" else "＋ Add",
                                color = if (isEnabled) Color(0xFF38BDF8) else accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background((if (isEnabled) Color(0xFF38BDF8) else accent).copy(alpha = 0.14f))
                                    .clickable {
                                        NexaPluginStateStore.setEnabled(def.id, !isEnabled)
                                        statusBanner = "${def.name} ${if (!isEnabled) "enabled" else "disabled"}."
                                        refreshTick++
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                            Text(
                                "Details / Test",
                                color = NexaText,
                                fontSize = 11.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .clickable {
                                        selectedPlugin = def
                                        testInput = def.defaultTestInput
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                            if (status == NexaPluginStatus.PERMISSION_REQUIRED && def.requiredCapabilities.isNotEmpty()) {
                                Text(
                                    "Grant Perm →",
                                    color = Color(0xFFF59E0B),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clickable {
                                        NexaCapabilityRegistry.launchSettingsIntent(context, def.requiredCapabilities.first())
                                    }.padding(4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SummaryMetric(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.055f))
            .border(1.dp, color.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, color = color, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text(label, color = NexaMuted, fontSize = 9.sp)
    }
}

@Composable
private fun TabPill(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val accent = LocalNexaAccent.current
    Box(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) accent.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.06f))
            .border(1.dp, if (selected) accent else Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (selected) Color(0xFFF8FAFC) else NexaMuted, fontSize = 11.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
    }
}
