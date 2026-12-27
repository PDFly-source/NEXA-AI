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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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

/**
 * Canonical Cloudflare Worker + D1 Account Persistence Client for NEXA ONE v1.1.5.
 *
 * Architecture Invariants:
 * - Firebase Auth is used ONLY for identity & ID token issuance.
 * - Zero Firestore user-data storage, zero Firebase Storage, zero Cloudflare R2.
 * - Avatars up to 5 MiB are stored as 512 KiB binary D1 BLOB chunks with SHA-256 verification.
 * - Private memories and API keys are encrypted client-side via NexaCloudCrypto using a
 *   user-controlled recovery passphrase (never uploaded plaintext, never hardcoded key).
 * - Every account also maintains an encrypted local per-UID vault snapshot via NexaAccountVault
 *   so switching accounts (A -> B -> A) NEVER destroys Account A's unsynced local state.
 */
object NexaCloudAccountSync {
    const val MAX_AVATAR_BYTES = 5 * 1024 * 1024
    const val AVATAR_CHUNK_SIZE = 512 * 1024

    private val syncMutex = Mutex()
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val octetMedia = "application/octet-stream".toMediaType()
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var activePassphrase: String = ""

    fun unlockRecoveryInMemory(passphrase: String) {
        activePassphrase = passphrase
    }

    fun lockRecoveryInMemory() {
        activePassphrase = ""
    }

    fun isRecoveryUnlocked(): Boolean = activePassphrase.length >= 6

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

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

    /** Marks current account dirty and snapshots immediately into the encrypted per-UID vault. */
    fun markDirtyAndSaveVault(context: Context) {
        val uid = NexaAuthManager.currentUser(context)?.uid ?: NexaPrefs.lastAuthenticatedUid
        if (uid.isNotBlank()) {
            NexaPrefs.lastAuthenticatedUid = uid
            NexaPrefs.cloudPendingChanges = NexaPrefs.cloudPendingChanges + 1
            if (NexaPrefs.cloudSyncStatus == "Saved in Cloudflare") {
                NexaPrefs.cloudSyncStatus = "Sync pending"
            }
            NexaAccountVault.saveAccountSnapshot(uid, context)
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

    suspend fun setupRecoveryPassphrase(passphrase: String): Result<String> {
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
        return Result.success("Recovery passphrase saved in Cloudflare metadata (passphrase itself never uploaded).")
    }

    private fun buildWorkspaceSyncItems(revision: Int): JSONArray {
        val out = JSONArray()
        fun appendArray(collection: String, rawJson: String, idKey: String = "id") {
            val arr = runCatching { JSONArray(rawJson.ifBlank { "[]" }) }.getOrDefault(JSONArray())
            for (i in 0 until minOf(arr.length(), 100)) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString(idKey).ifBlank { o.optString("item").ifBlank { "$collection-$i" } }.take(100)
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
        NexaPrefs.smartRuleList.take(50).forEachIndexed { idx, encoded ->
            out.put(
                JSONObject()
                    .put("collection", "automation_rule")
                    .put("itemId", "rule-$idx-${encoded.hashCode()}")
                    .put("revision", revision.coerceAtLeast(1))
                    .put("payload", JSONObject().put("encoded", encoded))
            )
        }
        return out
    }

    suspend fun syncNow(context: Context, passphraseOverride: String? = null): SyncResult = syncMutex.withLock {
        if (!NexaAuthManager.isFirebaseConfigured(context)) {
            return@withLock SyncResult.Error(NexaAuthManager.MISSING_FIREBASE_MSG)
        }
        val user = NexaAuthManager.currentUser(context)
        if (user == null || user.isAnonymous) {
            return@withLock SyncResult.OfflineOrDisabled("Sign in to sync your account with Cloudflare D1.")
        }
        // Always persist locally into the encrypted per-UID vault first so data is never lost!
        NexaPrefs.lastAuthenticatedUid = user.uid
        NexaAccountVault.saveAccountSnapshot(user.uid, context)

        val token = getFreshToken() ?: run {
            NexaPrefs.cloudSyncStatus = "Sync pending"
            return@withLock SyncResult.Error("Firebase ID token unavailable; data preserved in local vault.")
        }
        NexaPrefs.cloudSyncStatus = "Sync pending"

        val now = System.currentTimeMillis()
        val profileBody = JSONObject()
            .put("firstName", NexaPrefs.firstName)
            .put("lastName", NexaPrefs.lastName)
            .put("displayName", listOf(NexaPrefs.firstName, NexaPrefs.lastName).filter { it.isNotBlank() }.joinToString(" "))
            .put("language", NexaPrefs.language)
            .put("voiceGender", NexaPrefs.voiceGender)
            .put("voicePreset", NexaPrefs.voicePreset)
            .put("timezone", TimeZone.getDefault().id)
            .put(
                "preferences",
                JSONObject()
                    .put("themeId", NexaPrefs.themeId)
                    .put("autoCycle", NexaPrefs.orbAutoCycle)
                    .put("enabledLanguages", JSONArray(NexaPrefs.enabledLanguages.toList().sorted()))
                    .put("silenceTimeoutMs", NexaPrefs.silenceTimeoutMs)
                    .put("headsetAutoRoute", NexaPrefs.headsetAutoRoute)
                    .put("offlineSpeechOnly", NexaPrefs.offlineSpeechOnly)
                    .put("speakRemindersAloud", NexaPrefs.speakRemindersAloud)
            )
            .put(
                "automationSettings",
                JSONObject()
                    .put("heyNexaEnabled", NexaPrefs.heyNexa)
                    .put("wakeSensitivity", NexaPrefs.wakeSensitivity)
                    .put("bubbleEnabled", NexaPrefs.bubbleOnHey)
                    .put("showHeard", NexaPrefs.showWhatNexaHeard)
                    .put("notificationReading", NexaPrefs.notificationReading)
            )
            .put(
                "localBrainMeta",
                JSONObject()
                    .put("localModelEnabled", NexaPrefs.localModelEnabled)
                    .put("ollamaEnabled", NexaPrefs.ollamaEnabled)
                    .put("ollamaModel", NexaPrefs.ollamaModel)
            )

        val (profCode, profResp) = apiJson("PUT", "/api/v1/account/profile", profileBody, token)
        if (profCode !in 200..299 || profResp?.optBoolean("ok") != true) {
            NexaPrefs.cloudSyncStatus = "Sync failed"
            NexaAccountVault.saveAccountSnapshot(user.uid, context)
            val reason = if (profCode == 404) {
                "Cloudflare account API unavailable (HTTP 404 — v1.1.5 Worker/D1 migration not deployed yet). Saved safely in local encrypted account vault."
            } else {
                "Cloudflare profile sync failed (HTTP $profCode). Saved safely in local encrypted account vault."
            }
            return@withLock SyncResult.Error(reason)
        }
        var latestVersion = profResp.optInt("syncVersion", NexaPrefs.cloudSyncVersion)
        val failures = mutableListOf<String>()

        // Sync plugin states (strict status check!)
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
            } else {
                failures += "plugins (HTTP $plCode)"
            }
        }

        // Sync reminder backups (strict status check!)
        val remArr = JSONArray()
        NexaAlarmStore.listAll().take(100).forEach { item ->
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
            } else {
                failures += "reminders (HTTP $rmCode)"
            }
        }

        // Sync workspace collections (todos, notes, expenses, shopping, learning, automation rules)
        val wsArr = buildWorkspaceSyncItems(latestVersion + 1)
        if (wsArr.length() > 0) {
            val (wsCode, wsResp) = apiJson("PUT", "/api/v1/account/workspace", JSONObject().put("items", wsArr), token)
            if (wsCode in 200..299 && wsResp?.optBoolean("ok") == true) {
                latestVersion = wsResp.optInt("syncVersion", latestVersion)
            } else {
                failures += "workspace (HTTP $wsCode)"
            }
        }

        // Upload avatar via chunked D1 BLOB storage if present locally and not yet uploaded
        if (NexaPrefs.profilePhotoUri.isNotBlank() && NexaPrefs.activeAvatarId.isBlank()) {
            val rawUri = NexaPrefs.profilePhotoUri
            val avRes = if (rawUri.startsWith("content://") || rawUri.startsWith("file://")) {
                uploadAvatarUriChunked(context, Uri.parse(rawUri))
            } else if (File(rawUri).isFile) {
                uploadAvatarFileChunked(context, File(rawUri))
            } else null
            if (avRes?.isFailure == true) failures += "avatar"
        }

        // Encrypt & sync private memories + API key ONLY when recovery passphrase is unlocked
        val pass = (passphraseOverride ?: activePassphrase).takeIf { it.length >= 6 }
        var memSyncedNote = ""
        if (pass != null && NexaPrefs.recoverySaltB64.isNotBlank()) {
            val key = NexaCloudCrypto.deriveKey(pass, NexaPrefs.recoverySaltB64)
            val memItems = JSONArray()
            if (NexaPrefs.memoryText.isNotBlank()) {
                val env = NexaCloudCrypto.encrypt(key, NexaPrefs.memoryText.take(4000))
                memItems.put(
                    JSONObject()
                        .put("sourceKey", "memory:text")
                        .put("kind", "text")
                        .put("ciphertextB64", env.ciphertextB64)
                        .put("ivB64", env.ivB64)
                        .put("revision", latestVersion + 1)
                )
            }
            val facts = runCatching { MemoryRoomDatabase.get(context).memoryDao().recentDocuments(50).filter { it.kind == "fact" } }.getOrDefault(emptyList())
            facts.forEach { doc ->
                val env = NexaCloudCrypto.encrypt(key, JSONObject().put("title", doc.title).put("body", doc.body).toString())
                memItems.put(
                    JSONObject()
                        .put("sourceKey", doc.sourceKey)
                        .put("kind", "fact")
                        .put("ciphertextB64", env.ciphertextB64)
                        .put("ivB64", env.ivB64)
                        .put("revision", latestVersion + 1)
                )
            }
            if (memItems.length() > 0) {
                val (mc, mResp) = apiJson("POST", "/api/v1/account/memories/sync", JSONObject().put("items", memItems), token)
                if (mc in 200..299 && mResp?.optBoolean("ok") == true) {
                    latestVersion = mResp.optInt("syncVersion", latestVersion)
                    memSyncedNote = " + ${memItems.length()} encrypted memory item(s)"
                } else {
                    failures += "memories (HTTP $mc)"
                }
            }
            if (NexaPrefs.geminiKey.isNotBlank()) {
                val env = NexaCloudCrypto.encrypt(key, NexaPrefs.geminiKey)
                val body = JSONObject()
                    .put("provider", "gemini")
                    .put("keyLabel", "default")
                    .put("maskedHint", NexaCloudCrypto.maskSecret(NexaPrefs.geminiKey))
                    .put("ciphertextB64", env.ciphertextB64)
                    .put("ivB64", env.ivB64)
                    .put("selectedModel", NexaPrefs.remoteLiveModel)
                val (kc, kResp) = apiJson("PUT", "/api/v1/account/api-keys", body, token)
                if (kc !in 200..299 || kResp?.optBoolean("ok") != true) {
                    failures += "api-keys (HTTP $kc)"
                }
            }
        } else {
            memSyncedNote = " (memories/API keys stay in encrypted local vault until recovery passphrase is unlocked)"
        }

        NexaPrefs.cloudSyncVersion = latestVersion
        NexaPrefs.cloudSyncEnabled = true
        if (failures.isNotEmpty()) {
            NexaPrefs.cloudSyncStatus = "Sync partial"
            NexaAccountVault.saveAccountSnapshot(user.uid, context)
            return@withLock SyncResult.Error("Partial sync — failed: ${failures.joinToString(", ")}. Local vault preserved.")
        }
        NexaPrefs.cloudPendingChanges = 0
        NexaPrefs.cloudSyncStatus = "Saved in Cloudflare"
        NexaAccountVault.saveAccountSnapshot(user.uid, context)
        NexaAuthManager.notifySyncSuccess(now, "Saved in Cloudflare at ${NexaAuthManager.formatSyncTime(now)}")
        SyncResult.Success("Synced profile, prefs, plugins, workspace & reminders to Cloudflare D1$memSyncedNote.", now)
    }

    suspend fun restoreFromCloud(
        context: Context,
        forceOnSignIn: Boolean = false,
        passphraseOverride: String? = null
    ): SyncResult = syncMutex.withLock {
        val uid = NexaAuthManager.currentUser(context)?.uid.orEmpty()
        if (!NexaAuthManager.isFirebaseConfigured(context) || uid.isBlank()) {
            return@withLock SyncResult.OfflineOrDisabled("Sign in to restore your Cloudflare account data.")
        }
        // Safe account switch: ALWAYS snapshot previous UID before clearing working state,
        // and immediately restore new UID's local encrypted vault so A -> B -> A never loses data!
        val prevUid = NexaPrefs.lastAuthenticatedUid
        if (prevUid != uid) {
            NexaAccountVault.switchActiveAccount(prevUid, uid, context)
        } else if (NexaPrefs.firstName.isBlank() && NexaPrefs.memoryText.isBlank()) {
            NexaAccountVault.restoreAccountSnapshot(uid, context)
        }

        val token = getFreshToken() ?: return@withLock SyncResult.Error("Firebase ID token unavailable; local vault kept.")
        val (code, resp) = apiJson("GET", "/api/v1/account/profile", null, token)
        if (code !in 200..299 || resp?.optBoolean("ok") != true) {
            NexaPrefs.cloudSyncStatus = if (code == 404) "Local vault only" else "Sync pending"
            return@withLock SyncResult.Error("Could not fetch Cloudflare profile (HTTP $code). Local encrypted vault preserved.")
        }
        val profile = resp.optJSONObject("profile") ?: return@withLock SyncResult.OfflineOrDisabled("No Cloudflare profile found yet; local vault preserved.")
        if (profile.optString("uid") != uid) {
            return@withLock SyncResult.Error("Account ownership mismatch rejected.")
        }

        // Empty-response protection: never overwrite valid local data with blank defaults!
        profile.optString("firstName").takeIf { it.isNotBlank() }?.let { NexaPrefs.firstName = it }
        profile.optString("lastName").takeIf { it.isNotBlank() }?.let { NexaPrefs.lastName = it }
        profile.optString("language").takeIf { it in NexaPrefs.SUPPORTED_LANGUAGES }?.let { NexaPrefs.language = it }
        profile.optString("voiceGender").takeIf { it.isNotBlank() }?.let { NexaPrefs.voiceGender = if (it == "male") "male" else "female" }
        profile.optString("voicePreset").takeIf { it.isNotBlank() }?.let { NexaPrefs.voicePreset = it }
        NexaPrefs.cloudSyncVersion = profile.optInt("syncVersion", 1)

        profile.optJSONObject("preferences")?.let { prefs ->
            prefs.optString("themeId").takeIf { it.isNotBlank() }?.let { NexaPrefs.themeId = it }
            if (prefs.has("autoCycle")) NexaPrefs.orbAutoCycle = prefs.optBoolean("autoCycle")
            if (prefs.has("silenceTimeoutMs")) NexaPrefs.silenceTimeoutMs = prefs.optLong("silenceTimeoutMs", 3500L)
            if (prefs.has("headsetAutoRoute")) NexaPrefs.headsetAutoRoute = prefs.optBoolean("headsetAutoRoute", true)
            if (prefs.has("offlineSpeechOnly")) NexaPrefs.offlineSpeechOnly = prefs.optBoolean("offlineSpeechOnly", false)
            if (prefs.has("speakRemindersAloud")) NexaPrefs.speakRemindersAloud = prefs.optBoolean("speakRemindersAloud", true)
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
            if (auto.has("wakeSensitivity")) NexaPrefs.wakeSensitivity = if (auto.optString("wakeSensitivity") == "high") "high" else "normal"
            if (auto.has("showHeard")) NexaPrefs.showWhatNexaHeard = auto.optBoolean("showHeard", true)
            if (auto.has("notificationReading")) NexaPrefs.notificationReading = auto.optBoolean("notificationReading", false)
        }
        profile.optJSONObject("recovery")?.let { rec ->
            if (rec.optBoolean("configured")) {
                NexaPrefs.recoverySaltB64 = rec.optString("salt")
                NexaPrefs.recoveryVerifierB64 = rec.optString("verifier")
                NexaPrefs.recoveryIvB64 = rec.optString("iv")
            }
        }

        // Restore avatar from chunked D1 BLOB storage
        profile.optJSONObject("avatar")?.let { av ->
            val avId = av.optString("id")
            if (avId.isNotBlank() && (NexaPrefs.profilePhotoUri.isBlank() || !File(NexaPrefs.profilePhotoUri).exists() || NexaPrefs.activeAvatarId != avId)) {
                downloadActiveAvatar(context, token, avId)
            }
        }

        // Restore plugin states
        val (_, plResp) = apiJson("GET", "/api/v1/account/plugins", null, token)
        plResp?.optJSONArray("plugins")?.let { arr ->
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

        // Restore reminders (never wipe local reminders on empty server response!)
        val (_, remResp) = apiJson("GET", "/api/v1/account/reminders", null, token)
        remResp?.optJSONArray("reminders")?.takeIf { it.length() > 0 }?.let { arr ->
            for (i in 0 until arr.length()) {
                val r = arr.optJSONObject(i)?.optJSONObject("payload") ?: continue
                NexaScheduledItem.fromJson(r)?.let { item ->
                    NexaAlarmStore.upsert(item)
                    if (item.enabled && item.triggerAtMillis > System.currentTimeMillis()) {
                        NexaAlarmEngine.schedule(context, item)
                    }
                }
            }
        }

        // Restore workspace collections (todos, notes, expenses, shopping, learning, automation rules)
        val (_, wsResp) = apiJson("GET", "/api/v1/account/workspace", null, token)
        wsResp?.optJSONArray("items")?.takeIf { it.length() > 0 }?.let { arr ->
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
                }
            }
            if (todos.length() > 0) NexaPrefs.localTodosJson = todos.toString()
            if (notes.length() > 0) NexaPrefs.localNotesJson = notes.toString()
            if (expenses.length() > 0) NexaPrefs.localExpensesJson = expenses.toString()
            if (shopping.length() > 0) NexaPrefs.localShoppingJson = shopping.toString()
            if (learning.length() > 0) NexaPrefs.learningHistoryJson = learning.toString()
            if (rules.isNotEmpty()) NexaPrefs.smartRuleList = rules.distinct().takeLast(30)
        }

        // Restore encrypted API key masked metadata + decrypt memories/keys if passphrase is unlocked
        val (_, keyResp) = apiJson("GET", "/api/v1/account/api-keys", null, token)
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
                    .put("selectedModel", k.optString("selectedModel"))
                    .put("status", k.optString("status"))
            )
        }
        if (metaArr.length() > 0) NexaPrefs.cloudApiKeysMetaJson = metaArr.toString()

        val pass = (passphraseOverride ?: activePassphrase).takeIf { it.length >= 6 }
        var decryptedNote = ""
        if (pass != null && NexaPrefs.recoverySaltB64.isNotBlank() && NexaPrefs.recoveryVerifierB64.isNotBlank()) {
            val bundle = RecoveryBundle(NexaPrefs.recoverySaltB64, NexaPrefs.recoveryVerifierB64, NexaPrefs.recoveryIvB64, NexaCloudCrypto.DEFAULT_ITERATIONS)
            if (NexaCloudCrypto.verifyRecoveryPassphrase(pass, bundle)) {
                val key = NexaCloudCrypto.deriveKey(pass, NexaPrefs.recoverySaltB64)
                val (_, mResp) = apiJson("GET", "/api/v1/account/memories", null, token)
                val roomMem = RoomBackedNexaMemory(context)
                mResp?.optJSONArray("memories")?.let { arr ->
                    var count = 0
                    for (i in 0 until arr.length()) {
                        val m = arr.optJSONObject(i) ?: continue
                        val plain = runCatching {
                            NexaCloudCrypto.decrypt(key, EncryptedEnvelope(m.optString("ciphertextB64"), m.optString("ivB64")))
                        }.getOrNull() ?: continue
                        if (m.optString("sourceKey") == "memory:text") {
                            NexaPrefs.memoryText = plain
                        } else if (m.optString("kind") == "fact") {
                            runCatching {
                                val obj = JSONObject(plain)
                                roomMem.rememberFact(obj.optString("title"), obj.optString("body"))
                            }
                        }
                        count++
                    }
                    decryptedNote = " + $count decrypted memory item(s)"
                }
                for (i in 0 until keysArr.length()) {
                    val k = keysArr.optJSONObject(i) ?: continue
                    if (k.optString("provider") == "gemini") {
                        runCatching {
                            NexaCloudCrypto.decrypt(key, EncryptedEnvelope(k.optString("ciphertextB64"), k.optString("ivB64")))
                        }.getOrNull()?.let { plainKey -> NexaPrefs.geminiKey = plainKey }
                    }
                }
                activePassphrase = pass
            } else {
                decryptedNote = " (wrong recovery passphrase: encrypted memories/keys kept locked)"
            }
        } else if (NexaPrefs.recoveryVerifierB64.isNotBlank()) {
            decryptedNote = " (enter recovery passphrase to restore encrypted memories/API keys)"
        }

        val now = System.currentTimeMillis()
        NexaPrefs.cloudSyncEnabled = true
        NexaPrefs.cloudSyncStatus = "Restored successfully"
        NexaAccountVault.saveAccountSnapshot(uid, context)
        NexaAuthManager.notifySyncSuccess(now, "Restored from Cloudflare at ${NexaAuthManager.formatSyncTime(now)}")
        SyncResult.Success("Restored profile, avatar, plugins, workspace & reminders from Cloudflare D1$decryptedNote.", now)
    }

    /** Copies a content:// or file:// image into a bounded temp file and uploads it as chunked D1 BLOBs. */
    suspend fun uploadAvatarUriChunked(context: Context, uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        val temp = File.createTempFile("nexa_avatar_upload_", ".bin", context.cacheDir)
        try {
            val copied = context.contentResolver.openInputStream(uri)?.use { input ->
                temp.outputStream().use { output -> input.copyTo(output) }
            } ?: return@withContext Result.failure(IllegalArgumentException("Could not read selected avatar URI."))
            if (copied <= 0L) return@withContext Result.failure(IllegalArgumentException("Selected avatar is empty."))
            uploadAvatarFileChunked(context, temp)
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            runCatching { temp.delete() }
        }
    }

    /** Uploads an image (max 5 MiB) as 512 KiB binary chunks to Cloudflare D1 with SHA-256 verification. */
    suspend fun uploadAvatarFileChunked(context: Context, file: File): Result<String> = withContext(Dispatchers.IO) {
        if (!file.isFile || file.length() <= 0L) return@withContext Result.failure(IllegalArgumentException("Avatar file missing."))
        val token = getFreshToken() ?: return@withContext Result.failure(IllegalStateException("Not authenticated."))
        var bytes = file.readBytes()
        var mime = detectMime(bytes)
        if (bytes.size > MAX_AVATAR_BYTES || mime == null) {
            // Attempt safe resize + JPEG re-encode for oversized photos before rejecting.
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

    private suspend fun downloadActiveAvatar(context: Context, token: String, avatarId: String) = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("${baseUrl()}/api/v1/account/avatar")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        runCatching {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val bytes = resp.body?.bytes() ?: return@use
                val expectedSha = resp.header("X-Avatar-Sha256").orEmpty()
                if (expectedSha.isNotBlank() && sha256Hex(bytes) != expectedSha) return@use
                val dir = File(context.filesDir, "profile").apply { mkdirs() }
                val target = File(dir, "avatar_cf_${System.currentTimeMillis()}.bin")
                target.writeBytes(bytes)
                NexaPrefs.profilePhotoUri = target.absolutePath
                NexaPrefs.activeAvatarId = avatarId
                NexaPrefs.activeAvatarSha256 = expectedSha
            }
        }
    }

    suspend fun deleteAvatar(context: Context): Result<Unit> {
        val (code, _) = apiJson("DELETE", "/api/v1/account/avatar")
        if (code !in 200..299) return Result.failure(IllegalStateException("Delete avatar failed (HTTP $code)."))
        NexaPrefs.activeAvatarId = ""
        NexaPrefs.activeAvatarSha256 = ""
        NexaPrefs.profilePhotoUri.takeIf { it.isNotBlank() }?.let { runCatching { File(it).delete() } }
        NexaPrefs.profilePhotoUri = ""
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
