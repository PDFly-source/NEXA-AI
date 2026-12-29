package ai.nexa.personal.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.nexa.personal.auth.CategoryStatus
import ai.nexa.personal.auth.NexaAuthManager
import ai.nexa.personal.auth.NexaCloudAccountSync
import ai.nexa.personal.auth.NexaCloudCrypto
import ai.nexa.personal.auth.RecoveryBundle
import ai.nexa.personal.auth.SyncCategory
import ai.nexa.personal.auth.SyncResult
import ai.nexa.personal.core.NexaPrefs
import kotlinx.coroutines.launch
import org.json.JSONArray

/**
 * Glassmorphism Account Sync & Automatic Recovery panel backed strictly by Cloudflare Worker + D1.
 *
 * - Zero mandatory manual passphrase for normal backup & restore: uses per-account random
 *   256-bit DEK envelope encryption (`AES-256-GCM-ENV-V2`, AAD-bound to verified JWT `sub`).
 * - Honest security disclosure: encryption at rest in D1 (ciphertext only), NOT end-to-end
 *   encryption against the Cloudflare Worker operator.
 * - Legacy passphrase-encrypted records (`AES-256-GCM`) remain preserved and can be unlocked
 *   and migrated seamlessly to automatic recovery without data loss.
 */
@Composable
internal fun NexaAccountSyncPanel() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val accent = LocalNexaAccent.current
    val auth by NexaAuthManager.authState.collectAsState()
    val syncUi by NexaCloudAccountSync.uiState.collectAsState()

    var avatarId by remember(syncUi.restoreRevision, syncUi.lastUploadedAtMs) { mutableStateOf(NexaPrefs.activeAvatarId) }
    var avatarSha by remember(syncUi.restoreRevision, syncUi.lastUploadedAtMs) { mutableStateOf(NexaPrefs.activeAvatarSha256) }
    var recoveryConfigured by remember(syncUi.restoreRevision, syncUi.lastUploadedAtMs) { mutableStateOf(NexaPrefs.recoveryVerifierB64.isNotBlank()) }
    var recoveryUnlocked by remember(syncUi.restoreRevision, syncUi.lastUploadedAtMs) { mutableStateOf(NexaCloudAccountSync.isRecoveryUnlocked()) }
    var apiKeysMeta by remember(syncUi.restoreRevision, syncUi.lastUploadedAtMs) { mutableStateOf(NexaPrefs.cloudApiKeysMetaJson) }
    var showLegacySection by remember { mutableStateOf(false) }
    var passphraseInput by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf("") }
    var showExportPreview by remember { mutableStateOf("") }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        NexaCloudAccountSync.refreshUiStateFromPrefs()
    }

    fun refreshLocalSnapshot() {
        NexaCloudAccountSync.refreshUiStateFromPrefs()
        avatarId = NexaPrefs.activeAvatarId
        avatarSha = NexaPrefs.activeAvatarSha256
        recoveryConfigured = NexaPrefs.recoveryVerifierB64.isNotBlank()
        recoveryUnlocked = NexaCloudAccountSync.isRecoveryUnlocked()
        apiKeysMeta = NexaPrefs.cloudApiKeysMetaJson
    }

    val busy = syncUi.isSyncing || syncUi.isRestoring
    val statusText = syncUi.overallStatus.ifBlank { "Local only" }
    val statusColor = when (statusText) {
        "Saved in Cloudflare", "Restored successfully" -> Color(0xFF34D399)
        "Sync failed", "Restore failed" -> Color(0xFFF87171)
        "Partially saved", "Conflict detected", "Corrupted ciphertext detected" -> Color(0xFFFB923C)
        "Legacy recovery required", "Recovery passphrase required", "Sync queued", "Restore pending" -> Color(0xFFFBBF24)
        "Syncing", "Restoring your account securely…" -> Color(0xFF38BDF8)
        else -> Color(0xFF93C5FD)
    }

    val autoRecoveryEnabled = syncUi.automaticRecoveryEnabled
    val autoBadgeColor = if (autoRecoveryEnabled) Color(0xFF34D399) else Color(0xFFFBBF24)
    val autoBadgeText = if (autoRecoveryEnabled) "Automatic Secure Recovery: Enabled" else "Automatic Secure Recovery: Pending"

    val maskedKeys = remember(apiKeysMeta) {
        runCatching {
            val arr = JSONArray(apiKeysMeta)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val mode = if (o.optString("algo") == NexaCloudCrypto.ALGO_ENVELOPE_V2) "Auto" else "Legacy"
                    add("${o.optString("provider").uppercase()} · ${o.optString("maskedHint", "••••")} · ${o.optString("selectedModel")} ($mode)")
                }
            }
        }.getOrDefault(emptyList())
    }

    val memoriesStatus = syncUi.categories[SyncCategory.MEMORIES] ?: CategoryStatus.LOCAL_ONLY
    val apiKeysStatus = syncUi.categories[SyncCategory.API_KEYS] ?: CategoryStatus.LOCAL_ONLY

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(Modifier.weight(1f)) {
                Text("CLOUDFLARE ACCOUNT SYNC", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                Text(
                    if (auth.isSignedIn) auth.email.ifBlank { auth.displayName.ifBlank { "Signed in" } } else "Not signed in",
                    color = NexaText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(statusColor.copy(alpha = 0.18f))
                    .border(1.dp, statusColor.copy(alpha = 0.5f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(statusText, color = statusColor, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // Honest Automatic Secure Recovery status pill (zero manual passphrase needed when enabled)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(autoBadgeColor.copy(alpha = 0.12f))
                .border(1.dp, autoBadgeColor.copy(alpha = 0.42f), RoundedCornerShape(14.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(autoBadgeText, color = autoBadgeColor, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text(
                if (autoRecoveryEnabled) {
                    "Memories and API keys sync and restore automatically on Google sign-in — no manual passphrase required."
                } else {
                    "Automatic recovery key is not active yet (pending Worker key setup or sign-in). Local data remains safe."
                },
                color = NexaText,
                fontSize = 10.sp
            )
            Text(
                "Security: AES-256-GCM encryption at rest with a per-account random DEK in Cloudflare D1 (ciphertext only). Not end-to-end encrypted against the Worker operator.",
                color = NexaMuted,
                fontSize = 9.sp
            )
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SyncMetricChip("Version", "v${syncUi.syncVersion}", Modifier.weight(1f))
            SyncMetricChip("Pending", "${syncUi.pendingChanges}", Modifier.weight(1f))
            SyncMetricChip(
                "Last Sync",
                if (syncUi.lastUploadedAtMs > 0L) NexaAuthManager.formatSyncTime(syncUi.lastUploadedAtMs) else "Never",
                Modifier.weight(1f)
            )
        }

        // Dedicated Memories & API Keys recovery highlights
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CategoryHighlightCard("Memories", memoriesStatus, Modifier.weight(1f))
            CategoryHighlightCard("API Keys", apiKeysStatus, Modifier.weight(1f))
        }

        // Category-by-category truthful breakdown
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color.Black.copy(alpha = 0.25f))
                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text("CATEGORY STATUS", color = NexaMuted, fontSize = 9.sp, letterSpacing = 1.sp)
            SyncCategory.entries.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { cat ->
                        val st = syncUi.categories[cat] ?: CategoryStatus.LOCAL_ONLY
                        val badgeColor = when (st) {
                            CategoryStatus.SYNCED, CategoryStatus.RESTORED -> Color(0xFF34D399)
                            CategoryStatus.LOCKED, CategoryStatus.PENDING -> Color(0xFFFBBF24)
                            CategoryStatus.FAILED -> Color(0xFFF87171)
                            CategoryStatus.LOCAL_ONLY -> NexaMuted
                        }
                        Row(
                            Modifier.weight(1f),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(cat.label, color = NexaText, fontSize = 10.sp, maxLines = 1)
                            Text(st.badge, color = badgeColor, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }

        if (syncUi.lastRestoredAtMs > 0L) {
            Text(
                "Last verified restore: ${NexaAuthManager.formatSyncTime(syncUi.lastRestoredAtMs)} · Automatic background sync via Cloudflare D1.",
                color = NexaMuted,
                fontSize = 10.sp
            )
        }

        val currentAvatarSpec = ai.nexa.personal.core.NexaAvatarCatalog.resolveOrDefault(syncUi.selectedAvatarId)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            NexaAvatarImage(
                avatarId = currentAvatarSpec.id,
                size = 38.dp,
                ringWidth = 1.6.dp,
                glassPresetId = syncUi.avatarGlassPreset
            )
            Column(Modifier.weight(1f)) {
                Text(
                    "Avatar: ${currentAvatarSpec.displayName} (#${currentAvatarSpec.number.toString().padStart(2, '0')})",
                    color = NexaText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    "Status: ${syncUi.avatarSyncState.ifBlank { "Saved locally" }} · 34-character 3D Studio (ID-only sync)",
                    color = NexaMuted,
                    fontSize = 10.sp
                )
            }
        }

        if (maskedKeys.isNotEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = 0.04f))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text("ENCRYPTED API KEY METADATA (MASKED)", color = NexaMuted, fontSize = 9.sp, letterSpacing = 1.sp)
                maskedKeys.forEach { Text(it, color = NexaText, fontSize = 11.sp) }
            }
        }

        // Legacy passphrase backup: shown automatically ONLY when legacy ciphertext needs migration,
        // otherwise collapsed as an optional utility so normal users never see a mandatory prompt.
        val legacyAlert = syncUi.legacyMigrationPending
        if (legacyAlert || recoveryConfigured || showLegacySection) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (legacyAlert) Color(0xFFFBBF24).copy(alpha = 0.12f) else Color.White.copy(alpha = 0.04f))
                    .border(
                        1.dp,
                        if (legacyAlert) Color(0xFFFBBF24).copy(alpha = 0.45f) else accent.copy(alpha = 0.22f),
                        RoundedCornerShape(14.dp)
                    )
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showLegacySection = !showLegacySection },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (legacyAlert) "Legacy passphrase backup detected — unlock to migrate"
                        else "Legacy passphrase backup (optional)",
                        color = if (legacyAlert) Color(0xFFFDE68A) else NexaText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        if (legacyAlert || showLegacySection) "Hide" else "Show",
                        color = accent,
                        fontSize = 10.sp
                    )
                }
                if (legacyAlert || showLegacySection) {
                    Text(
                        when {
                            legacyAlert -> "Older records encrypted with a manual passphrase are preserved safely. Enter your old passphrase once to verify and migrate them into Automatic Secure Recovery."
                            recoveryUnlocked -> "Legacy passphrase unlocked for this session."
                            recoveryConfigured -> "A legacy passphrase verifier exists on this account. Only needed if restoring older pre-v2 ciphertext."
                            else -> "Optional: automatic recovery handles new backups without a passphrase."
                        },
                        color = NexaMuted,
                        fontSize = 10.sp
                    )
                    NexaField(
                        value = passphraseInput,
                        onValueChange = { passphraseInput = it },
                        placeholder = if (recoveryConfigured) "Enter legacy passphrase to unlock & migrate" else "Optional legacy passphrase (min 6 chars)",
                        accent = accent,
                        visual = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!recoveryConfigured) {
                            Choice("Save Optional", passphraseInput.length >= 6 && !busy) {
                                if (passphraseInput.length < 6) {
                                    feedback = "Passphrase must be at least 6 characters."
                                    return@Choice
                                }
                                val entered = passphraseInput
                                scope.launch {
                                    val res = NexaCloudAccountSync.setupRecoveryPassphrase(entered, context)
                                    feedback = res.getOrElse { it.localizedMessage ?: "Failed to save legacy passphrase." }
                                    if (res.isSuccess) passphraseInput = ""
                                    refreshLocalSnapshot()
                                }
                            }
                        } else {
                            Choice(if (recoveryUnlocked) "Re-run Migration" else "Unlock & Migrate", !busy) {
                                val entered = passphraseInput
                                if (entered.length < 6) {
                                    feedback = "Enter your legacy recovery passphrase (min 6 chars)."
                                    return@Choice
                                }
                                val bundle = RecoveryBundle(
                                    saltB64 = NexaPrefs.recoverySaltB64,
                                    verifierB64 = NexaPrefs.recoveryVerifierB64,
                                    ivB64 = NexaPrefs.recoveryIvB64,
                                    kdfIterations = NexaCloudCrypto.DEFAULT_ITERATIONS
                                )
                                if (NexaCloudCrypto.verifyRecoveryPassphrase(entered, bundle)) {
                                    NexaCloudAccountSync.unlockRecoveryInMemory(entered)
                                    passphraseInput = ""
                                    feedback = "Legacy passphrase verified — decrypting & migrating to automatic recovery…"
                                    scope.launch {
                                        val res = NexaCloudAccountSync.restoreFromCloud(context, forceOnSignIn = true, passphraseOverride = entered)
                                        feedback = when (res) {
                                            is SyncResult.Success -> res.message
                                            is SyncResult.OfflineOrDisabled -> res.message
                                            is SyncResult.Error -> res.message
                                        }
                                        refreshLocalSnapshot()
                                    }
                                } else {
                                    feedback = "Incorrect legacy passphrase. Existing ciphertext preserved untouched."
                                }
                                refreshLocalSnapshot()
                            }
                            if (recoveryUnlocked) {
                                Choice("Lock", false) {
                                    NexaCloudAccountSync.lockRecoveryInMemory()
                                    feedback = "Legacy passphrase cleared from memory."
                                    refreshLocalSnapshot()
                                }
                            }
                        }
                    }
                }
            }
        }

        // Manual override controls (automatic sync & restore already run continuously)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionPill(if (syncUi.isSyncing) "Syncing…" else "Sync Now", accent, true, Modifier.weight(1f), !busy) {
                feedback = "Syncing all categories to Cloudflare D1…"
                scope.launch {
                    val res = NexaCloudAccountSync.syncNow(context)
                    feedback = when (res) {
                        is SyncResult.Success -> res.message
                        is SyncResult.OfflineOrDisabled -> res.message
                        is SyncResult.Error -> "Sync failed: ${res.message}"
                    }
                    refreshLocalSnapshot()
                }
            }
            ActionPill(if (syncUi.isRestoring) "Restoring…" else "Re-check Backup", accent, false, Modifier.weight(1f), !busy) {
                feedback = "Verifying & restoring account from Cloudflare D1…"
                scope.launch {
                    val res = NexaCloudAccountSync.restoreFromCloud(context, forceOnSignIn = true)
                    feedback = when (res) {
                        is SyncResult.Success -> res.message
                        is SyncResult.OfflineOrDisabled -> res.message
                        is SyncResult.Error -> "Restore failed: ${res.message}"
                    }
                    refreshLocalSnapshot()
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionPill("Export Data", accent, false, Modifier.weight(1f), !busy) {
                scope.launch {
                    val res = NexaCloudAccountSync.exportAccountData()
                    res.onSuccess { json ->
                        showExportPreview = json.take(1600)
                        feedback = "Exported account JSON snapshot (${json.length} chars)."
                    }.onFailure { err ->
                        feedback = err.localizedMessage ?: "Export failed."
                    }
                }
            }
            ActionPill("Delete Cloud Data", NexaRed, false, Modifier.weight(1f), !busy) {
                showDeleteConfirm = true
            }
        }

        if (showDeleteConfirm) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(NexaRed.copy(alpha = 0.12f))
                    .border(1.dp, NexaRed.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("Confirm permanent deletion of all Cloudflare D1 data for this account?", color = NexaText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Choice("Delete Permanently", true) {
                        showDeleteConfirm = false
                        val uid = NexaAuthManager.currentUser(context)?.uid.orEmpty()
                        scope.launch {
                            val res = NexaCloudAccountSync.deleteUserCloudData(context, uid)
                            feedback = if (res.isSuccess) {
                                NexaCloudAccountSync.clearAccountLocalState(context)
                                "Cloudflare D1 account data deleted."
                            } else {
                                res.exceptionOrNull()?.localizedMessage ?: "Deletion failed."
                            }
                            refreshLocalSnapshot()
                        }
                    }
                    Choice("Cancel", false) { showDeleteConfirm = false }
                }
            }
        }

        if (showExportPreview.isNotBlank()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.35f))
                    .padding(10.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("EXPORT PREVIEW", color = accent, fontSize = 9.sp, letterSpacing = 1.sp)
                    Text("Close", color = NexaMuted, fontSize = 10.sp, modifier = Modifier.clickable { showExportPreview = "" })
                }
                Spacer(Modifier.height(4.dp))
                Text(showExportPreview, color = NexaText, fontSize = 10.sp)
            }
        }

        if (feedback.isNotBlank() || syncUi.lastError.isNotBlank()) {
            Text(feedback.ifBlank { syncUi.lastError }, color = NexaMuted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun CategoryHighlightCard(title: String, status: CategoryStatus, modifier: Modifier = Modifier) {
    val color = when (status) {
        CategoryStatus.SYNCED, CategoryStatus.RESTORED -> Color(0xFF34D399)
        CategoryStatus.LOCKED, CategoryStatus.PENDING -> Color(0xFFFBBF24)
        CategoryStatus.FAILED -> Color(0xFFF87171)
        CategoryStatus.LOCAL_ONLY -> NexaMuted
    }
    val label = when (status) {
        CategoryStatus.SYNCED -> "Synced"
        CategoryStatus.RESTORED -> "Restored"
        CategoryStatus.PENDING -> "Pending"
        CategoryStatus.LOCKED -> "Legacy Locked"
        CategoryStatus.FAILED -> "Error"
        CategoryStatus.LOCAL_ONLY -> "Local"
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(color.copy(alpha = 0.12f))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = NexaText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Text(label, color = color, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SyncMetricChip(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(label, color = NexaMuted, fontSize = 9.sp)
        Text(value, color = NexaText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ActionPill(
    label: String,
    accent: Color,
    primary: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (primary) accent.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.06f))
            .border(1.dp, if (primary) accent.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (primary) Color.White else accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}
