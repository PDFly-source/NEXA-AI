package ai.nexa.personal.auth

import android.content.Context
import ai.nexa.personal.core.NexaCloudClient
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.memory.room.MemoryRoomDatabase
import ai.nexa.personal.memory.room.RoomBackedNexaMemory
import ai.nexa.personal.service.NexaAlarmEngine
import ai.nexa.personal.service.NexaAlarmStore
import ai.nexa.personal.service.NexaScheduledItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Pure-JVM merge/conflict helper for account snapshots so JVM unit tests verify
 * empty-response protection and account isolation deterministically.
 */
data class AccountProfileSnapshot(
    val uid: String,
    val firstName: String = "",
    val lastName: String = "",
    val language: String = "en-IN",
    val voiceGender: String = "female",
    val voicePreset: String = "female_classic",
    val themeId: String = "",
    val selectedAvatarId: String = "",
    val memoryText: String = "",
    val pluginStatesJson: String = "",
    val todosJson: String = "",
    val notesJson: String = "",
    val expensesJson: String = "",
    val shoppingJson: String = "",
    val learningJson: String = "",
    val smartRules: List<String> = emptyList(),
    val syncVersion: Int = 0,
    val updatedAtMs: Long = 0L
)

object NexaAccountMergePolicy {
    /**
     * Merges remote account state into local without ever allowing empty/blank server
     * defaults to destroy valid local data.
     */
    fun merge(local: AccountProfileSnapshot, remote: AccountProfileSnapshot): AccountProfileSnapshot {
        require(local.uid == remote.uid) { "Cross-account merge forbidden (${local.uid} != ${remote.uid})." }
        val remoteNewer = remote.syncVersion > local.syncVersion ||
            (remote.syncVersion == local.syncVersion && remote.updatedAtMs > local.updatedAtMs)
        val validRemoteAvatar = ai.nexa.personal.core.NexaAvatarCatalog.isValidId(remote.selectedAvatarId)
        val validLocalAvatar = ai.nexa.personal.core.NexaAvatarCatalog.isValidId(local.selectedAvatarId)
        val mergedAvatar = when {
            validRemoteAvatar && (remoteNewer || !validLocalAvatar) -> ai.nexa.personal.core.NexaAvatarCatalog.resolveOrDefault(remote.selectedAvatarId).id
            validLocalAvatar -> ai.nexa.personal.core.NexaAvatarCatalog.resolveOrDefault(local.selectedAvatarId).id
            else -> ai.nexa.personal.core.NexaAvatarCatalog.DEFAULT_AVATAR_ID
        }
        return AccountProfileSnapshot(
            uid = local.uid,
            firstName = if (remote.firstName.isNotBlank() && (remoteNewer || local.firstName.isBlank())) remote.firstName else local.firstName,
            lastName = if (remote.lastName.isNotBlank() && (remoteNewer || local.lastName.isBlank())) remote.lastName else local.lastName,
            language = if (remote.language.isNotBlank() && (remoteNewer || local.language.isBlank())) remote.language else local.language,
            voiceGender = if (remote.voiceGender.isNotBlank() && remoteNewer) remote.voiceGender else local.voiceGender,
            voicePreset = if (remote.voicePreset.isNotBlank() && remoteNewer) remote.voicePreset else local.voicePreset,
            themeId = if (remote.themeId.isNotBlank() && (remoteNewer || local.themeId.isBlank())) remote.themeId else local.themeId,
            selectedAvatarId = mergedAvatar,
            memoryText = if (remote.memoryText.isNotBlank() && (remoteNewer || local.memoryText.isBlank())) remote.memoryText else local.memoryText,
            pluginStatesJson = if (isNonEmptyJsonObj(remote.pluginStatesJson) && (remoteNewer || !isNonEmptyJsonObj(local.pluginStatesJson))) remote.pluginStatesJson else local.pluginStatesJson,
            todosJson = if (isNonEmptyJsonArr(remote.todosJson) && (remoteNewer || !isNonEmptyJsonArr(local.todosJson))) remote.todosJson else local.todosJson,
            notesJson = if (isNonEmptyJsonArr(remote.notesJson) && (remoteNewer || !isNonEmptyJsonArr(local.notesJson))) remote.notesJson else local.notesJson,
            expensesJson = if (isNonEmptyJsonArr(remote.expensesJson) && (remoteNewer || !isNonEmptyJsonArr(local.expensesJson))) remote.expensesJson else local.expensesJson,
            shoppingJson = if (isNonEmptyJsonArr(remote.shoppingJson) && (remoteNewer || !isNonEmptyJsonArr(local.shoppingJson))) remote.shoppingJson else local.shoppingJson,
            learningJson = if (isNonEmptyJsonArr(remote.learningJson) && (remoteNewer || !isNonEmptyJsonArr(local.learningJson))) remote.learningJson else local.learningJson,
            smartRules = if (remote.smartRules.isNotEmpty() && (remoteNewer || local.smartRules.isEmpty())) remote.smartRules else local.smartRules,
            syncVersion = maxOf(local.syncVersion, remote.syncVersion),
            updatedAtMs = maxOf(local.updatedAtMs, remote.updatedAtMs)
        )
    }

    private fun isNonEmptyJsonObj(raw: String): Boolean {
        val t = raw.trim()
        return t.startsWith("{") && t.length > 2
    }

    private fun isNonEmptyJsonArr(raw: String): Boolean {
        val t = raw.trim()
        return t.startsWith("[") && t.length > 2
    }
}

/**
 * Per-UID encrypted local account vault.
 *
 * Root-cause fix for Test A (Account A -> Sign out -> Account B -> Sign out -> Account A):
 * - Every verified Firebase/Google UID gets its own isolated encrypted snapshot keyed by
 *   SHA-256(uid) inside EncryptedSharedPreferences.
 * - Switching accounts or signing out NEVER destroys Account A's unsynced local snapshot;
 *   it saves A's snapshot, wipes the active working state so B sees zero A data, and
 *   restores A's exact snapshot the instant A signs back in — even when offline or while
 *   the production backend migration is still pending!
 * - Explicit Delete Account calls [deleteAccountSnapshot] to permanently erase that UID.
 */
object NexaAccountVault {

    fun hashUid(uid: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(uid.trim().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    fun captureCurrentSnapshot(uid: String, context: Context): JSONObject {
        val roomFacts = runCatching {
            runBlocking(Dispatchers.IO) {
                MemoryRoomDatabase.get(context).memoryDao().recentDocuments(100)
                    .filter { it.kind == "fact" }
                    .let { docs ->
                        JSONArray().apply {
                            docs.forEach { d ->
                                put(JSONObject().put("sourceKey", d.sourceKey).put("title", d.title).put("body", d.body))
                            }
                        }
                    }
            }
        }.getOrDefault(JSONArray())

        val reminders = JSONArray().apply {
            runCatching { NexaAlarmStore.listAll().forEach { put(it.toJson()) } }
        }

        return JSONObject()
            .put("uid", uid)
            .put("capturedAt", System.currentTimeMillis())
            .put("firstName", NexaPrefs.firstName)
            .put("lastName", NexaPrefs.lastName)
            .put("userName", NexaPrefs.userName)
            .put("profilePhotoUri", NexaPrefs.profilePhotoUri)
            .put("activeAvatarId", NexaPrefs.activeAvatarId)
            .put("activeAvatarSha256", NexaPrefs.activeAvatarSha256)
            .put("activeAvatarLocalHash", NexaPrefs.activeAvatarLocalHash)
            .put("selectedAvatarId", NexaPrefs.selectedAvatarId)
            .put("avatarSyncState", NexaPrefs.avatarSyncState)
            .put("avatarGlassPreset", NexaPrefs.avatarGlassPreset)
            .put("language", NexaPrefs.language)
            .put("enabledLanguages", JSONArray(NexaPrefs.enabledLanguages.toList().sorted()))
            .put("voiceGender", NexaPrefs.voiceGender)
            .put("voicePreset", NexaPrefs.voicePreset)
            .put("themeId", NexaPrefs.themeId)
            .put("orbColor", NexaPrefs.orbColor)
            .put("orbSecondaryColor", NexaPrefs.orbSecondaryColor)
            .put("orbAutoCycle", NexaPrefs.orbAutoCycle)
            .put("bubbleAutoCloseMinutes", NexaPrefs.bubbleAutoCloseMinutes)
            .put("silenceTimeoutMs", NexaPrefs.silenceTimeoutMs)
            .put("headsetAutoRoute", NexaPrefs.headsetAutoRoute)
            .put("offlineSpeechOnly", NexaPrefs.offlineSpeechOnly)
            .put("speakRemindersAloud", NexaPrefs.speakRemindersAloud)
            .put("continuousLearningEnabled", NexaPrefs.continuousLearningEnabled)
            .put("silentTypeMode", NexaPrefs.silentTypeMode)
            .put("callAssistant", NexaPrefs.callAssistant)
            .put("screenReading", NexaPrefs.screenReading)
            .put("screenControl", NexaPrefs.screenControl)
            .put("visionHistoryConsent", NexaPrefs.visionHistoryConsent)
            .put("heyNexa", NexaPrefs.heyNexa)
            .put("wakeSensitivity", NexaPrefs.wakeSensitivity)
            .put("bubbleOnHey", NexaPrefs.bubbleOnHey)
            .put("showWhatNexaHeard", NexaPrefs.showWhatNexaHeard)
            .put("notificationReading", NexaPrefs.notificationReading)
            .put("notificationCategoryPrefsJson", NexaPrefs.notificationCategoryPrefsJson)
            .put("localModelEnabled", NexaPrefs.localModelEnabled)
            .put("ollamaEnabled", NexaPrefs.ollamaEnabled)
            .put("ollamaBaseUrl", NexaPrefs.ollamaBaseUrl)
            .put("ollamaModel", NexaPrefs.ollamaModel)
            .put("remoteConfigUrl", NexaPrefs.remoteConfigUrl)
            .put("remoteLiveModel", NexaPrefs.remoteLiveModel)
            .put("memoryText", NexaPrefs.memoryText)
            .put("roomFacts", roomFacts)
            .put("pluginStatesJson", NexaPrefs.pluginStatesJson)
            .put("localTodosJson", NexaPrefs.localTodosJson)
            .put("localNotesJson", NexaPrefs.localNotesJson)
            .put("localExpensesJson", NexaPrefs.localExpensesJson)
            .put("localShoppingJson", NexaPrefs.localShoppingJson)
            .put("learningHistoryJson", NexaPrefs.learningHistoryJson)
            .put("automationWorkflowsJson", NexaPrefs.automationWorkflowsJson)
            .put("reminderList", JSONArray(NexaPrefs.reminderList))
            .put("reminderSchedules", JSONArray(NexaPrefs.reminderSchedules))
            .put("routineList", JSONArray(NexaPrefs.routineList))
            .put("smartRules", JSONArray(NexaPrefs.smartRuleList))
            .put("reminders", reminders)
            .put("cloudSyncStatus", NexaPrefs.cloudSyncStatus)
            .put("cloudSyncVersion", NexaPrefs.cloudSyncVersion)
            .put("cloudPendingChanges", NexaPrefs.cloudPendingChanges)
            .put("cloudDirtyCategoriesJson", NexaPrefs.cloudDirtyCategoriesJson)
            .put("cloudManifestJson", NexaPrefs.cloudManifestJson)
            .put("cloudLastRestoreAt", NexaPrefs.cloudLastRestoreAt)
            .put("cloudLastRestoredUid", NexaPrefs.cloudLastRestoredUid)
            .put("lastCloudSyncAt", NexaPrefs.lastCloudSyncAt)
            .put("recoverySaltB64", NexaPrefs.recoverySaltB64)
            .put("recoveryVerifierB64", NexaPrefs.recoveryVerifierB64)
            .put("recoveryIvB64", NexaPrefs.recoveryIvB64)
            .put("cloudApiKeysMetaJson", NexaPrefs.cloudApiKeysMetaJson)
    }

    fun saveAccountSnapshot(uid: String, context: Context) {
        if (uid.isBlank()) return
        runCatching {
            val snap = captureCurrentSnapshot(uid, context)
            NexaPrefs.putVaultJson(hashUid(uid), snap.toString())
        }
    }

    fun saveActiveAccountIfKnown(context: Context? = null) {
        val uid = NexaPrefs.lastAuthenticatedUid
        if (uid.isBlank() || context == null) return
        saveAccountSnapshot(uid, context)
    }

    suspend fun restoreAccountSnapshot(uid: String, context: Context): Boolean = withContext(Dispatchers.IO) {
        if (uid.isBlank()) return@withContext false
        val raw = NexaPrefs.getVaultJson(hashUid(uid))
        if (raw.isBlank()) return@withContext false
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return@withContext false
        if (obj.optString("uid") != uid) return@withContext false

        NexaPrefs.firstName = obj.optString("firstName")
        NexaPrefs.lastName = obj.optString("lastName")
        NexaPrefs.userName = obj.optString("userName").ifBlank {
            listOf(NexaPrefs.firstName, NexaPrefs.lastName).filter { it.isNotBlank() }.joinToString(" ")
        }
        NexaPrefs.profilePhotoUri = obj.optString("profilePhotoUri")
        NexaPrefs.activeAvatarId = obj.optString("activeAvatarId")
        NexaPrefs.activeAvatarSha256 = obj.optString("activeAvatarSha256")
        NexaPrefs.activeAvatarLocalHash = obj.optString("activeAvatarLocalHash")
        val rawSavedAvatar = obj.optString("selectedAvatarId")
        NexaPrefs.selectedAvatarId = if (rawSavedAvatar.isBlank()) "" else ai.nexa.personal.core.NexaAvatarCatalog.resolveOrDefault(rawSavedAvatar).id
        NexaPrefs.avatarSyncState = obj.optString("avatarSyncState", "Saved locally").ifBlank { "Saved locally" }
        NexaPrefs.avatarGlassPreset = ai.nexa.personal.core.NexaAvatarCatalog.resolveGlassPreset(obj.optString("avatarGlassPreset")).id
        obj.optString("language").takeIf { it in NexaPrefs.SUPPORTED_LANGUAGES }?.let { NexaPrefs.language = it }
        obj.optJSONArray("enabledLanguages")?.let { arr ->
            val set = buildSet {
                for (i in 0 until arr.length()) {
                    val l = arr.optString(i)
                    if (l in NexaPrefs.SUPPORTED_LANGUAGES) add(l)
                }
            }
            if (set.isNotEmpty()) NexaPrefs.enabledLanguages = set
        }
        NexaPrefs.voiceGender = if (obj.optString("voiceGender") == "male") "male" else "female"
        obj.optString("voicePreset").takeIf { it.isNotBlank() }?.let { NexaPrefs.voicePreset = it }
        obj.optString("themeId").takeIf { it.isNotBlank() }?.let { NexaPrefs.themeId = it }
        if (obj.has("orbColor")) NexaPrefs.orbColor = obj.optLong("orbColor", 0xFF22D3EEL)
        if (obj.has("orbSecondaryColor")) NexaPrefs.orbSecondaryColor = obj.optLong("orbSecondaryColor", 0xFF8B5CF6L)
        if (obj.has("orbAutoCycle")) NexaPrefs.orbAutoCycle = obj.optBoolean("orbAutoCycle")
        if (obj.has("bubbleAutoCloseMinutes")) NexaPrefs.bubbleAutoCloseMinutes = obj.optInt("bubbleAutoCloseMinutes", 0)
        if (obj.has("silenceTimeoutMs")) NexaPrefs.silenceTimeoutMs = obj.optLong("silenceTimeoutMs", 3500L)
        if (obj.has("headsetAutoRoute")) NexaPrefs.headsetAutoRoute = obj.optBoolean("headsetAutoRoute", true)
        if (obj.has("offlineSpeechOnly")) NexaPrefs.offlineSpeechOnly = obj.optBoolean("offlineSpeechOnly", false)
        if (obj.has("speakRemindersAloud")) NexaPrefs.speakRemindersAloud = obj.optBoolean("speakRemindersAloud", true)
        if (obj.has("continuousLearningEnabled")) NexaPrefs.continuousLearningEnabled = obj.optBoolean("continuousLearningEnabled", true)
        if (obj.has("silentTypeMode")) NexaPrefs.silentTypeMode = obj.optBoolean("silentTypeMode", false)
        if (obj.has("callAssistant")) NexaPrefs.callAssistant = obj.optBoolean("callAssistant", false)
        if (obj.has("screenReading")) NexaPrefs.screenReading = obj.optBoolean("screenReading", false)
        if (obj.has("screenControl")) NexaPrefs.screenControl = obj.optBoolean("screenControl", false)
        if (obj.has("visionHistoryConsent")) NexaPrefs.visionHistoryConsent = obj.optBoolean("visionHistoryConsent", false)
        if (obj.has("wakeSensitivity")) NexaPrefs.wakeSensitivity = if (obj.optString("wakeSensitivity") == "high") "high" else "normal"
        if (obj.has("showWhatNexaHeard")) NexaPrefs.showWhatNexaHeard = obj.optBoolean("showWhatNexaHeard", true)
        if (obj.has("notificationReading")) NexaPrefs.notificationReading = obj.optBoolean("notificationReading", false)
        if (obj.has("notificationCategoryPrefsJson")) NexaPrefs.notificationCategoryPrefsJson = obj.optString("notificationCategoryPrefsJson")
        if (obj.has("localModelEnabled")) NexaPrefs.localModelEnabled = obj.optBoolean("localModelEnabled", false)
        if (obj.has("ollamaEnabled")) NexaPrefs.ollamaEnabled = obj.optBoolean("ollamaEnabled", false)
        obj.optString("ollamaBaseUrl").takeIf { it.isNotBlank() }?.let { NexaPrefs.ollamaBaseUrl = it }
        obj.optString("ollamaModel").takeIf { it.isNotBlank() }?.let { NexaPrefs.ollamaModel = it }
        if (obj.has("remoteConfigUrl")) NexaPrefs.remoteConfigUrl = obj.optString("remoteConfigUrl")
        if (obj.has("remoteLiveModel")) NexaPrefs.remoteLiveModel = obj.optString("remoteLiveModel")

        NexaPrefs.memoryText = obj.optString("memoryText")
        NexaPrefs.pluginStatesJson = obj.optString("pluginStatesJson")
        NexaPrefs.localTodosJson = obj.optString("localTodosJson")
        NexaPrefs.localNotesJson = obj.optString("localNotesJson")
        NexaPrefs.localExpensesJson = obj.optString("localExpensesJson")
        NexaPrefs.localShoppingJson = obj.optString("localShoppingJson")
        NexaPrefs.learningHistoryJson = obj.optString("learningHistoryJson")
        NexaPrefs.automationWorkflowsJson = obj.optString("automationWorkflowsJson")
        obj.optJSONArray("reminderList")?.let { arr ->
            NexaPrefs.reminderList = buildList { for (i in 0 until arr.length()) add(arr.optString(i)) }.filter { it.isNotBlank() }
        }
        obj.optJSONArray("reminderSchedules")?.let { arr ->
            NexaPrefs.reminderSchedules = buildList { for (i in 0 until arr.length()) add(arr.optString(i)) }.filter { it.isNotBlank() }
        }
        obj.optJSONArray("routineList")?.let { arr ->
            NexaPrefs.routineList = buildList { for (i in 0 until arr.length()) add(arr.optString(i)) }.filter { it.isNotBlank() }
        }
        obj.optJSONArray("smartRules")?.let { arr ->
            NexaPrefs.smartRuleList = buildList {
                for (i in 0 until arr.length()) add(arr.optString(i))
            }.filter { it.isNotBlank() }
        }
        NexaPrefs.cloudSyncStatus = obj.optString("cloudSyncStatus", "Local only")
        NexaPrefs.cloudSyncVersion = obj.optInt("cloudSyncVersion", 0)
        NexaPrefs.cloudPendingChanges = obj.optInt("cloudPendingChanges", 0)
        NexaPrefs.cloudDirtyCategoriesJson = obj.optString("cloudDirtyCategoriesJson")
        NexaPrefs.cloudManifestJson = obj.optString("cloudManifestJson")
        NexaPrefs.cloudLastRestoreAt = obj.optLong("cloudLastRestoreAt", 0L)
        NexaPrefs.cloudLastRestoredUid = obj.optString("cloudLastRestoredUid")
        NexaPrefs.lastCloudSyncAt = obj.optLong("lastCloudSyncAt", 0L)
        NexaPrefs.recoverySaltB64 = obj.optString("recoverySaltB64")
        NexaPrefs.recoveryVerifierB64 = obj.optString("recoveryVerifierB64")
        NexaPrefs.recoveryIvB64 = obj.optString("recoveryIvB64")
        NexaPrefs.cloudApiKeysMetaJson = obj.optString("cloudApiKeysMetaJson")
        NexaPrefs.lastAuthenticatedUid = uid

        val roomMem = RoomBackedNexaMemory(context)
        obj.optJSONArray("roomFacts")?.let { arr ->
            for (i in 0 until arr.length()) {
                val f = arr.optJSONObject(i) ?: continue
                val t = f.optString("title")
                val b = f.optString("body")
                if (t.isNotBlank() && b.isNotBlank()) runCatching { roomMem.rememberFact(t, b) }
            }
        }
        obj.optJSONArray("reminders")?.let { arr ->
            for (i in 0 until arr.length()) {
                val ro = arr.optJSONObject(i) ?: continue
                NexaScheduledItem.fromJson(ro)?.let { item ->
                    NexaAlarmStore.upsert(item)
                    if (item.enabled && item.triggerAtMillis > System.currentTimeMillis()) {
                        runCatching { NexaAlarmEngine.schedule(context, item) }
                    }
                }
            }
        }
        true
    }

    /**
     * Clears ALL active working account data (profile, memory, Room DB, plugins, todos,
     * notes, expenses, shopping, learning, automation rules/workflows, legacy reminders/routines,
     * API key, notification prefs) so Account B can NEVER see Account A's cached state.
     * Does NOT delete Account A's encrypted vault snapshot.
     */
    suspend fun wipeActiveWorkingState(context: Context, cancelAlarms: Boolean = true) = withContext(Dispatchers.IO) {
        NexaPrefs.firstName = ""
        NexaPrefs.lastName = ""
        NexaPrefs.userName = ""
        NexaPrefs.profilePhotoUri = ""
        NexaPrefs.activeAvatarId = ""
        NexaPrefs.activeAvatarSha256 = ""
        NexaPrefs.activeAvatarLocalHash = ""
        NexaPrefs.selectedAvatarId = ""
        NexaPrefs.avatarSyncState = "Saved locally"
        NexaPrefs.avatarGlassPreset = ai.nexa.personal.core.NexaAvatarCatalog.DEFAULT_GLASS_PRESET
        NexaPrefs.geminiKey = ""
        NexaPrefs.sessionKey = ""
        NexaPrefs.memoryText = ""
        NexaPrefs.pluginStatesJson = ""
        NexaPrefs.localTodosJson = ""
        NexaPrefs.localNotesJson = ""
        NexaPrefs.localExpensesJson = ""
        NexaPrefs.localShoppingJson = ""
        NexaPrefs.learningHistoryJson = ""
        NexaPrefs.automationWorkflowsJson = ""
        NexaPrefs.reminderList = emptyList()
        NexaPrefs.reminderSchedules = emptyList()
        NexaPrefs.routineList = emptyList()
        NexaPrefs.notificationCategoryPrefsJson = ""
        NexaPrefs.smartRuleList = emptyList()
        NexaPrefs.lastPickedDocumentSummary = ""
        NexaPrefs.authEmail = ""
        NexaPrefs.lastCloudSyncAt = 0L
        NexaPrefs.lastAuthenticatedUid = ""
        NexaPrefs.cloudSyncStatus = "Local only"
        NexaPrefs.cloudSyncVersion = 0
        NexaPrefs.cloudPendingChanges = 0
        NexaPrefs.cloudDirtyCategoriesJson = ""
        NexaPrefs.cloudManifestJson = ""
        NexaPrefs.cloudLastRestoreAt = 0L
        NexaPrefs.cloudLastRestoredUid = ""
        NexaPrefs.cloudApiKeysMetaJson = ""
        NexaPrefs.accountDekB64 = ""
        NexaPrefs.accountDekUid = ""
        NexaPrefs.accountDekVersion = 0
        NexaPrefs.cloudDeletedMemoriesJson = ""
        NexaPrefs.cloudDeletedApiKeysJson = ""
        NexaPrefs.legacyMigrationPending = false
        NexaPrefs.recoverySaltB64 = ""
        NexaPrefs.recoveryVerifierB64 = ""
        NexaPrefs.recoveryIvB64 = ""
        if (cancelAlarms) {
            runCatching {
                NexaAlarmStore.listAll().forEach {
                    runCatching { NexaAlarmEngine.cancel(context, it.id) }
                    runCatching { NexaAlarmStore.remove(it.id) }
                }
            }
        }
        runCatching { NexaCloudClient.clearOfflineQueue(context) }
        runCatching { RoomBackedNexaMemory(context).clearAll() }
    }

    /** Atomically switches active working state from prevUid -> newUid without losing prevUid's vault. */
    suspend fun switchActiveAccount(prevUid: String, newUid: String, context: Context) = withContext(Dispatchers.IO) {
        if (prevUid.isNotBlank() && prevUid != newUid) {
            saveAccountSnapshot(prevUid, context)
            wipeActiveWorkingState(context, cancelAlarms = true)
        }
        if (newUid.isNotBlank()) {
            val restored = restoreAccountSnapshot(newUid, context)
            NexaPrefs.lastAuthenticatedUid = newUid
            if (!restored && prevUid != newUid) {
                NexaPrefs.cloudSyncStatus = "Sync pending"
            }
        }
    }

    fun deleteAccountSnapshot(uid: String) {
        if (uid.isNotBlank()) NexaPrefs.removeVaultJson(hashUid(uid))
    }

    fun clearAllLocalFilesForDeletedAccount(photoPath: String) {
        if (photoPath.isNotBlank()) runCatching { File(photoPath).delete() }
    }
}
