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
import ai.nexa.personal.auth.NexaAuthManager
import ai.nexa.personal.auth.NexaCloudAccountSync
import ai.nexa.personal.auth.NexaCloudCrypto
import ai.nexa.personal.auth.RecoveryBundle
import ai.nexa.personal.auth.SyncResult
import ai.nexa.personal.core.NexaPrefs
import kotlinx.coroutines.launch
import org.json.JSONArray

/**
 * Glassmorphism Account Sync & Recovery panel backed strictly by Cloudflare Worker + D1.
 *
 * - Firebase Auth is identity only (zero Firestore, zero Firebase Storage, zero R2).
 * - Displays explicit persistence state: Saved locally / Saved in Cloudflare /
 *   Sync pending / Sync failed / Restored successfully.
 * - Allows setting/unlocking the user-controlled recovery passphrase for encrypted
 *   memories and API key records (passphrase is never uploaded or stored plaintext).
 */
@Composable
internal fun NexaAccountSyncPanel() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val accent = LocalNexaAccent.current
    val auth by NexaAuthManager.authState.collectAsState()

    var syncStatus by remember { mutableStateOf(NexaPrefs.cloudSyncStatus) }
    var syncVersion by remember { mutableStateOf(NexaPrefs.cloudSyncVersion) }
    var pendingChanges by remember { mutableStateOf(NexaPrefs.cloudPendingChanges) }
    var avatarId by remember { mutableStateOf(NexaPrefs.activeAvatarId) }
    var avatarSha by remember { mutableStateOf(NexaPrefs.activeAvatarSha256) }
    var recoveryConfigured by remember { mutableStateOf(NexaPrefs.recoveryVerifierB64.isNotBlank()) }
    var recoveryUnlocked by remember { mutableStateOf(NexaCloudAccountSync.isRecoveryUnlocked()) }
    var passphraseInput by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var showExportPreview by remember { mutableStateOf("") }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var apiKeysMeta by remember { mutableStateOf(NexaPrefs.cloudApiKeysMetaJson) }

    fun refreshLocalSnapshot() {
        syncStatus = NexaPrefs.cloudSyncStatus
        syncVersion = NexaPrefs.cloudSyncVersion
        pendingChanges = NexaPrefs.cloudPendingChanges
        avatarId = NexaPrefs.activeAvatarId
        avatarSha = NexaPrefs.activeAvatarSha256
        recoveryConfigured = NexaPrefs.recoveryVerifierB64.isNotBlank()
        recoveryUnlocked = NexaCloudAccountSync.isRecoveryUnlocked()
        apiKeysMeta = NexaPrefs.cloudApiKeysMetaJson
    }

    val statusColor = when (syncStatus) {
        "Saved in Cloudflare", "Restored successfully" -> Color(0xFF34D399)
        "Sync failed" -> Color(0xFFF87171)
        "Sync pending" -> Color(0xFFFBBF24)
        else -> Color(0xFF93C5FD)
    }

    val maskedKeys = remember(apiKeysMeta) {
        runCatching {
            val arr = JSONArray(apiKeysMeta)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add("${o.optString("provider").uppercase()} · ${o.optString("maskedHint", "••••")} · ${o.optString("selectedModel")}")
                }
            }
        }.getOrDefault(emptyList())
    }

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
                Text(syncStatus.ifBlank { "Saved locally" }, color = statusColor, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        Text(
            "Storage: Cloudflare D1 only (zero Firestore user data, zero Firebase Storage, zero R2). Firebase is identity & FCM only.",
            color = NexaMuted,
            fontSize = 10.sp
        )

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SyncMetricChip("Version", "v$syncVersion", Modifier.weight(1f))
            SyncMetricChip("Pending", "$pendingChanges", Modifier.weight(1f))
            SyncMetricChip(
                "Last Sync",
                if (auth.lastSyncedAtMs > 0L) NexaAuthManager.formatSyncTime(auth.lastSyncedAtMs) else "Never",
                Modifier.weight(1f)
            )
        }

        Text(
            if (avatarId.isNotBlank()) "Avatar in D1: ${avatarId.take(10)}… (SHA-256 ${avatarSha.take(12)}…)"
            else "Avatar in D1: Not uploaded yet (max 5 MB chunked binary BLOBs).",
            color = NexaMuted,
            fontSize = 11.sp
        )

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

        // Recovery passphrase box (PBKDF2-SHA256 -> AES-256-GCM)
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White.copy(alpha = 0.04f))
                .border(1.dp, accent.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                when {
                    recoveryUnlocked -> "Encryption unlocked for this session (AES-256-GCM)"
                    recoveryConfigured -> "Recovery passphrase configured — enter to unlock & restore memories/keys"
                    else -> "Set recovery passphrase to encrypt private memories & API keys in D1"
                },
                color = NexaText,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                "Your passphrase is never sent or stored on Cloudflare or Firebase. Clearing app data requires this passphrase to decrypt synced memories/keys.",
                color = NexaMuted,
                fontSize = 10.sp
            )
            NexaField(
                value = passphraseInput,
                onValueChange = { passphraseInput = it },
                placeholder = if (recoveryConfigured) "Enter recovery passphrase to unlock" else "Create passphrase (min 6 chars)",
                accent = accent,
                visual = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!recoveryConfigured) {
                    Choice("Set & Unlock", passphraseInput.length >= 6 && !busy) {
                        if (passphraseInput.length < 6) {
                            feedback = "Passphrase must be at least 6 characters."
                            return@Choice
                        }
                        busy = true
                        val entered = passphraseInput
                        scope.launch {
                            val res = NexaCloudAccountSync.setupRecoveryPassphrase(entered)
                            feedback = res.getOrElse { it.localizedMessage ?: "Failed to set recovery passphrase." }
                            if (res.isSuccess) passphraseInput = ""
                            refreshLocalSnapshot()
                            busy = false
                        }
                    }
                } else {
                    Choice(if (recoveryUnlocked) "Unlocked" else "Unlock", !busy) {
                        val entered = passphraseInput
                        if (entered.length < 6) {
                            feedback = "Enter your recovery passphrase (min 6 chars)."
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
                            feedback = "Recovery passphrase verified. Encrypted memories/keys unlocked."
                        } else {
                            feedback = "Incorrect recovery passphrase."
                        }
                        refreshLocalSnapshot()
                    }
                    if (recoveryUnlocked) {
                        Choice("Lock", false) {
                            NexaCloudAccountSync.lockRecoveryInMemory()
                            feedback = "Encryption locked in memory."
                            refreshLocalSnapshot()
                        }
                    }
                }
            }
        }

        // Primary sync actions
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionPill(if (busy) "Working…" else "Manual Sync", accent, true, Modifier.weight(1f), !busy) {
                busy = true
                feedback = "Syncing to Cloudflare D1…"
                scope.launch {
                    val res = NexaCloudAccountSync.syncNow(context)
                    feedback = when (res) {
                        is SyncResult.Success -> res.message
                        is SyncResult.OfflineOrDisabled -> res.message
                        is SyncResult.Error -> "Sync failed: ${res.message}"
                    }
                    refreshLocalSnapshot()
                    busy = false
                }
            }
            ActionPill("Restore Data", accent, false, Modifier.weight(1f), !busy) {
                busy = true
                feedback = "Restoring account from Cloudflare D1…"
                scope.launch {
                    val res = NexaCloudAccountSync.restoreFromCloud(context, forceOnSignIn = true)
                    feedback = when (res) {
                        is SyncResult.Success -> res.message
                        is SyncResult.OfflineOrDisabled -> res.message
                        is SyncResult.Error -> "Restore failed: ${res.message}"
                    }
                    refreshLocalSnapshot()
                    busy = false
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionPill("Export Data", accent, false, Modifier.weight(1f), !busy) {
                busy = true
                scope.launch {
                    val res = NexaCloudAccountSync.exportAccountData()
                    res.onSuccess { json ->
                        showExportPreview = json.take(1600)
                        feedback = "Exported account JSON snapshot (${json.length} chars)."
                    }.onFailure { err ->
                        feedback = err.localizedMessage ?: "Export failed."
                    }
                    busy = false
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
                        busy = true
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
                            busy = false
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

        if (feedback.isNotBlank()) {
            Text(feedback, color = NexaMuted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun SyncMetricChip(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(12.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Text(label.uppercase(), color = NexaMuted, fontSize = 9.sp, letterSpacing = 0.8.sp)
        Text(value, color = NexaText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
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
