package ai.nexa.personal.auth

import android.content.Context
import android.net.Uri
import ai.nexa.personal.core.NexaPrefs
import java.io.File

sealed class SyncResult {
    data class Success(val message: String, val syncedAtMs: Long) : SyncResult()
    data class OfflineOrDisabled(val message: String) : SyncResult()
    data class Error(val message: String) : SyncResult()
}

/**
 * Legacy-named compatibility facade — ZERO Firestore usage in NEXA ONE v1.1.5.
 * All cloud account persistence routes exclusively through [NexaCloudAccountSync]
 * (Firebase Auth JWT -> Cloudflare Worker -> Cloudflare D1).
 *
 * Firebase is strictly limited to Authentication (identity & ID tokens) and FCM delivery.
 */
object NexaFirestoreSync {

    const val SCHEMA_VERSION = 5

    suspend fun syncNow(context: Context): SyncResult =
        NexaCloudAccountSync.syncNow(context)

    suspend fun deleteUserCloudData(context: Context, uid: String): Result<Unit> =
        NexaCloudAccountSync.deleteUserCloudData(context, uid)

    suspend fun isolateForAuthenticatedUid(context: Context, uid: String) {
        if (uid.isBlank()) return
        val previousUid = NexaPrefs.lastAuthenticatedUid
        if (previousUid.isNotBlank() && previousUid != uid) {
            clearAccountLocalState(context)
        }
        NexaPrefs.lastAuthenticatedUid = uid
    }

    suspend fun restoreFromCloud(context: Context, forceOnSignIn: Boolean = false): SyncResult =
        NexaCloudAccountSync.restoreFromCloud(context, forceOnSignIn = forceOnSignIn)

    suspend fun clearAccountLocalState(context: Context) =
        NexaCloudAccountSync.clearAccountLocalState(context)

    internal fun applyCloudSnapshot(
        profile: Map<String, Any>?,
        preferences: Map<String, Any>?,
        automation: Map<String, Any>?,
        memories: Map<String, Any>? = null,
        localLastUpdatedMs: Long,
        localFirstNameBlank: Boolean = NexaPrefs.firstName.isBlank()
    ): Boolean {
        var appliedAny = false
        profile?.let { map ->
            val remoteTs = extractTimestampMillis(map["updatedAt"])
            if (remoteTs > localLastUpdatedMs || localFirstNameBlank) {
                (map["firstName"] as? String)?.takeIf { it.isNotBlank() }?.let { NexaPrefs.firstName = it }
                (map["lastName"] as? String)?.let { NexaPrefs.lastName = it }
                (map["voiceGender"] as? String)?.let { NexaPrefs.voiceGender = if (it == "male") "male" else "female" }
                (map["voicePreset"] as? String)?.takeIf { it.isNotBlank() }?.let { NexaPrefs.voicePreset = it }
                appliedAny = true
            }
        }
        preferences?.let { map ->
            val remoteTs = extractTimestampMillis(map["updatedAt"])
            if (remoteTs > localLastUpdatedMs || localLastUpdatedMs == 0L) {
                (map["themeId"] as? String)?.takeIf { it.isNotBlank() }?.let { NexaPrefs.themeId = it }
                (map["autoCycle"] as? Boolean)?.let { NexaPrefs.orbAutoCycle = it }
                @Suppress("UNCHECKED_CAST")
                (map["enabledLanguages"] as? List<*>)?.mapNotNull { it as? String }
                    ?.filter { it in NexaPrefs.SUPPORTED_LANGUAGES }
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { NexaPrefs.enabledLanguages = it.toSet() }
                (map["silenceTimeoutMs"] as? Number)?.toLong()?.let {
                    NexaPrefs.silenceTimeoutMs = it.coerceIn(1500L, 15000L)
                }
                (map["headsetAutoRoute"] as? Boolean)?.let { NexaPrefs.headsetAutoRoute = it }
                (map["offlineSpeechOnly"] as? Boolean)?.let { NexaPrefs.offlineSpeechOnly = it }
                appliedAny = true
            }
        }
        automation?.let { map ->
            val remoteTs = extractTimestampMillis(map["updatedAt"])
            if (remoteTs > localLastUpdatedMs || localLastUpdatedMs == 0L) {
                (map["wakeSensitivity"] as? String)?.let {
                    NexaPrefs.wakeSensitivity = if (it == "high") "high" else "normal"
                }
                (map["showHeard"] as? Boolean)?.let { NexaPrefs.showWhatNexaHeard = it }
                (map["notificationReading"] as? Boolean)?.let { NexaPrefs.notificationReading = it }
                appliedAny = true
            }
        }
        memories?.let { map ->
            val remoteTs = extractTimestampMillis(map["updatedAt"])
            if (remoteTs > localLastUpdatedMs || NexaPrefs.memoryText.isBlank()) {
                (map["memoryText"] as? String)?.takeIf { it.isNotBlank() }?.let {
                    NexaPrefs.memoryText = it
                    appliedAny = true
                }
            }
        }
        return appliedAny
    }

    fun saveAndReplaceProfilePhoto(context: Context, sourceUri: Uri): Result<String> = runCatching {
        val dir = File(context.filesDir, "profile").apply { mkdirs() }
        val target = File(dir, "avatar_${System.currentTimeMillis()}.jpg")
        context.contentResolver.openInputStream(sourceUri)?.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        } ?: error("Unable to read selected image.")
        check(target.exists() && target.length() > 0L) { "Profile photo file verification failed." }
        val oldPath = NexaPrefs.profilePhotoUri
        NexaPrefs.profilePhotoUri = target.absolutePath
        // Reset cloud avatar ID so next sync uploads this newly selected image via chunked D1 storage.
        NexaPrefs.activeAvatarId = ""
        if (oldPath.isNotBlank() && oldPath != target.absolutePath) {
            runCatching { File(oldPath).delete() }
        }
        target.absolutePath
    }

    internal fun buildProfilePayload(
        uid: String,
        firstName: String,
        lastName: String,
        voiceGender: String,
        voicePreset: String,
        timestampValue: Any,
        avatarBase64: String = ""
    ): Map<String, Any> = buildMap {
        put("uid", uid)
        put("firstName", firstName.trim().take(60))
        put("lastName", lastName.trim().take(60))
        put("voiceGender", if (voiceGender == "male") "male" else "female")
        put("voicePreset", voicePreset.trim().take(32))
        if (avatarBase64.isNotBlank()) put("avatarBase64", avatarBase64)
        put("updatedAt", timestampValue)
    }

    internal fun buildPreferencesPayload(
        uid: String,
        themeId: String,
        autoCycle: Boolean,
        enabledLanguages: List<String>,
        silenceTimeoutMs: Long,
        headsetAutoRoute: Boolean,
        offlineSpeechOnly: Boolean,
        timestampValue: Any
    ): Map<String, Any> = mapOf(
        "uid" to uid,
        "themeId" to themeId.trim().take(32),
        "autoCycle" to autoCycle,
        "enabledLanguages" to enabledLanguages.filter { it in NexaPrefs.SUPPORTED_LANGUAGES }.take(5),
        "silenceTimeoutMs" to silenceTimeoutMs.coerceIn(1500L, 15000L),
        "headsetAutoRoute" to headsetAutoRoute,
        "offlineSpeechOnly" to offlineSpeechOnly,
        "updatedAt" to timestampValue
    )

    internal fun buildAutomationPayload(
        uid: String,
        heyNexaEnabled: Boolean,
        wakeSensitivity: String,
        bubbleEnabled: Boolean,
        showHeard: Boolean,
        notificationReading: Boolean,
        timestampValue: Any
    ): Map<String, Any> = mapOf(
        "uid" to uid,
        "heyNexaEnabled" to heyNexaEnabled,
        "wakeSensitivity" to if (wakeSensitivity == "high") "high" else "normal",
        "bubbleEnabled" to bubbleEnabled,
        "showHeard" to showHeard,
        "notificationReading" to notificationReading,
        "updatedAt" to timestampValue
    )

    internal fun buildBackupMetadataPayload(
        uid: String,
        cloudSyncEnabled: Boolean,
        syncStatus: String,
        schemaVersion: Int,
        timestampValue: Any
    ): Map<String, Any> = mapOf(
        "uid" to uid,
        "cloudSyncEnabled" to cloudSyncEnabled,
        "syncStatus" to syncStatus.take(32),
        "schemaVersion" to schemaVersion,
        "lastSyncAt" to timestampValue
    )

    private fun extractTimestampMillis(raw: Any?): Long = when (raw) {
        is Number -> raw.toLong()
        else -> 0L
    }
}
