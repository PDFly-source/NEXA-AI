package ai.nexa.personal.auth

import android.content.Context
import ai.nexa.personal.core.NexaPrefs
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

sealed class SyncResult {
    data class Success(val message: String, val syncedAtMs: Long) : SyncResult()
    data class OfflineOrDisabled(val message: String) : SyncResult()
    data class Error(val message: String) : SyncResult()
}

/**
 * Optional, user-controlled Cloud Firestore sync for non-sensitive NEXA settings.
 *
 * Local-first privacy invariants:
 * - Never uploads SQLCipher/Room encrypted memory, PKD keys, or Gemini API keys.
 * - All documents live under users/{uid}/... and require Firebase Auth + matching uid.
 * - Disabled by default (NexaPrefs.cloudSyncEnabled == false).
 */
object NexaFirestoreSync {

    const val SCHEMA_VERSION = 1

    suspend fun syncNow(context: Context): SyncResult {
        if (!NexaPrefs.cloudSyncEnabled) {
            return SyncResult.OfflineOrDisabled("Cloud sync is turned off (local-first mode).")
        }
        if (!NexaAuthManager.isFirebaseConfigured(context)) {
            return SyncResult.Error(NexaAuthManager.MISSING_FIREBASE_MSG)
        }
        val user = NexaAuthManager.currentUser(context)
        if (user == null || user.isAnonymous) {
            return SyncResult.OfflineOrDisabled("Sign in to sync preferences to Cloud Firestore.")
        }

        val uid = user.uid
        val db = runCatching { FirebaseFirestore.getInstance() }.getOrElse {
            return SyncResult.Error(it.localizedMessage ?: "Firestore is not available.")
        }

        val now = System.currentTimeMillis()
        val profile = buildProfilePayload(
            uid = uid,
            firstName = NexaPrefs.firstName,
            lastName = NexaPrefs.lastName,
            voiceGender = NexaPrefs.voiceGender,
            voicePreset = NexaPrefs.voicePreset,
            timestampValue = FieldValue.serverTimestamp()
        )
        val prefs = buildPreferencesPayload(
            uid = uid,
            themeId = NexaPrefs.themeId,
            autoCycle = NexaPrefs.orbAutoCycle,
            enabledLanguages = NexaPrefs.enabledLanguages.toList().sorted(),
            silenceTimeoutMs = NexaPrefs.silenceTimeoutMs,
            headsetAutoRoute = NexaPrefs.headsetAutoRoute,
            offlineSpeechOnly = NexaPrefs.offlineSpeechOnly,
            timestampValue = FieldValue.serverTimestamp()
        )
        val automation = buildAutomationPayload(
            uid = uid,
            heyNexaEnabled = NexaPrefs.heyNexa,
            wakeSensitivity = NexaPrefs.wakeSensitivity,
            bubbleEnabled = NexaPrefs.bubbleOnHey,
            showHeard = NexaPrefs.showWhatNexaHeard,
            notificationReading = NexaPrefs.notificationReading,
            timestampValue = FieldValue.serverTimestamp()
        )
        val backupMeta = buildBackupMetadataPayload(
            uid = uid,
            cloudSyncEnabled = NexaPrefs.cloudSyncEnabled,
            syncStatus = "ok",
            schemaVersion = SCHEMA_VERSION,
            timestampValue = FieldValue.serverTimestamp()
        )

        return suspendCancellableCoroutine { cont ->
            val userDoc = db.collection("users").document(uid)
            val batch = db.batch()
            batch.set(userDoc.collection("profile").document("main"), profile, SetOptions.merge())
            batch.set(userDoc.collection("preferences").document("main"), prefs, SetOptions.merge())
            batch.set(userDoc.collection("automation").document("main"), automation, SetOptions.merge())
            batch.set(userDoc.collection("backup_metadata").document("main"), backupMeta, SetOptions.merge())
            batch.commit()
                .addOnSuccessListener {
                    NexaAuthManager.notifySyncSuccess(now, "Synced")
                    if (cont.isActive) {
                        cont.resume(SyncResult.Success("Synced profile, preferences, and automation metadata.", now))
                    }
                }
                .addOnFailureListener { err ->
                    val msg = err.localizedMessage ?: "Cloud Firestore sync failed."
                    if (cont.isActive) {
                        cont.resume(SyncResult.Error(msg))
                    }
                }
        }
    }

    suspend fun deleteUserCloudData(context: Context, uid: String): Result<Unit> {
        if (!NexaAuthManager.isFirebaseConfigured(context) || uid.isBlank()) {
            return Result.success(Unit)
        }
        val db = runCatching { FirebaseFirestore.getInstance() }.getOrElse {
            return Result.failure(it)
        }
        return suspendCancellableCoroutine { cont ->
            val userDoc = db.collection("users").document(uid)
            val batch = db.batch()
            batch.delete(userDoc.collection("profile").document("main"))
            batch.delete(userDoc.collection("preferences").document("main"))
            batch.delete(userDoc.collection("automation").document("main"))
            batch.delete(userDoc.collection("backup_metadata").document("main"))
            batch.commit()
                .addOnSuccessListener {
                    if (cont.isActive) cont.resume(Result.success(Unit))
                }
                .addOnFailureListener { err ->
                    if (cont.isActive) cont.resume(Result.failure(err))
                }
        }
    }

    internal fun buildProfilePayload(
        uid: String,
        firstName: String,
        lastName: String,
        voiceGender: String,
        voicePreset: String,
        timestampValue: Any
    ): Map<String, Any> = mapOf(
        "uid" to uid,
        "firstName" to firstName.trim().take(60),
        "lastName" to lastName.trim().take(60),
        "voiceGender" to if (voiceGender == "male") "male" else "female",
        "voicePreset" to voicePreset.trim().take(32),
        "updatedAt" to timestampValue
    )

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

    suspend fun restoreFromCloud(context: Context): SyncResult {
        if (!NexaPrefs.cloudSyncEnabled) {
            return SyncResult.OfflineOrDisabled("Cloud sync is disabled.")
        }
        val uid = NexaAuthManager.currentUser(context)?.uid.orEmpty()
        if (!NexaAuthManager.isFirebaseConfigured(context) || uid.isBlank()) {
            return SyncResult.OfflineOrDisabled("Sign in with a cloud account to restore preferences.")
        }
        val db = runCatching { FirebaseFirestore.getInstance() }.getOrElse {
            return SyncResult.Error("Firestore unavailable: ${it.localizedMessage}")
        }
        val userDoc = db.collection("users").document(uid)
        val profile = fetchDoc(userDoc.collection("profile").document("main"))
        val prefs = fetchDoc(userDoc.collection("preferences").document("main"))
        val automation = fetchDoc(userDoc.collection("automation").document("main"))
        if (profile == null && prefs == null && automation == null) {
            return SyncResult.OfflineOrDisabled("No cloud backup found for this account.")
        }
        val applied = applyCloudSnapshot(
            profile = profile,
            preferences = prefs,
            automation = automation,
            localLastUpdatedMs = NexaPrefs.lastCloudSyncAt
        )
        val now = System.currentTimeMillis()
        if (applied) {
            NexaAuthManager.notifySyncSuccess(now, "Restored at ${NexaAuthManager.formatSyncTime(now)}")
        }
        return SyncResult.Success(
            if (applied) "Restored account settings from cloud." else "Local settings are already up to date.",
            now
        )
    }

    internal fun applyCloudSnapshot(
        profile: Map<String, Any>?,
        preferences: Map<String, Any>?,
        automation: Map<String, Any>?,
        localLastUpdatedMs: Long,
        localFirstNameBlank: Boolean = NexaPrefs.firstName.isBlank()
    ): Boolean {
        var appliedAny = false
        profile?.let { map ->
            val remoteTs = extractTimestampMillis(map["updatedAt"])
            val shouldApply = remoteTs > localLastUpdatedMs || localFirstNameBlank
            if (shouldApply) {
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
        return appliedAny
    }

    /**
     * Copies a user-selected profile photo into app-private storage, verifies the file
     * is non-empty, updates NexaPrefs.profilePhotoPath, and deletes previous avatar files.
     */
    fun saveAndReplaceProfilePhoto(context: Context, sourceUri: android.net.Uri): Result<String> = runCatching {
        val dir = java.io.File(context.filesDir, "profile").apply { mkdirs() }
        val target = java.io.File(dir, "avatar_${System.currentTimeMillis()}.jpg")
        context.contentResolver.openInputStream(sourceUri)?.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        } ?: error("Unable to read selected image.")
        check(target.exists() && target.length() > 0L) { "Profile photo file verification failed." }
        val oldPath = NexaPrefs.profilePhotoUri
        NexaPrefs.profilePhotoUri = target.absolutePath
        if (oldPath.isNotBlank() && oldPath != target.absolutePath) {
            runCatching { java.io.File(oldPath).delete() }
        }
        target.absolutePath
    }

    private suspend fun fetchDoc(ref: com.google.firebase.firestore.DocumentReference): Map<String, Any>? =
        suspendCancellableCoroutine { cont ->
            ref.get()
                .addOnSuccessListener { snap ->
                    if (cont.isActive) cont.resume(if (snap.exists()) snap.data else null)
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(null)
                }
        }

    private fun extractTimestampMillis(raw: Any?): Long = when (raw) {
        is com.google.firebase.Timestamp -> raw.toDate().time
        is Number -> raw.toLong()
        else -> 0L
    }
}
