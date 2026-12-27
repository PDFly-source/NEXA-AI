package ai.nexa.personal.auth

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import ai.nexa.personal.core.NexaCloudClient
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.memory.room.MemoryRoomDatabase
import ai.nexa.personal.memory.room.RoomBackedNexaMemory
import ai.nexa.personal.plugins.NexaPluginStateStore
import ai.nexa.personal.plugins.NexaPluginStatus
import ai.nexa.personal.service.NexaAlarmEngine
import ai.nexa.personal.service.NexaAlarmStore
import ai.nexa.personal.service.NexaScheduledItem
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

enum class SyncCategory(val label: String) {
    PROFILE("Profile"),
    PROFILE_PHOTO("Profile Photo"),
    MEMORIES("Memories"),
    API_KEYS("API Keys"),
    PLUGINS("Plugins"),
    REMINDERS("Reminders"),
    TODOS("Todos"),
    NOTES("Notes"),
    EXPENSES("Expenses"),
    SHOPPING("Shopping"),
    LEARNING("Learning"),
    AUTOMATION_RULES("Automation Rules"),
    ASSISTANT_PREFS("Assistant Preferences")
}

enum class CategoryStatus(val badge: String) {
    SYNCED("✓"),
    RESTORED("✓"),
    PENDING("Pending"),
    LOCKED("Locked"),
    LOCAL_ONLY("Local"),
    FAILED("Failed")
}

data class AccountSyncUiState(
    val overallStatus: String = "Local only",
    val isRestoring: Boolean = false,
    val isSyncing: Boolean = false,
    val syncVersion: Int = 0,
    val pendingChanges: Int = 0,
    val lastUploadedAtMs: Long = 0L,
    val lastRestoredAtMs: Long = 0L,
    val lastError: String = "",
    val missingPassphraseWarning: Boolean = false,
    val automaticRecoveryEnabled: Boolean = false,
    val legacyMigrationPending: Boolean = false,
    val selectedAvatarId: String = ai.nexa.personal.core.NexaAvatarCatalog.DEFAULT_AVATAR_ID,
    val avatarGlassPreset: String = ai.nexa.personal.core.NexaAvatarCatalog.DEFAULT_GLASS_PRESET,
    val avatarSyncState: String = "Saved locally",
    val restoreRevision: Int = 0,
    val categories: Map<SyncCategory, CategoryStatus> = emptyMap()
)

/**
 * Cloudflare Worker + D1 Account-Wise Persistence Engine (v1.1.5).
 *
 * Security invariants:
 * - Firebase Auth is identity ONLY (verified JWT sub = owner uid).
 * - ZERO Firestore user-data storage, ZERO Firebase Storage, ZERO Cloudflare R2.
 * - Automatic zero-manual-passphrase recovery uses a Cloudflare Worker-managed per-account
 *   random 256-bit DEK (`AES-256-GCM-ENV-V2`, AAD-bound to `uid`). Provides encryption at rest
 *   in D1 (ciphertext only); NOT end-to-end encryption against the Cloudflare Worker operator.
 * - Legacy passphrase-encrypted records (`AES-256-GCM`) are NEVER deleted or overwritten;
 *   they migrate seamlessly to `AES-256-GCM-ENV-V2` once unlocked and round-trip verified.
 * - Never displays "Saved in Cloudflare" when ANY required category was skipped, locked, or failed.
 */
object NexaCloudAccountSync {
    const val MAX_AVATAR_BYTES = 5 * 1024 * 1024
    const val AVATAR_CHUNK_SIZE = 512 * 1024

    private val syncMutex = Mutex()
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val octetMedia = "application/octet-stream".toMediaType()
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var activePassphrase: String = ""

    private val _uiState = MutableStateFlow(AccountSyncUiState())
    val uiState: StateFlow<AccountSyncUiState> = _uiState.asStateFlow()

    fun unlockRecoveryInMemory(passphrase: String) {
        activePassphrase = passphrase
        refreshUiStateFromPrefs()
    }

    fun lockRecoveryInMemory() {
        activePassphrase = ""
        refreshUiStateFromPrefs()
    }

    fun isRecoveryUnlocked(): Boolean = activePassphrase.length >= 6

    private fun isDekCachedFor(uid: String): Boolean =
        uid.isNotBlank() && NexaPrefs.accountDekUid == uid && NexaPrefs.accountDekB64.isNotBlank()

    /**
     * Immediately persists a built-in AI avatar selection (and optional glass tint preset)
     * locally, updates every reactive UI surface, saves the per-UID encrypted vault snapshot,
     * and schedules automatic Cloudflare Worker sync via WorkManager.
     */
    fun selectAvatar(
        context: Context,
        avatarId: String,
        glassPresetId: String = NexaPrefs.avatarGlassPreset
    ): ai.nexa.personal.core.NexaAvatarSpec {
        val chosen = ai.nexa.personal.core.NexaAvatarCatalog.resolveOrDefault(avatarId)
        val preset = ai.nexa.personal.core.NexaAvatarCatalog.resolveGlassPreset(glassPresetId)
        val signedIn = NexaAuthManager.currentUser(context)?.isAnonymous == false
        val stateLabel = if (signedIn) "Sync pending" else "Saved locally"
        NexaPrefs.selectedAvatarId = chosen.id
        NexaPrefs.avatarGlassPreset = preset.id
        NexaPrefs.avatarSyncState = stateLabel
        _uiState.value = _uiState.value.copy(
            selectedAvatarId = chosen.id,
            avatarGlassPreset = preset.id,
            avatarSyncState = stateLabel
        )
        markDirtyAndSaveVault(context, SyncCategory.PROFILE_PHOTO)
        return chosen
    }

    fun refreshUiStateFromPrefs() {
        val prev = _uiState.value
        val parsedCats = loadManifestCategories()
        val uid = NexaPrefs.lastAuthenticatedUid
        val autoEnabled = isDekCachedFor(uid)
        val resolvedAvatar = ai.nexa.personal.core.NexaAvatarCatalog.resolveOrDefault(NexaPrefs.selectedAvatarId).id
        val resolvedPreset = ai.nexa.personal.core.NexaAvatarCatalog.resolveGlassPreset(NexaPrefs.avatarGlassPreset).id
        _uiState.value = prev.copy(
            overallStatus = NexaPrefs.cloudSyncStatus.ifBlank { "Local only" },
            syncVersion = NexaPrefs.cloudSyncVersion,
            pendingChanges = NexaPrefs.cloudPendingChanges,
            lastUploadedAtMs = NexaPrefs.lastCloudSyncAt,
            lastRestoredAtMs = NexaPrefs.cloudLastRestoreAt,
            automaticRecoveryEnabled = autoEnabled,
            legacyMigrationPending = NexaPrefs.legacyMigrationPending,
            selectedAvatarId = resolvedAvatar,
            avatarGlassPreset = resolvedPreset,
            avatarSyncState = NexaPrefs.avatarSyncState.ifBlank { "Saved locally" },
            missingPassphraseWarning = !autoEnabled && hasLocalEncryptedDataWithoutPassphrase() || NexaPrefs.legacyMigrationPending,
            categories = parsedCats.ifEmpty { prev.categories }
        )
    }

    private fun loadStringSetPref(raw: String): MutableSet<String> {
        val out = mutableSetOf<String>()
        runCatching {
            val arr = JSONArray(raw.ifBlank { "[]" })
            for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let(out::add)
        }
        return out
    }

    fun recordMemoryDeleted(context: Context, factName: String) {
        val clean = factName.trim()
        if (clean.isBlank()) return
        val sourceKey = if (clean.startsWith("fact:") || clean.startsWith("memory:")) clean else "fact:$clean"
        val set = loadStringSetPref(NexaPrefs.cloudDeletedMemoriesJson)
        set.add(sourceKey)
        NexaPrefs.cloudDeletedMemoriesJson = JSONArray(set.toList().sorted()).toString()
        markDirtyAndSaveVault(context, SyncCategory.MEMORIES)
    }

    fun recordApiKeyCleared(context: Context, provider: String = "gemini") {
        val clean = provider.trim().lowercase()
        if (clean.isBlank()) return
        val set = loadStringSetPref(NexaPrefs.cloudDeletedApiKeysJson)
        set.add(clean)
        NexaPrefs.cloudDeletedApiKeysJson = JSONArray(set.toList().sorted()).toString()
        markDirtyAndSaveVault(context, SyncCategory.API_KEYS)
    }

    private suspend fun ensureAccountDek(token: String, uid: String): javax.crypto.SecretKey? {
        if (uid.isBlank()) return null
        if (isDekCachedFor(uid)) {
            runCatching { return NexaCloudCrypto.dekFromB64(NexaPrefs.accountDekB64) }
        }
        val (code, resp) = apiJson("GET", "/api/v1/account/recovery-key", null, token)
        if (code !in 200..299 || resp?.optBoolean("ok") != true) return null
        if (resp.optString("uid") != uid) return null
        val dekB64 = resp.optString("dekB64").trim()
        if (dekB64.isBlank()) return null
        val key = runCatching { NexaCloudCrypto.dekFromB64(dekB64) }.getOrNull() ?: return null
        NexaPrefs.accountDekB64 = dekB64
        NexaPrefs.accountDekUid = uid
        NexaPrefs.accountDekVersion = resp.optInt("keyVersion", 1)
        return key
    }

    fun notifyRestoringStarted() {
        _uiState.value = _uiState.value.copy(
            isRestoring = true,
            overallStatus = "Restoring your account securely…",
            lastError = ""
        )
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun stableId(prefix: String, value: String): String =
        "$prefix-${sha256Hex(value.toByteArray(Charsets.UTF_8)).take(20)}"

    private suspend fun getFreshToken(): String? {
        val user = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull() ?: return null
        return suspendCancellableCoroutine { cont ->
            user.getIdToken(false)
                .addOnSuccessListener { res -> if (cont.isActive) cont.resume(res.token) }
                .addOnFailureListener { if (cont.isActive) cont.resume(null) }
        }
    }

    private fun baseUrl(): String = NexaCloudClient.baseUrl()

    private suspend fun apiJson(
        method: String,
        path: String,
        body: JSONObject? = null,
        tokenOverride: String? = null
    ): Pair<Int, JSONObject?> = withContext(Dispatchers.IO) {
        val token = tokenOverride ?: getFreshToken() ?: return@withContext (401 to null)
        val reqBuilder = Request.Builder()
            .url("${baseUrl()}$path")
            .header("Authorization", "Bearer $token")
        when (method) {
            "GET" -> reqBuilder.get()
            "DELETE" -> reqBuilder.delete((body?.toString() ?: "{}").toRequestBody(jsonMedia))
            "PUT" -> reqBuilder.put((body?.toString() ?: "{}").toRequestBody(jsonMedia))
            else -> reqBuilder.post((body?.toString() ?: "{}").toRequestBody(jsonMedia))
        }
        runCatching {
            http.newCall(reqBuilder.build()).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                resp.code to runCatching { JSONObject(text) }.getOrNull()
            }
        }.getOrDefault(0 to null)
    }

    private fun hasLocalEncryptedDataWithoutPassphrase(): Boolean {
        val hasLocalMem = NexaPrefs.memoryText.isNotBlank()
        val hasLocalKey = NexaPrefs.geminiKey.isNotBlank()
        if (!hasLocalMem && !hasLocalKey) return false
        return NexaPrefs.recoverySaltB64.isBlank() || !isRecoveryUnlocked()
    }

    private fun loadDirtyCategories(): MutableSet<String> {
        val out = mutableSetOf<String>()
        runCatching {
            val arr = JSONArray(NexaPrefs.cloudDirtyCategoriesJson.ifBlank { "[]" })
            for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let(out::add)
        }
        return out
    }

    private fun saveDirtyCategories(dirty: Set<String>) {
        NexaPrefs.cloudDirtyCategoriesJson = JSONArray(dirty.toList().sorted()).toString()
    }

    private fun loadManifestCategories(): Map<SyncCategory, CategoryStatus> {
        val map = mutableMapOf<SyncCategory, CategoryStatus>()
        runCatching {
            val obj = JSONObject(NexaPrefs.cloudManifestJson.ifBlank { "{}" })
            val cats = obj.optJSONObject("categories") ?: return@runCatching
            SyncCategory.entries.forEach { cat ->
                val statusName = cats.optString(cat.name)
                if (statusName.isNotBlank()) {
                    runCatching { CategoryStatus.valueOf(statusName) }.getOrNull()?.let { map[cat] = it }
                }
            }
        }
        return map
    }

    private fun saveManifest(categories: Map<SyncCategory, CategoryStatus>, version: Int, lastUploaded: Long, lastRestored: Long) {
        val catsObj = JSONObject()
        categories.forEach { (k, v) -> catsObj.put(k.name, v.name) }
        val manifest = JSONObject()
            .put("schemaVersion", 5)
            .put("syncVersion", version)
            .put("lastUploadedAt", lastUploaded)
            .put("lastRestoredAt", lastRestored)
            .put("categories", catsObj)
        NexaPrefs.cloudManifestJson = manifest.toString()
    }

    /** Marks current account dirty, snapshots per-UID vault immediately, and schedules durable WorkManager sync. */
    fun markDirtyAndSaveVault(context: Context, category: SyncCategory? = null) {
        val uid = NexaAuthManager.currentUser(context)?.uid ?: NexaPrefs.lastAuthenticatedUid
        if (uid.isNotBlank()) {
            NexaPrefs.lastAuthenticatedUid = uid
            NexaPrefs.cloudPendingChanges = NexaPrefs.cloudPendingChanges + 1
            if (category != null) {
                val dirty = loadDirtyCategories()
                dirty.add(category.name)
                saveDirtyCategories(dirty)
            }
            if (NexaPrefs.cloudSyncStatus == "Saved in Cloudflare" || NexaPrefs.cloudSyncStatus == "Restored successfully") {
                NexaPrefs.cloudSyncStatus = "Sync queued"
            }
            NexaAccountVault.saveAccountSnapshot(uid, context)
            val cats = loadManifestCategories().toMutableMap()
            if (category != null) cats[category] = CategoryStatus.PENDING
            val autoEnabled = isDekCachedFor(uid)
            _uiState.value = _uiState.value.copy(
                overallStatus = NexaPrefs.cloudSyncStatus,
                pendingChanges = NexaPrefs.cloudPendingChanges,
                automaticRecoveryEnabled = autoEnabled,
                legacyMigrationPending = NexaPrefs.legacyMigrationPending,
                missingPassphraseWarning = (!autoEnabled && hasLocalEncryptedDataWithoutPassphrase()) || NexaPrefs.legacyMigrationPending,
                categories = cats
            )
            if (NexaAuthManager.currentUser(context)?.isAnonymous == false) {
                NexaAccountBackupWorker.enqueueSync(context)
            }
        }
    }

    /** Copies a picked content:// or file:// image into app-private storage as file:// and triggers auto-sync. */
    suspend fun persistAndQueueAvatar(context: Context, uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.filesDir, "profile").apply { mkdirs() }
            val temp = File(dir, "avatar_local_${System.currentTimeMillis()}.bin")
            val copied = context.contentResolver.openInputStream(uri)?.use { input ->
                temp.outputStream().use { output -> input.copyTo(output) }
            } ?: throw IllegalArgumentException("Could not read selected photo.")
            if (copied <= 0L) {
                temp.delete()
                throw IllegalArgumentException("Selected photo is empty.")
            }
            val bytes = temp.readBytes()
            val localHash = sha256Hex(bytes)
            // Keep app-private file:// URI so ContentResolver & reboot always resolve cleanly.
            val fileUri = Uri.fromFile(temp).toString()
            NexaPrefs.profilePhotoUri = fileUri
            NexaPrefs.activeAvatarLocalHash = localHash
            if (localHash != NexaPrefs.activeAvatarSha256) {
                NexaPrefs.activeAvatarId = "" // force re-upload of replacement avatar
            }
            markDirtyAndSaveVault(context, SyncCategory.PROFILE_PHOTO)
            fileUri
        }
    }

    /** Serialized exponential backoff retry helper (1s -> 2s -> 4s). */
    suspend fun syncWithBackoff(context: Context, maxAttempts: Int = 3): SyncResult {
        var last: SyncResult = SyncResult.Error("Sync not attempted.")
        var waitMs = 1_000L
        for (attempt in 1..maxAttempts.coerceIn(1, 4)) {
            last = syncNow(context)
            if (last is SyncResult.Success || last is SyncResult.OfflineOrDisabled) return last
            if (attempt < maxAttempts) delay(waitMs)
            waitMs *= 2
        }
        return last
    }

    suspend fun setupRecoveryPassphrase(passphrase: String, context: Context? = null): Result<String> {
        if (passphrase.length < 6) return Result.failure(IllegalArgumentException("Use at least 6 characters."))
        val bundle = NexaCloudCrypto.createRecoveryBundle(passphrase)
        val body = JSONObject().put(
            "recovery",
            JSONObject()
                .put("salt", bundle.saltB64)
                .put("kdfIterations", bundle.kdfIterations)
                .put("verifier", bundle.verifierB64)
                .put("iv", bundle.ivB64)
        )
        val (code, resp) = apiJson("PUT", "/api/v1/account/profile", body)
        if (code !in 200..299 || resp?.optBoolean("ok") != true) {
            return Result.failure(IllegalStateException("Cloudflare rejected recovery setup (HTTP $code)."))
        }
        NexaPrefs.recoverySaltB64 = bundle.saltB64
        NexaPrefs.recoveryVerifierB64 = bundle.verifierB64
        NexaPrefs.recoveryIvB64 = bundle.ivB64
        activePassphrase = passphrase
        NexaPrefs.cloudSyncVersion = resp.optInt("syncVersion", NexaPrefs.cloudSyncVersion)
        // Immediately encrypt and upload existing local memories & API keys!
        if (context != null) {
            bgScope.launch { runCatching { syncNow(context.applicationContext, passphraseOverride = passphrase) } }
        }
        refreshUiStateFromPrefs()
        return Result.success("Recovery passphrase saved in Cloudflare metadata. Encrypting & uploading memories/keys now.")
    }

    private fun buildWorkspaceSyncItems(revision: Int): JSONArray {
        val out = JSONArray()
        fun appendArray(collection: String, rawJson: String, idKey: String = "id") {
            val arr = runCatching { JSONArray(rawJson.ifBlank { "[]" }) }.getOrDefault(JSONArray())
            for (i in 0 until minOf(arr.length(), 150)) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString(idKey).ifBlank { o.optString("item").ifBlank { stableId(collection, o.toString()) } }.take(100)
                out.put(
                    JSONObject()
                        .put("collection", collection)
                        .put("itemId", id)
                        .put("revision", revision.coerceAtLeast(1))
                        .put("payload", o)
                )
            }
        }
        appendArray("todo", NexaPrefs.localTodosJson)
        appendArray("note", NexaPrefs.localNotesJson)
        appendArray("expense", NexaPrefs.localExpensesJson)
        appendArray("shopping", NexaPrefs.localShoppingJson, idKey = "item")
        appendArray("learning", NexaPrefs.learningHistoryJson, idKey = "topic")

        // Stable content-hashed IDs for automation rules (prevents index-shift duplicates)
        NexaPrefs.smartRuleList.distinct().take(60).forEach { encoded ->
            out.put(
                JSONObject()
                    .put("collection", "automation_rule")
                    .put("itemId", stableId("rule", encoded))
                    .put("revision", revision.coerceAtLeast(1))
                    .put("payload", JSONObject().put("encoded", encoded))
            )
        }

        // Persist additional user-owned config inside already-deployed plugin_config collection
        val putConfig = { key: String, payload: JSONObject ->
            out.put(
                JSONObject()
                    .put("collection", "plugin_config")
                    .put("itemId", key)
                    .put("revision", revision.coerceAtLeast(1))
                    .put("payload", payload)
            )
        }
        if (NexaPrefs.automationWorkflowsJson.isNotBlank()) {
            putConfig("automation_workflows", JSONObject().put("raw", NexaPrefs.automationWorkflowsJson.take(7500)))
        }
        if (NexaPrefs.reminderList.isNotEmpty()) {
            putConfig("legacy_reminders", JSONObject().put("items", JSONArray(NexaPrefs.reminderList.take(100))))
        }
        if (NexaPrefs.reminderSchedules.isNotEmpty()) {
            putConfig("legacy_reminder_schedules", JSONObject().put("items", JSONArray(NexaPrefs.reminderSchedules.take(100))))
        }
        if (NexaPrefs.routineList.isNotEmpty()) {
            putConfig("routines", JSONObject().put("items", JSONArray(NexaPrefs.routineList.take(60))))
        }
        if (NexaPrefs.notificationCategoryPrefsJson.isNotBlank()) {
            putConfig("notification_category_prefs", JSONObject().put("raw", NexaPrefs.notificationCategoryPrefsJson.take(4000)))
        }
        return out
    }

    private fun readLocalAvatarFile(rawUri: String, context: Context): ByteArray? {
        if (rawUri.isBlank()) return null
        return runCatching {
            when {
                rawUri.startsWith("content://") -> context.contentResolver.openInputStream(Uri.parse(rawUri))?.use { it.readBytes() }
                rawUri.startsWith("file://") -> Uri.parse(rawUri).path?.let { File(it).takeIf(File::isFile)?.readBytes() }
                File(rawUri).isFile -> File(rawUri).readBytes()
                else -> null
            }
        }.getOrNull()
    }

    suspend fun syncNow(context: Context, passphraseOverride: String? = null): SyncResult = syncMutex.withLock {
        if (!NexaAuthManager.isFirebaseConfigured(context)) {
            return@withLock SyncResult.Error(NexaAuthManager.MISSING_FIREBASE_MSG)
        }
        val user = NexaAuthManager.currentUser(context)
        if (user == null || user.isAnonymous) {
            NexaPrefs.cloudSyncStatus = "Local only"
            refreshUiStateFromPrefs()
            return@withLock SyncResult.OfflineOrDisabled("Sign in to sync your account with Cloudflare D1.")
        }
        // Always persist locally into the encrypted per-UID vault first!
        NexaPrefs.lastAuthenticatedUid = user.uid
        NexaAccountVault.saveAccountSnapshot(user.uid, context)
        _uiState.value = _uiState.value.copy(isSyncing = true, overallStatus = "Syncing", lastError = "")

        val token = getFreshToken() ?: run {
            NexaPrefs.cloudSyncStatus = "Sync queued"
            _uiState.value = _uiState.value.copy(isSyncing = false, overallStatus = "Sync queued", lastError = "Firebase ID token unavailable.")
            return@withLock SyncResult.Error("Firebase ID token unavailable; data preserved in local vault.")
        }

        val catStatus = loadManifestCategories().toMutableMap()
        val now = System.currentTimeMillis()
        val displayName = listOf(NexaPrefs.firstName, NexaPrefs.lastName).filter { it.isNotBlank() }.joinToString(" ")
            .ifBlank { NexaPrefs.userName }
        val profileBody = JSONObject()
            .put("firstName", NexaPrefs.firstName)
            .put("lastName", NexaPrefs.lastName)
            .put("displayName", displayName)
            .put("language", NexaPrefs.language)
            .put("voiceGender", NexaPrefs.voiceGender)
            .put("voicePreset", NexaPrefs.voicePreset)
            .put("timezone", TimeZone.getDefault().id)
            .put(
                "preferences",
                JSONObject()
                    .put("themeId", NexaPrefs.themeId)
                    .put("orbColor", NexaPrefs.orbColor)
                    .put("orbSecondaryColor", NexaPrefs.orbSecondaryColor)
                    .put("autoCycle", NexaPrefs.orbAutoCycle)
                    .put("bubbleAutoCloseMinutes", NexaPrefs.bubbleAutoCloseMinutes)
                    .put("enabledLanguages", JSONArray(NexaPrefs.enabledLanguages.toList().sorted()))
                    .put("silenceTimeoutMs", NexaPrefs.silenceTimeoutMs)
                    .put("headsetAutoRoute", NexaPrefs.headsetAutoRoute)
                    .put("offlineSpeechOnly", NexaPrefs.offlineSpeechOnly)
                    .put("speakRemindersAloud", NexaPrefs.speakRemindersAloud)
                    .put("continuousLearningEnabled", NexaPrefs.continuousLearningEnabled)
                    .put("silentTypeMode", NexaPrefs.silentTypeMode)
                    .put("selectedAvatarId", ai.nexa.personal.core.NexaAvatarCatalog.resolveOrDefault(NexaPrefs.selectedAvatarId).id)
                    .put("avatarGlassPreset", ai.nexa.personal.core.NexaAvatarCatalog.resolveGlassPreset(NexaPrefs.avatarGlassPreset).id)
            )
            .put(
                "automationSettings",
                JSONObject()
                    .put("heyNexaEnabled", NexaPrefs.heyNexa)
                    .put("wakeSensitivity", NexaPrefs.wakeSensitivity)
                    .put("bubbleEnabled", NexaPrefs.bubbleOnHey)
                    .put("showHeard", NexaPrefs.showWhatNexaHeard)
                    .put("notificationReading", NexaPrefs.notificationReading)
                    .put("callAssistant", NexaPrefs.callAssistant)
                    .put("screenReading", NexaPrefs.screenReading)
                    .put("screenControl", NexaPrefs.screenControl)
                    .put("visionHistoryConsent", NexaPrefs.visionHistoryConsent)
            )
            .put(
                "localBrainMeta",
                JSONObject()
                    .put("localModelEnabled", NexaPrefs.localModelEnabled)
                    .put("ollamaEnabled", NexaPrefs.ollamaEnabled)
                    .put("ollamaBaseUrl", NexaPrefs.ollamaBaseUrl)
                    .put("ollamaModel", NexaPrefs.ollamaModel)
                    .put("remoteConfigUrl", NexaPrefs.remoteConfigUrl)
                    .put("remoteLiveModel", NexaPrefs.remoteLiveModel)
            )

        val (profCode, profResp) = apiJson("PUT", "/api/v1/account/profile", profileBody, token)
        if (profCode !in 200..299 || profResp?.optBoolean("ok") != true) {
            catStatus[SyncCategory.PROFILE] = CategoryStatus.FAILED
            catStatus[SyncCategory.ASSISTANT_PREFS] = CategoryStatus.FAILED
            catStatus[SyncCategory.PROFILE_PHOTO] = CategoryStatus.FAILED
            NexaPrefs.avatarSyncState = "Sync failed"
            NexaPrefs.cloudSyncStatus = "Sync failed"
            saveManifest(catStatus, NexaPrefs.cloudSyncVersion, NexaPrefs.lastCloudSyncAt, NexaPrefs.cloudLastRestoreAt)
            NexaAccountVault.saveAccountSnapshot(user.uid, context)
            val reason = "Cloudflare profile sync failed (HTTP $profCode). Data preserved in local vault."
            _uiState.value = _uiState.value.copy(
                isSyncing = false,
                overallStatus = "Sync failed",
                avatarSyncState = "Sync failed",
                lastError = reason,
                categories = catStatus
            )
            return@withLock SyncResult.Error(reason)
        }
        catStatus[SyncCategory.PROFILE] = CategoryStatus.SYNCED
        catStatus[SyncCategory.ASSISTANT_PREFS] = CategoryStatus.SYNCED
        catStatus[SyncCategory.PROFILE_PHOTO] = CategoryStatus.SYNCED
        NexaPrefs.avatarSyncState = "Synced to cloud"
        _uiState.value = _uiState.value.copy(
            selectedAvatarId = ai.nexa.personal.core.NexaAvatarCatalog.resolveOrDefault(NexaPrefs.selectedAvatarId).id,
            avatarSyncState = "Synced to cloud"
        )
        var latestVersion = profResp.optInt("syncVersion", NexaPrefs.cloudSyncVersion)
        val failures = mutableListOf<String>()
        var lockedWarning = false

        // 1. Plugin states (56 plugins)
        val pluginArr = JSONArray()
        NexaPluginStateStore.loadAll().values.forEach { st ->
            pluginArr.put(
                JSONObject()
                    .put("pluginId", st.pluginId)
                    .put("enabled", st.enabled)
                    .put("lastStatus", st.lastStatus.name)
                    .put("lastResultSummary", st.lastResultSummary)
                    .put("lastExecutedAt", st.lastExecutedAtMs)
            )
        }
        if (pluginArr.length() > 0) {
            val (plCode, plResp) = apiJson("PUT", "/api/v1/account/plugins", JSONObject().put("plugins", pluginArr), token)
            if (plCode in 200..299 && plResp?.optBoolean("ok") == true) {
                latestVersion = plResp.optInt("syncVersion", latestVersion)
                catStatus[SyncCategory.PLUGINS] = CategoryStatus.SYNCED
            } else {
                catStatus[SyncCategory.PLUGINS] = CategoryStatus.FAILED
                failures += "plugins (HTTP $plCode)"
            }
        } else {
            catStatus[SyncCategory.PLUGINS] = CategoryStatus.SYNCED
        }

        // 2. Reminders & alarms
        val remArr = JSONArray()
        NexaAlarmStore.listAll().take(150).forEach { item ->
            remArr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("status", item.status.name)
                    .put("payload", item.toJson())
            )
        }
        if (remArr.length() > 0) {
            val (rmCode, remResp) = apiJson("PUT", "/api/v1/account/reminders", JSONObject().put("reminders", remArr), token)
            if (rmCode in 200..299 && remResp?.optBoolean("ok") == true) {
                latestVersion = remResp.optInt("syncVersion", latestVersion)
                catStatus[SyncCategory.REMINDERS] = CategoryStatus.SYNCED
            } else {
                catStatus[SyncCategory.REMINDERS] = CategoryStatus.FAILED
                failures += "reminders (HTTP $rmCode)"
            }
        } else {
            catStatus[SyncCategory.REMINDERS] = CategoryStatus.SYNCED
        }

        // 3. Workspace collections (todos, notes, expenses, shopping, learning, automation rules, plugin_config)
        val wsArr = buildWorkspaceSyncItems(latestVersion + 1)
        if (wsArr.length() > 0) {
            val (wsCode, wsResp) = apiJson("PUT", "/api/v1/account/workspace", JSONObject().put("items", wsArr), token)
            if (wsCode in 200..299 && wsResp?.optBoolean("ok") == true) {
                latestVersion = wsResp.optInt("syncVersion", latestVersion)
                val wsOk = CategoryStatus.SYNCED
                catStatus[SyncCategory.TODOS] = wsOk
                catStatus[SyncCategory.NOTES] = wsOk
                catStatus[SyncCategory.EXPENSES] = wsOk
                catStatus[SyncCategory.SHOPPING] = wsOk
                catStatus[SyncCategory.LEARNING] = wsOk
                catStatus[SyncCategory.AUTOMATION_RULES] = wsOk
            } else {
                val wsFail = CategoryStatus.FAILED
                catStatus[SyncCategory.TODOS] = wsFail
                catStatus[SyncCategory.NOTES] = wsFail
                catStatus[SyncCategory.EXPENSES] = wsFail
                catStatus[SyncCategory.SHOPPING] = wsFail
                catStatus[SyncCategory.LEARNING] = wsFail
                catStatus[SyncCategory.AUTOMATION_RULES] = wsFail
                failures += "workspace (HTTP $wsCode)"
            }
        } else {
            listOf(
                SyncCategory.TODOS, SyncCategory.NOTES, SyncCategory.EXPENSES,
                SyncCategory.SHOPPING, SyncCategory.LEARNING, SyncCategory.AUTOMATION_RULES
            ).forEach { catStatus[it] = CategoryStatus.SYNCED }
        }

        // 4. Built-in AI avatar ID is synced above inside profile.preferences (no image binaries uploaded in v1.1.6;
        //    any legacy D1 user_avatars rows remain untouched for backward compatibility).

        // 5. Client-side encrypted memories (up to 200 Room facts + memoryText), API keys & deletion tombstones
        // Drain pending deletion tombstones first so deleted data never resurrects on next restore!
        val pendingDelMems = loadStringSetPref(NexaPrefs.cloudDeletedMemoriesJson)
        if (pendingDelMems.isNotEmpty()) {
            val remaining = mutableSetOf<String>()
            for (srcKey in pendingDelMems) {
                val enc = java.net.URLEncoder.encode(srcKey, "UTF-8")
                val (dc, _) = apiJson("DELETE", "/api/v1/account/memories/$enc", null, token)
                if (dc !in 200..299 && dc != 404) remaining.add(srcKey)
            }
            NexaPrefs.cloudDeletedMemoriesJson = JSONArray(remaining.toList().sorted()).toString()
        }
        val pendingDelKeys = loadStringSetPref(NexaPrefs.cloudDeletedApiKeysJson)
        if (pendingDelKeys.isNotEmpty()) {
            val remaining = mutableSetOf<String>()
            for (prov in pendingDelKeys) {
                val (dc, _) = apiJson("DELETE", "/api/v1/account/api-keys/provider/$prov", null, token)
                if (dc !in 200..299 && dc != 404) remaining.add(prov)
            }
            NexaPrefs.cloudDeletedApiKeysJson = JSONArray(remaining.toList().sorted()).toString()
        }

        val roomFacts = runCatching {
            MemoryRoomDatabase.get(context).memoryDao().recentDocuments(200).filter { it.kind == "fact" }
        }.getOrDefault(emptyList())
        val hasLocalMemories = NexaPrefs.memoryText.isNotBlank() || roomFacts.isNotEmpty()
        val hasLocalApiKey = NexaPrefs.geminiKey.isNotBlank()

        // Prefer zero-manual-passphrase per-account DEK (AES-256-GCM-ENV-V2)
        val dekKey = ensureAccountDek(token, user.uid)
        val pass = (passphraseOverride ?: activePassphrase).takeIf { it.length >= 6 }
        var memSyncedNote = ""
        val activeAlgo: String?
        val encryptFn: ((String) -> EncryptedEnvelope)?

        if (dekKey != null) {
            activeAlgo = NexaCloudCrypto.ALGO_ENVELOPE_V2
            encryptFn = { plain -> NexaCloudCrypto.encryptEnvelopeV2(dekKey, plain, user.uid) }
        } else if (pass != null && NexaPrefs.recoverySaltB64.isNotBlank()) {
            val legacyKey = NexaCloudCrypto.deriveKey(pass, NexaPrefs.recoverySaltB64)
            activeAlgo = NexaCloudCrypto.ALGO_LEGACY_PASSPHRASE
            encryptFn = { plain -> NexaCloudCrypto.encrypt(legacyKey, plain, NexaCloudCrypto.ALGO_LEGACY_PASSPHRASE) }
        } else {
            activeAlgo = null
            encryptFn = null
        }

        if (activeAlgo != null && encryptFn != null) {
            val memItems = JSONArray()
            if (NexaPrefs.memoryText.isNotBlank()) {
                val env = encryptFn(NexaPrefs.memoryText.take(4000))
                memItems.put(
                    JSONObject()
                        .put("sourceKey", "memory:text")
                        .put("kind", "text")
                        .put("algo", activeAlgo)
                        .put("ciphertextB64", env.ciphertextB64)
                        .put("ivB64", env.ivB64)
                        .put("revision", latestVersion + 1)
                )
            }
            roomFacts.forEach { doc ->
                val env = encryptFn(JSONObject().put("title", doc.title).put("body", doc.body).toString())
                memItems.put(
                    JSONObject()
                        .put("sourceKey", doc.sourceKey)
                        .put("kind", "fact")
                        .put("algo", activeAlgo)
                        .put("ciphertextB64", env.ciphertextB64)
                        .put("ivB64", env.ivB64)
                        .put("revision", latestVersion + 1)
                )
            }
            if (memItems.length() > 0) {
                val (mc, mResp) = apiJson("POST", "/api/v1/account/memories/sync", JSONObject().put("items", memItems), token)
                if (mc in 200..299 && mResp?.optBoolean("ok") == true) {
                    latestVersion = mResp.optInt("syncVersion", latestVersion)
                    catStatus[SyncCategory.MEMORIES] = CategoryStatus.SYNCED
                    memSyncedNote = " + ${memItems.length()} encrypted memory item(s)"
                } else {
                    catStatus[SyncCategory.MEMORIES] = CategoryStatus.FAILED
                    failures += "memories (HTTP $mc)"
                }
            } else {
                catStatus[SyncCategory.MEMORIES] = CategoryStatus.SYNCED
            }
            if (hasLocalApiKey) {
                val env = encryptFn(NexaPrefs.geminiKey)
                val body = JSONObject()
                    .put("provider", "gemini")
                    .put("keyLabel", "default")
                    .put("algo", activeAlgo)
                    .put("maskedHint", NexaCloudCrypto.maskSecret(NexaPrefs.geminiKey))
                    .put("ciphertextB64", env.ciphertextB64)
                    .put("ivB64", env.ivB64)
                    .put("selectedModel", NexaPrefs.remoteLiveModel)
                val (kc, kResp) = apiJson("PUT", "/api/v1/account/api-keys", body, token)
                if (kc in 200..299 && kResp?.optBoolean("ok") == true) {
                    catStatus[SyncCategory.API_KEYS] = CategoryStatus.SYNCED
                } else {
                    catStatus[SyncCategory.API_KEYS] = CategoryStatus.FAILED
                    failures += "api-keys (HTTP $kc)"
                }
            } else {
                catStatus[SyncCategory.API_KEYS] = CategoryStatus.SYNCED
            }
        } else {
            if (hasLocalMemories) {
                catStatus[SyncCategory.MEMORIES] = CategoryStatus.LOCKED
                lockedWarning = true
            } else {
                catStatus[SyncCategory.MEMORIES] = CategoryStatus.SYNCED
            }
            if (hasLocalApiKey) {
                catStatus[SyncCategory.API_KEYS] = CategoryStatus.LOCKED
                lockedWarning = true
            } else {
                catStatus[SyncCategory.API_KEYS] = CategoryStatus.SYNCED
            }
        }

        NexaPrefs.cloudSyncVersion = latestVersion
        NexaPrefs.cloudSyncEnabled = true

        val finalStatus = when {
            failures.isNotEmpty() -> "Partially saved"
            lockedWarning -> "Recovery passphrase required"
            else -> "Saved in Cloudflare"
        }
        if (failures.isEmpty() && !lockedWarning) {
            NexaPrefs.cloudPendingChanges = 0
            saveDirtyCategories(emptySet())
            NexaPrefs.lastCloudSyncAt = now
        }
        NexaPrefs.cloudSyncStatus = finalStatus
        saveManifest(catStatus, latestVersion, if (failures.isEmpty()) now else NexaPrefs.lastCloudSyncAt, NexaPrefs.cloudLastRestoreAt)
        NexaAccountVault.saveAccountSnapshot(user.uid, context)
        _uiState.value = _uiState.value.copy(
            isSyncing = false,
            overallStatus = finalStatus,
            syncVersion = latestVersion,
            pendingChanges = NexaPrefs.cloudPendingChanges,
            lastUploadedAtMs = NexaPrefs.lastCloudSyncAt,
            automaticRecoveryEnabled = dekKey != null,
            legacyMigrationPending = NexaPrefs.legacyMigrationPending,
            missingPassphraseWarning = lockedWarning || NexaPrefs.legacyMigrationPending,
            lastError = if (failures.isNotEmpty()) "Failed: ${failures.joinToString(", ")}" else "",
            categories = catStatus
        )

        if (failures.isNotEmpty()) {
            return@withLock SyncResult.Error("Partially saved — failed: ${failures.joinToString(", ")}. Local vault preserved.")
        }
        if (lockedWarning) {
            return@withLock SyncResult.Success(
                "Profile, photo, plugins, reminders & workspace saved. Memories/API keys require Automatic Recovery setup on Worker or legacy passphrase.",
                now
            )
        }
        NexaAuthManager.notifySyncSuccess(now, "Saved in Cloudflare at ${NexaAuthManager.formatSyncTime(now)}")
        SyncResult.Success("All categories saved in Cloudflare D1$memSyncedNote.", now)
    }

    suspend fun restoreFromCloud(
        context: Context,
        forceOnSignIn: Boolean = false,
        passphraseOverride: String? = null
    ): SyncResult = syncMutex.withLock {
        val uid = NexaAuthManager.currentUser(context)?.uid.orEmpty()
        if (!NexaAuthManager.isFirebaseConfigured(context) || uid.isBlank()) {
            _uiState.value = _uiState.value.copy(isRestoring = false)
            return@withLock SyncResult.OfflineOrDisabled("Sign in to restore your Cloudflare account data.")
        }

        NexaPrefs.avatarSyncState = "Restore in progress"
        _uiState.value = _uiState.value.copy(
            isRestoring = true,
            overallStatus = "Restoring your account securely…",
            avatarSyncState = "Restore in progress",
            lastError = ""
        )

        // Safe account switch: ALWAYS snapshot previous UID before clearing working state.
        val prevUid = NexaPrefs.lastAuthenticatedUid
        if (prevUid != uid) {
            NexaAccountVault.switchActiveAccount(prevUid, uid, context)
        } else if (NexaPrefs.firstName.isBlank() && NexaPrefs.memoryText.isBlank()) {
            NexaAccountVault.restoreAccountSnapshot(uid, context)
        }

        val token = getFreshToken() ?: run {
            NexaPrefs.cloudSyncStatus = "Restore pending"
            NexaPrefs.avatarSyncState = "Sync pending"
            _uiState.value = _uiState.value.copy(
                isRestoring = false,
                overallStatus = "Restore pending",
                avatarSyncState = "Sync pending",
                lastError = "Firebase ID token unavailable."
            )
            return@withLock SyncResult.Error("Firebase ID token unavailable; local vault kept.")
        }

        val catStatus = mutableMapOf<SyncCategory, CategoryStatus>()
        val (code, resp) = apiJson("GET", "/api/v1/account/profile", null, token)
        if (code !in 200..299 || resp?.optBoolean("ok") != true) {
            NexaPrefs.cloudSyncStatus = "Restore pending"
            NexaPrefs.avatarSyncState = "Sync failed"
            _uiState.value = _uiState.value.copy(
                isRestoring = false,
                overallStatus = "Restore pending",
                avatarSyncState = "Sync failed",
                lastError = "HTTP $code while loading Cloudflare profile."
            )
            return@withLock SyncResult.Error("Could not fetch Cloudflare profile (HTTP $code). Local encrypted vault preserved.")
        }
        val profile = resp.optJSONObject("profile") ?: run {
            NexaPrefs.avatarSyncState = "Saved locally"
            _uiState.value = _uiState.value.copy(isRestoring = false, overallStatus = "Local only", avatarSyncState = "Saved locally")
            return@withLock SyncResult.OfflineOrDisabled("No Cloudflare profile found yet; local vault preserved.")
        }
        if (profile.optString("uid") != uid) {
            NexaPrefs.avatarSyncState = "Sync failed"
            _uiState.value = _uiState.value.copy(isRestoring = false, overallStatus = "Sync failed", avatarSyncState = "Sync failed", lastError = "Account ownership mismatch rejected.")
            return@withLock SyncResult.Error("Account ownership mismatch rejected.")
        }

        // Empty-response protection: never overwrite valid local data with blank defaults!
        profile.optString("firstName").takeIf { it.isNotBlank() }?.let { NexaPrefs.firstName = it }
        profile.optString("lastName").takeIf { it.isNotBlank() }?.let { NexaPrefs.lastName = it }
        val rebuiltName = listOf(NexaPrefs.firstName, NexaPrefs.lastName).filter { it.isNotBlank() }.joinToString(" ")
            .ifBlank { profile.optString("displayName") }
        if (rebuiltName.isNotBlank()) NexaPrefs.userName = rebuiltName
        profile.optString("language").takeIf { it in NexaPrefs.SUPPORTED_LANGUAGES }?.let { NexaPrefs.language = it }
        profile.optString("voiceGender").takeIf { it.isNotBlank() }?.let { NexaPrefs.voiceGender = if (it == "male") "male" else "female" }
        profile.optString("voicePreset").takeIf { it.isNotBlank() }?.let { NexaPrefs.voicePreset = it }
        NexaPrefs.cloudSyncVersion = profile.optInt("syncVersion", 1)
        catStatus[SyncCategory.PROFILE] = CategoryStatus.RESTORED

        var avatarRestoredFromCloud = false
        profile.optJSONObject("preferences")?.let { prefs ->
            prefs.optString("themeId").takeIf { it.isNotBlank() }?.let { NexaPrefs.themeId = it }
            if (prefs.has("orbColor")) NexaPrefs.orbColor = prefs.optLong("orbColor", NexaPrefs.orbColor)
            if (prefs.has("orbSecondaryColor")) NexaPrefs.orbSecondaryColor = prefs.optLong("orbSecondaryColor", NexaPrefs.orbSecondaryColor)
            if (prefs.has("autoCycle")) NexaPrefs.orbAutoCycle = prefs.optBoolean("autoCycle")
            if (prefs.has("bubbleAutoCloseMinutes")) NexaPrefs.bubbleAutoCloseMinutes = prefs.optInt("bubbleAutoCloseMinutes", 0)
            if (prefs.has("silenceTimeoutMs")) NexaPrefs.silenceTimeoutMs = prefs.optLong("silenceTimeoutMs", 3500L)
            if (prefs.has("headsetAutoRoute")) NexaPrefs.headsetAutoRoute = prefs.optBoolean("headsetAutoRoute", true)
            if (prefs.has("offlineSpeechOnly")) NexaPrefs.offlineSpeechOnly = prefs.optBoolean("offlineSpeechOnly", false)
            if (prefs.has("speakRemindersAloud")) NexaPrefs.speakRemindersAloud = prefs.optBoolean("speakRemindersAloud", true)
            if (prefs.has("continuousLearningEnabled")) NexaPrefs.continuousLearningEnabled = prefs.optBoolean("continuousLearningEnabled", true)
            if (prefs.has("silentTypeMode")) NexaPrefs.silentTypeMode = prefs.optBoolean("silentTypeMode", false)
            if (prefs.has("selectedAvatarId")) {
                val remoteAvatarId = prefs.optString("selectedAvatarId").trim()
                if (remoteAvatarId.isNotBlank()) {
                    // Valid IDs restore directly; unknown/corrupted IDs safely fall back to studio default (#25 Victor).
                    NexaPrefs.selectedAvatarId = ai.nexa.personal.core.NexaAvatarCatalog.resolveOrDefault(remoteAvatarId).id
                    avatarRestoredFromCloud = true
                }
            }
            if (prefs.has("avatarGlassPreset")) {
                val remotePreset = prefs.optString("avatarGlassPreset").trim()
                if (remotePreset.isNotBlank()) {
                    NexaPrefs.avatarGlassPreset = ai.nexa.personal.core.NexaAvatarCatalog.resolveGlassPreset(remotePreset).id
                }
            }
            prefs.optJSONArray("enabledLanguages")?.let { arr ->
                val set = buildSet {
                    for (i in 0 until arr.length()) {
                        val l = arr.optString(i)
                        if (l in NexaPrefs.SUPPORTED_LANGUAGES) add(l)
                    }
                }
                if (set.isNotEmpty()) NexaPrefs.enabledLanguages = set
            }
        }
        profile.optJSONObject("automationSettings")?.let { auto ->
            if (auto.has("heyNexaEnabled")) NexaPrefs.heyNexa = auto.optBoolean("heyNexaEnabled", false)
            if (auto.has("wakeSensitivity")) NexaPrefs.wakeSensitivity = if (auto.optString("wakeSensitivity") == "high") "high" else "normal"
            if (auto.has("bubbleEnabled")) NexaPrefs.bubbleOnHey = auto.optBoolean("bubbleEnabled", true)
            if (auto.has("showHeard")) NexaPrefs.showWhatNexaHeard = auto.optBoolean("showHeard", true)
            if (auto.has("notificationReading")) NexaPrefs.notificationReading = auto.optBoolean("notificationReading", false)
            if (auto.has("callAssistant")) NexaPrefs.callAssistant = auto.optBoolean("callAssistant", false)
            if (auto.has("screenReading")) NexaPrefs.screenReading = auto.optBoolean("screenReading", false)
            if (auto.has("screenControl")) NexaPrefs.screenControl = auto.optBoolean("screenControl", false)
            if (auto.has("visionHistoryConsent")) NexaPrefs.visionHistoryConsent = auto.optBoolean("visionHistoryConsent", false)
        }
        profile.optJSONObject("localBrainMeta")?.let { brain ->
            if (brain.has("localModelEnabled")) NexaPrefs.localModelEnabled = brain.optBoolean("localModelEnabled", false)
            if (brain.has("ollamaEnabled")) NexaPrefs.ollamaEnabled = brain.optBoolean("ollamaEnabled", false)
            brain.optString("ollamaBaseUrl").takeIf { it.isNotBlank() }?.let { NexaPrefs.ollamaBaseUrl = it }
            brain.optString("ollamaModel").takeIf { it.isNotBlank() }?.let { NexaPrefs.ollamaModel = it }
            brain.optString("remoteConfigUrl").takeIf { it.isNotBlank() }?.let { NexaPrefs.remoteConfigUrl = it }
            brain.optString("remoteLiveModel").takeIf { it.isNotBlank() }?.let { NexaPrefs.remoteLiveModel = it }
        }
        catStatus[SyncCategory.ASSISTANT_PREFS] = CategoryStatus.RESTORED

        profile.optJSONObject("recovery")?.let { rec ->
            if (rec.optBoolean("configured")) {
                NexaPrefs.recoverySaltB64 = rec.optString("salt")
                NexaPrefs.recoveryVerifierB64 = rec.optString("verifier")
                NexaPrefs.recoveryIvB64 = rec.optString("iv")
            }
        }

        val failures = mutableListOf<String>()

        // v1.1.6 Built-in AI Avatar restore (no binary download; legacy D1 user_avatars rows remain untouched).
        // If remote has no selectedAvatarId yet (new user or legacy custom DP user), keep valid local choice or flagship default.
        val resolvedAvatar = ai.nexa.personal.core.NexaAvatarCatalog.resolveOrDefault(NexaPrefs.selectedAvatarId).id
        NexaPrefs.selectedAvatarId = if (avatarRestoredFromCloud || NexaPrefs.selectedAvatarId.isNotBlank()) resolvedAvatar else ai.nexa.personal.core.NexaAvatarCatalog.DEFAULT_AVATAR_ID
        NexaPrefs.avatarSyncState = if (avatarRestoredFromCloud) "Synced to cloud" else "Saved locally"
        catStatus[SyncCategory.PROFILE_PHOTO] = CategoryStatus.RESTORED

        // Restore plugin states (56 plugins)
        val (plCode, plResp) = apiJson("GET", "/api/v1/account/plugins", null, token)
        if (plCode in 200..299 && plResp != null) {
            plResp.optJSONArray("plugins")?.takeIf { it.length() > 0 }?.let { arr ->
                val existing = NexaPluginStateStore.loadAll().toMutableMap()
                for (i in 0 until arr.length()) {
                    val p = arr.optJSONObject(i) ?: continue
                    val id = p.optString("pluginId")
                    if (id.isBlank()) continue
                    val prev = existing[id]
                    existing[id] = ai.nexa.personal.plugins.NexaPluginRuntimeState(
                        pluginId = id,
                        enabled = p.optBoolean("enabled", false),
                        lastStatus = runCatching { NexaPluginStatus.valueOf(p.optString("lastStatus", "ADD")) }.getOrDefault(NexaPluginStatus.ADD),
                        lastResultSummary = p.optString("lastResultSummary", prev?.lastResultSummary.orEmpty()),
                        lastExecutedAtMs = p.optLong("lastExecutedAt", prev?.lastExecutedAtMs ?: 0L)
                    )
                }
                NexaPluginStateStore.saveAll(existing)
            }
            catStatus[SyncCategory.PLUGINS] = CategoryStatus.RESTORED
        } else {
            catStatus[SyncCategory.PLUGINS] = CategoryStatus.FAILED
            failures += "plugins (HTTP $plCode)"
        }

        // Restore reminders (deduplicated; never wipe local on empty server response!)
        val (rmCode, remResp) = apiJson("GET", "/api/v1/account/reminders", null, token)
        if (rmCode in 200..299 && remResp != null) {
            remResp.optJSONArray("reminders")?.takeIf { it.length() > 0 }?.let { arr ->
                for (i in 0 until arr.length()) {
                    val r = arr.optJSONObject(i)?.optJSONObject("payload") ?: continue
                    NexaScheduledItem.fromJson(r)?.let { item ->
                        NexaAlarmStore.upsert(item)
                        if (item.enabled && item.triggerAtMillis > System.currentTimeMillis()) {
                            runCatching { NexaAlarmEngine.schedule(context, item) }
                        }
                    }
                }
            }
            catStatus[SyncCategory.REMINDERS] = CategoryStatus.RESTORED
        } else {
            catStatus[SyncCategory.REMINDERS] = CategoryStatus.FAILED
            failures += "reminders (HTTP $rmCode)"
        }

        // Restore workspace collections (todos, notes, expenses, shopping, learning, automation rules, plugin_config)
        val (wsCode, wsResp) = apiJson("GET", "/api/v1/account/workspace", null, token)
        if (wsCode in 200..299 && wsResp != null) {
            wsResp.optJSONArray("items")?.takeIf { it.length() > 0 }?.let { arr ->
                val todos = JSONArray()
                val notes = JSONArray()
                val expenses = JSONArray()
                val shopping = JSONArray()
                val learning = JSONArray()
                val rules = mutableListOf<String>()
                for (i in 0 until arr.length()) {
                    val entry = arr.optJSONObject(i) ?: continue
                    if (!entry.isNull("deletedAt") && entry.optLong("deletedAt", 0L) > 0L) continue
                    val payload = entry.optJSONObject("payload") ?: continue
                    when (entry.optString("collection")) {
                        "todo" -> todos.put(payload)
                        "note" -> notes.put(payload)
                        "expense" -> expenses.put(payload)
                        "shopping" -> shopping.put(payload)
                        "learning" -> learning.put(payload)
                        "automation_rule" -> payload.optString("encoded").takeIf { it.isNotBlank() }?.let { rules += it }
                        "plugin_config" -> when (entry.optString("itemId")) {
                            "automation_workflows" -> payload.optString("raw").takeIf { it.isNotBlank() }?.let { NexaPrefs.automationWorkflowsJson = it }
                            "notification_category_prefs" -> payload.optString("raw").takeIf { it.isNotBlank() }?.let { NexaPrefs.notificationCategoryPrefsJson = it }
                            "legacy_reminders" -> payload.optJSONArray("items")?.takeIf { it.length() > 0 }?.let { a ->
                                NexaPrefs.reminderList = buildList { for (j in 0 until a.length()) add(a.optString(j)) }.filter { it.isNotBlank() }
                            }
                            "legacy_reminder_schedules" -> payload.optJSONArray("items")?.takeIf { it.length() > 0 }?.let { a ->
                                NexaPrefs.reminderSchedules = buildList { for (j in 0 until a.length()) add(a.optString(j)) }.filter { it.isNotBlank() }
                            }
                            "routines" -> payload.optJSONArray("items")?.takeIf { it.length() > 0 }?.let { a ->
                                NexaPrefs.routineList = buildList { for (j in 0 until a.length()) add(a.optString(j)) }.filter { it.isNotBlank() }
                            }
                        }
                    }
                }
                if (todos.length() > 0) NexaPrefs.localTodosJson = todos.toString()
                if (notes.length() > 0) NexaPrefs.localNotesJson = notes.toString()
                if (expenses.length() > 0) NexaPrefs.localExpensesJson = expenses.toString()
                if (shopping.length() > 0) NexaPrefs.localShoppingJson = shopping.toString()
                if (learning.length() > 0) NexaPrefs.learningHistoryJson = learning.toString()
                if (rules.isNotEmpty()) NexaPrefs.smartRuleList = rules.distinct().takeLast(60)
            }
            listOf(
                SyncCategory.TODOS, SyncCategory.NOTES, SyncCategory.EXPENSES,
                SyncCategory.SHOPPING, SyncCategory.LEARNING, SyncCategory.AUTOMATION_RULES
            ).forEach { catStatus[it] = CategoryStatus.RESTORED }
        } else {
            listOf(
                SyncCategory.TODOS, SyncCategory.NOTES, SyncCategory.EXPENSES,
                SyncCategory.SHOPPING, SyncCategory.LEARNING, SyncCategory.AUTOMATION_RULES
            ).forEach { catStatus[it] = CategoryStatus.FAILED }
            failures += "workspace (HTTP $wsCode)"
        }

        // Restore encrypted API key masked metadata + auto-decrypt memories/keys via per-account DEK (AES-256-GCM-ENV-V2)
        // Legacy passphrase-encrypted records (`AES-256-GCM`) are preserved untouched and migrate seamlessly once unlocked.
        val pendingDelMems = loadStringSetPref(NexaPrefs.cloudDeletedMemoriesJson)
        val pendingDelKeys = loadStringSetPref(NexaPrefs.cloudDeletedApiKeysJson)
        val dekKey = ensureAccountDek(token, uid)

        val (kc, keyResp) = apiJson("GET", "/api/v1/account/api-keys", null, token)
        val keysArr = keyResp?.optJSONArray("keys") ?: JSONArray()
        val metaArr = JSONArray()
        for (i in 0 until keysArr.length()) {
            val k = keysArr.optJSONObject(i) ?: continue
            metaArr.put(
                JSONObject()
                    .put("id", k.optString("id"))
                    .put("provider", k.optString("provider"))
                    .put("keyLabel", k.optString("keyLabel"))
                    .put("maskedHint", k.optString("maskedHint"))
                    .put("algo", k.optString("algo", NexaCloudCrypto.ALGO_LEGACY_PASSPHRASE))
                    .put("selectedModel", k.optString("selectedModel"))
                    .put("status", k.optString("status"))
            )
        }
        if (metaArr.length() > 0) NexaPrefs.cloudApiKeysMetaJson = metaArr.toString()

        val pass = (passphraseOverride ?: activePassphrase).takeIf { it.length >= 6 }
        val recoveryConfigured = NexaPrefs.recoverySaltB64.isNotBlank() && NexaPrefs.recoveryVerifierB64.isNotBlank()
        val legacyKey: javax.crypto.SecretKey? = if (pass != null && recoveryConfigured) {
            val bundle = RecoveryBundle(NexaPrefs.recoverySaltB64, NexaPrefs.recoveryVerifierB64, NexaPrefs.recoveryIvB64, NexaCloudCrypto.DEFAULT_ITERATIONS)
            if (NexaCloudCrypto.verifyRecoveryPassphrase(pass, bundle)) {
                activePassphrase = pass
                NexaCloudCrypto.deriveKey(pass, NexaPrefs.recoverySaltB64)
            } else null
        } else null
        val wrongPassphrase = pass != null && recoveryConfigured && legacyKey == null

        var memDecryptedCount = 0
        var memLegacyLocked = 0
        var memNeedsDek = 0
        var memCorrupt = 0
        var memMigratedCount = 0
        var keysRestoredCount = 0
        var keyLegacyLocked = 0
        var keyNeedsDek = 0
        var keyCorrupt = 0
        var keyMigratedCount = 0
        var migrationUploadFailed = false

        // Always fetch encrypted memories so we can distinguish empty account vs v2 vs legacy ciphertext.
        val (mc, mResp) = apiJson("GET", "/api/v1/account/memories?limit=200", null, token)
        if (mc in 200..299 && mResp != null) {
            val roomMem = RoomBackedNexaMemory(context)
            val migratedMemories = JSONArray()
            mResp.optJSONArray("memories")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val m = arr.optJSONObject(i) ?: continue
                    val sourceKey = m.optString("sourceKey")
                    if (sourceKey.isBlank() || sourceKey in pendingDelMems) continue
                    val algo = m.optString("algo", NexaCloudCrypto.ALGO_LEGACY_PASSPHRASE)
                    val env = EncryptedEnvelope(m.optString("ciphertextB64"), m.optString("ivB64"), algo)
                    var plain: String? = null
                    if (algo == NexaCloudCrypto.ALGO_ENVELOPE_V2) {
                        if (dekKey == null) {
                            memNeedsDek++
                        } else {
                            plain = runCatching { NexaCloudCrypto.decryptEnvelopeV2(dekKey, env, uid) }.getOrNull()
                            if (plain == null) memCorrupt++
                        }
                    } else {
                        if (legacyKey == null) {
                            memLegacyLocked++
                        } else {
                            plain = runCatching { NexaCloudCrypto.decrypt(legacyKey, env) }.getOrNull()
                            if (plain == null) {
                                memCorrupt++
                            } else if (dekKey != null) {
                                // Verified round-trip re-encryption before migrating legacy -> v2
                                val v2Env = NexaCloudCrypto.encryptEnvelopeV2(dekKey, plain, uid)
                                val roundTripOk = runCatching {
                                    NexaCloudCrypto.decryptEnvelopeV2(dekKey, v2Env, uid) == plain
                                }.getOrDefault(false)
                                if (roundTripOk) {
                                    migratedMemories.put(
                                        JSONObject()
                                            .put("sourceKey", sourceKey)
                                            .put("kind", m.optString("kind", "fact"))
                                            .put("algo", NexaCloudCrypto.ALGO_ENVELOPE_V2)
                                            .put("ciphertextB64", v2Env.ciphertextB64)
                                            .put("ivB64", v2Env.ivB64)
                                            .put("revision", m.optInt("revision", 1) + 1)
                                    )
                                }
                            }
                        }
                    }
                    if (plain != null) {
                        if (sourceKey == "memory:text") {
                            NexaPrefs.memoryText = plain
                        } else if (m.optString("kind") == "fact") {
                            runCatching {
                                val obj = JSONObject(plain)
                                roomMem.rememberFact(obj.optString("title"), obj.optString("body"))
                            }
                        }
                        memDecryptedCount++
                    }
                }
            }
            if (migratedMemories.length() > 0) {
                val (migCode, migResp) = apiJson("POST", "/api/v1/account/memories/sync", JSONObject().put("items", migratedMemories), token)
                if (migCode in 200..299 && migResp?.optBoolean("ok") == true) {
                    memMigratedCount = migratedMemories.length()
                    NexaPrefs.cloudSyncVersion = migResp.optInt("syncVersion", NexaPrefs.cloudSyncVersion)
                } else {
                    migrationUploadFailed = true
                    failures += "memory-migration (HTTP $migCode)"
                }
            }
            catStatus[SyncCategory.MEMORIES] = when {
                memCorrupt > 0 -> {
                    failures += "memories (corrupted ciphertext: $memCorrupt)"
                    CategoryStatus.FAILED
                }
                memLegacyLocked > 0 || memNeedsDek > 0 -> CategoryStatus.LOCKED
                migrationUploadFailed -> CategoryStatus.FAILED
                else -> CategoryStatus.RESTORED
            }
        } else {
            catStatus[SyncCategory.MEMORIES] = CategoryStatus.FAILED
            failures += "memories (HTTP $mc)"
        }

        if (kc in 200..299 && keyResp != null) {
            for (i in 0 until keysArr.length()) {
                val k = keysArr.optJSONObject(i) ?: continue
                val provider = k.optString("provider").trim().lowercase()
                if (provider.isBlank() || provider in pendingDelKeys) continue
                val algo = k.optString("algo", NexaCloudCrypto.ALGO_LEGACY_PASSPHRASE)
                val env = EncryptedEnvelope(k.optString("ciphertextB64"), k.optString("ivB64"), algo)
                var plainKey: String? = null
                var shouldMigrateToV2 = false
                if (algo == NexaCloudCrypto.ALGO_ENVELOPE_V2) {
                    if (dekKey == null) {
                        keyNeedsDek++
                    } else {
                        plainKey = runCatching { NexaCloudCrypto.decryptEnvelopeV2(dekKey, env, uid) }.getOrNull()
                        if (plainKey == null) keyCorrupt++
                    }
                } else {
                    if (legacyKey == null) {
                        keyLegacyLocked++
                    } else {
                        plainKey = runCatching { NexaCloudCrypto.decrypt(legacyKey, env) }.getOrNull()
                        if (plainKey == null) keyCorrupt++
                        else if (dekKey != null) shouldMigrateToV2 = true
                    }
                }
                if (plainKey != null) {
                    if (provider == "gemini") {
                        NexaPrefs.geminiKey = plainKey
                        k.optString("selectedModel").takeIf { it.isNotBlank() }?.let { NexaPrefs.remoteLiveModel = it }
                        keysRestoredCount++
                    }
                    if (shouldMigrateToV2 && dekKey != null) {
                        val v2Env = NexaCloudCrypto.encryptEnvelopeV2(dekKey, plainKey, uid)
                        val roundTripOk = runCatching {
                            NexaCloudCrypto.decryptEnvelopeV2(dekKey, v2Env, uid) == plainKey
                        }.getOrDefault(false)
                        if (roundTripOk) {
                            val body = JSONObject()
                                .put("provider", provider)
                                .put("keyLabel", k.optString("keyLabel", "default"))
                                .put("algo", NexaCloudCrypto.ALGO_ENVELOPE_V2)
                                .put("maskedHint", NexaCloudCrypto.maskSecret(plainKey))
                                .put("ciphertextB64", v2Env.ciphertextB64)
                                .put("ivB64", v2Env.ivB64)
                                .put("selectedModel", k.optString("selectedModel", NexaPrefs.remoteLiveModel))
                            val (migKc, migKResp) = apiJson("PUT", "/api/v1/account/api-keys", body, token)
                            if (migKc in 200..299 && migKResp?.optBoolean("ok") == true) {
                                keyMigratedCount++
                                NexaPrefs.cloudSyncVersion = migKResp.optInt("syncVersion", NexaPrefs.cloudSyncVersion)
                            } else {
                                migrationUploadFailed = true
                                failures += "api-key-migration (HTTP $migKc)"
                            }
                        }
                    }
                }
            }
            catStatus[SyncCategory.API_KEYS] = when {
                keyCorrupt > 0 -> {
                    failures += "api-keys (corrupted ciphertext: $keyCorrupt)"
                    CategoryStatus.FAILED
                }
                keyLegacyLocked > 0 || keyNeedsDek > 0 -> CategoryStatus.LOCKED
                migrationUploadFailed -> CategoryStatus.FAILED
                else -> CategoryStatus.RESTORED
            }
        } else {
            catStatus[SyncCategory.API_KEYS] = CategoryStatus.FAILED
            failures += "api-keys (HTTP $kc)"
        }

        val totalLegacyLocked = memLegacyLocked + keyLegacyLocked
        val totalNeedsDek = memNeedsDek + keyNeedsDek
        val totalCorrupt = memCorrupt + keyCorrupt
        val legacyPending = totalLegacyLocked > 0 || migrationUploadFailed
        NexaPrefs.legacyMigrationPending = legacyPending

        val details = buildList {
            if (memDecryptedCount > 0) add("$memDecryptedCount memory item(s)")
            if (keysRestoredCount > 0) add("API key restored")
            if (memMigratedCount + keyMigratedCount > 0) add("migrated ${memMigratedCount + keyMigratedCount} legacy item(s)")
            if (totalLegacyLocked > 0) add("$totalLegacyLocked legacy item(s) awaiting passphrase")
            if (totalNeedsDek > 0) add("$totalNeedsDek item(s) awaiting Worker automatic recovery key")
            if (totalCorrupt > 0) add("$totalCorrupt corrupted ciphertext item(s) preserved")
            if (wrongPassphrase) add("incorrect legacy passphrase")
        }
        val decryptedNote = if (details.isNotEmpty()) " (${details.joinToString(", ")})" else ""

        val now = System.currentTimeMillis()
        NexaPrefs.cloudSyncEnabled = true
        NexaPrefs.cloudLastRestoreAt = now
        NexaPrefs.cloudLastRestoredUid = uid
        val finalStatus = when {
            totalCorrupt > 0 -> "Corrupted ciphertext detected"
            failures.isNotEmpty() -> "Partially saved"
            totalLegacyLocked > 0 || wrongPassphrase -> "Legacy recovery required"
            totalNeedsDek > 0 -> "Restore pending"
            else -> "Restored successfully"
        }
        NexaPrefs.cloudSyncStatus = finalStatus
        saveManifest(catStatus, NexaPrefs.cloudSyncVersion, NexaPrefs.lastCloudSyncAt, now)
        NexaAccountVault.saveAccountSnapshot(uid, context)
        val nextRev = _uiState.value.restoreRevision + 1
        _uiState.value = _uiState.value.copy(
            isRestoring = false,
            overallStatus = finalStatus,
            syncVersion = NexaPrefs.cloudSyncVersion,
            pendingChanges = NexaPrefs.cloudPendingChanges,
            lastUploadedAtMs = NexaPrefs.lastCloudSyncAt,
            lastRestoredAtMs = now,
            automaticRecoveryEnabled = dekKey != null,
            legacyMigrationPending = legacyPending,
            selectedAvatarId = NexaPrefs.selectedAvatarId,
            avatarGlassPreset = NexaPrefs.avatarGlassPreset,
            avatarSyncState = NexaPrefs.avatarSyncState,
            missingPassphraseWarning = legacyPending || totalNeedsDek > 0,
            restoreRevision = nextRev,
            lastError = if (failures.isNotEmpty()) "Failed: ${failures.joinToString(", ")}" else "",
            categories = catStatus
        )
        NexaAuthManager.notifySyncSuccess(now, "$finalStatus at ${NexaAuthManager.formatSyncTime(now)}")
        if (totalCorrupt > 0 || failures.isNotEmpty()) {
            SyncResult.Error("Restore completed with issues$decryptedNote: ${failures.joinToString(", ")}. Existing data preserved.")
        } else {
            SyncResult.Success("Restored profile, photo, plugins, reminders & workspace from Cloudflare D1$decryptedNote.", now)
        }
    }

    /** Uploads an image (max 5 MiB) as 512 KiB binary chunks to Cloudflare D1 with SHA-256 verification. */
    suspend fun uploadAvatarFileChunked(context: Context, file: File): Result<String> = withContext(Dispatchers.IO) {
        if (!file.isFile || file.length() <= 0L) return@withContext Result.failure(IllegalArgumentException("Avatar file missing."))
        val token = getFreshToken() ?: return@withContext Result.failure(IllegalStateException("Not authenticated."))
        var bytes = file.readBytes()
        var mime = detectMime(bytes)
        if (bytes.size > MAX_AVATAR_BYTES || mime == null) {
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?: return@withContext Result.failure(IllegalArgumentException("Unsupported image format (JPEG/PNG/WEBP only)."))
            val scale = minOf(1f, 1024f / maxOf(bmp.width, bmp.height).coerceAtLeast(1))
            val resized = Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true)
            val baos = ByteArrayOutputStream()
            resized.compress(Bitmap.CompressFormat.JPEG, 85, baos)
            bytes = baos.toByteArray()
            mime = "image/jpeg"
        }
        if (bytes.size > MAX_AVATAR_BYTES) {
            return@withContext Result.failure(IllegalArgumentException("Avatar exceeds maximum 5 MiB limit."))
        }
        val sha = sha256Hex(bytes)
        val initBody = JSONObject()
            .put("mimeType", mime)
            .put("byteSize", bytes.size)
            .put("chunkSize", AVATAR_CHUNK_SIZE)
            .put("sha256", sha)
        val (ic, iResp) = apiJson("POST", "/api/v1/account/avatar/init", initBody, token)
        if (ic !in 200..299 || iResp?.optBoolean("ok") != true) {
            return@withContext Result.failure(IllegalStateException("Avatar init failed (HTTP $ic)."))
        }
        val avatarId = iResp.optString("avatarId")
        val chunkCount = iResp.optInt("chunkCount")
        for (i in 0 until chunkCount) {
            val start = i * AVATAR_CHUNK_SIZE
            val end = minOf(bytes.size, start + AVATAR_CHUNK_SIZE)
            val chunk = bytes.copyOfRange(start, end)
            val req = Request.Builder()
                .url("${baseUrl()}/api/v1/account/avatar/$avatarId/chunk/$i")
                .header("Authorization", "Bearer $token")
                .put(chunk.toRequestBody(octetMedia))
                .build()
            val ok = http.newCall(req).execute().use { it.isSuccessful }
            if (!ok) {
                return@withContext Result.failure(IllegalStateException("Avatar chunk $i upload failed; previous avatar preserved."))
            }
        }
        val (fc, fResp) = apiJson("POST", "/api/v1/account/avatar/$avatarId/finalize", JSONObject(), token)
        if (fc !in 200..299 || fResp?.optBoolean("ok") != true) {
            return@withContext Result.failure(IllegalStateException("Avatar integrity verification failed (HTTP $fc)."))
        }
        NexaPrefs.activeAvatarId = avatarId
        NexaPrefs.activeAvatarSha256 = sha
        Result.success("Uploaded avatar (${bytes.size} bytes, SHA-256 verified) to Cloudflare D1.")
    }

    private suspend fun downloadActiveAvatar(context: Context, token: String, avatarId: String): Boolean = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("${baseUrl()}/api/v1/account/avatar")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        runCatching {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use false
                val bytes = resp.body?.bytes() ?: return@use false
                val expectedSha = resp.header("X-Avatar-Sha256").orEmpty()
                val actualSha = sha256Hex(bytes)
                if (expectedSha.isNotBlank() && actualSha != expectedSha) return@use false
                val dir = File(context.filesDir, "profile").apply { mkdirs() }
                val target = File(dir, "avatar_cf_${System.currentTimeMillis()}.bin")
                target.writeBytes(bytes)
                // Store valid file:// URI so Android ContentResolver always loads it!
                NexaPrefs.profilePhotoUri = Uri.fromFile(target).toString()
                NexaPrefs.activeAvatarId = avatarId
                NexaPrefs.activeAvatarSha256 = expectedSha.ifBlank { actualSha }
                NexaPrefs.activeAvatarLocalHash = actualSha
                true
            }
        }.getOrDefault(false)
    }

    suspend fun deleteAvatar(context: Context): Result<Unit> {
        val (code, _) = apiJson("DELETE", "/api/v1/account/avatar")
        if (code !in 200..299 && code != 404) return Result.failure(IllegalStateException("Delete avatar failed (HTTP $code)."))
        NexaPrefs.activeAvatarId = ""
        NexaPrefs.activeAvatarSha256 = ""
        NexaPrefs.activeAvatarLocalHash = ""
        NexaPrefs.profilePhotoUri.takeIf { it.isNotBlank() }?.let { raw ->
            runCatching {
                val p = if (raw.startsWith("file://")) Uri.parse(raw).path else raw
                if (!p.isNullOrBlank()) File(p).delete()
            }
        }
        NexaPrefs.profilePhotoUri = ""
        refreshUiStateFromPrefs()
        return Result.success(Unit)
    }

    suspend fun exportAccountData(): Result<String> {
        val (code, resp) = apiJson("GET", "/api/v1/account/export")
        return if (code in 200..299 && resp != null) Result.success(resp.toString(2))
        else Result.failure(IllegalStateException("Export failed (HTTP $code)."))
    }

    suspend fun deleteUserCloudData(context: Context, uid: String): Result<Unit> {
        if (!NexaAuthManager.isFirebaseConfigured(context) || uid.isBlank()) return Result.success(Unit)
        val (code, _) = apiJson("DELETE", "/api/v1/account/data", JSONObject().put("confirm", "DELETE_MY_DATA"))
        if (code in 200..299) {
            NexaAccountVault.deleteAccountSnapshot(uid)
            return Result.success(Unit)
        }
        return Result.failure(IllegalStateException("Cloudflare account deletion failed (HTTP $code)."))
    }

    suspend fun clearAccountLocalState(context: Context) {
        activePassphrase = ""
        NexaAccountVault.wipeActiveWorkingState(context, cancelAlarms = true)
        _uiState.value = AccountSyncUiState()
    }

    private fun detectMime(bytes: ByteArray): String? {
        if (bytes.size < 12) return null
        if (bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte() && bytes[2] == 0xff.toByte()) return "image/jpeg"
        if (bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4e.toByte() && bytes[3] == 0x47.toByte()) return "image/png"
        if (bytes[0] == 0x52.toByte() && bytes[1] == 0x49.toByte() && bytes[2] == 0x46.toByte() && bytes[3] == 0x46.toByte() &&
            bytes[8] == 0x57.toByte() && bytes[9] == 0x45.toByte() && bytes[10] == 0x42.toByte() && bytes[11] == 0x50.toByte()
        ) return "image/webp"
        return null
    }
}
