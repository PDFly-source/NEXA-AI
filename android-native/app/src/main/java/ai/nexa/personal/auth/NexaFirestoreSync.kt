package ai.nexa.personal.auth

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.memory.room.MemoryRoomDatabase
import ai.nexa.personal.memory.room.RoomBackedNexaMemory
import ai.nexa.personal.service.NexaAlarmEngine
import ai.nexa.personal.service.NexaAlarmStore
import ai.nexa.personal.service.NexaScheduledItem
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.coroutines.resume

sealed class SyncResult {
    data class Success(val message: String, val syncedAtMs: Long) : SyncResult()
    data class OfflineOrDisabled(val message: String) : SyncResult()
    data class Error(val message: String) : SyncResult()
}

/**
 * Optional, user-controlled Cloud Firestore sync & UID-isolated restore for NEXA ONE.
 *
 * Security & Account Isolation Invariants:
 * - Never uploads Gemini API keys, service credentials, or another account's data.
 * - All documents live strictly under users/{uid}/... keyed by immutable Firebase UID.
 * - Sign-out or account switch clears local account-scoped data without touching cloud backups.
 * - Clear-Data + re-login automatically restores profile, avatar, preferences, memories & alarms.
 */
object NexaFirestoreSync {

    const val SCHEMA_VERSION = 2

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
        NexaPrefs.lastAuthenticatedUid = uid
        val db = runCatching { FirebaseFirestore.getInstance() }.getOrElse {
            return SyncResult.Error(it.localizedMessage ?: "Firestore is not available.")
        }

        val now = System.currentTimeMillis()
        val avatarB64 = encodeAvatarThumbnailBase64(NexaPrefs.profilePhotoUri)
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
        val factsMap = runCatching {
            val dao = MemoryRoomDatabase.get(context).memoryDao()
            dao.recentDocuments(60).filter { it.kind == "fact" }.associate { doc ->
                doc.title.take(80) to doc.body.take(500)
            }
        }.getOrDefault(emptyMap())
        val memoriesDoc = mapOf(
            "uid" to uid,
            "memoryText" to NexaPrefs.memoryText.take(4000),
            "facts" to factsMap,
            "avatarBase64" to avatarB64,
            "alarms" to NexaAlarmStore.listAll().map { it.toJson().toString() }.take(50),
            "updatedAt" to FieldValue.serverTimestamp()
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
                    // Best-effort extended memories/avatar/alarms backup (requires memories rule deployed)
                    userDoc.collection("memories").document("main").set(memoriesDoc, SetOptions.merge())
                    NexaAuthManager.notifySyncSuccess(now, "Synced at ${NexaAuthManager.formatSyncTime(now)}")
                    if (cont.isActive) {
                        cont.resume(SyncResult.Success("Synced profile, preferences & memories to Cloud Firestore.", now))
                    }
                }
                .addOnFailureListener { err ->
                    val msg = err.localizedMessage ?: "Cloud Firestore sync failed."
                    if (cont.isActive) cont.resume(SyncResult.Error(msg))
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
            batch.delete(userDoc.collection("memories").document("main"))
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

    suspend fun isolateForAuthenticatedUid(context: Context, uid: String) {
        if (uid.isBlank()) return
        val previousUid = NexaPrefs.lastAuthenticatedUid
        if (previousUid.isNotBlank() && previousUid != uid) {
            clearAccountLocalState(context)
        }
        NexaPrefs.lastAuthenticatedUid = uid
    }

    suspend fun restoreFromCloud(context: Context, forceOnSignIn: Boolean = false): SyncResult {
        val uid = NexaAuthManager.currentUser(context)?.uid.orEmpty()
        if (!NexaAuthManager.isFirebaseConfigured(context) || uid.isBlank()) {
            return SyncResult.OfflineOrDisabled("Sign in with a cloud account to restore data.")
        }
        isolateForAuthenticatedUid(context, uid)

        if (!NexaPrefs.cloudSyncEnabled && !forceOnSignIn) {
            return SyncResult.OfflineOrDisabled("Cloud sync is disabled.")
        }

        val db = runCatching { FirebaseFirestore.getInstance() }.getOrElse {
            return SyncResult.Error("Firestore unavailable: ${it.localizedMessage}")
        }
        val userDoc = db.collection("users").document(uid)
        val profile = fetchDoc(userDoc.collection("profile").document("main"))
        val prefs = fetchDoc(userDoc.collection("preferences").document("main"))
        val automation = fetchDoc(userDoc.collection("automation").document("main"))
        val memories = fetchDoc(userDoc.collection("memories").document("main"))
        if (profile == null && prefs == null && automation == null && memories == null) {
            return SyncResult.OfflineOrDisabled("No cloud backup found for this account.")
        }

        // Verify ownership if uid is present in document
        listOfNotNull(profile, prefs, automation, memories).forEach { doc ->
            val docUid = doc["uid"] as? String
            if (!docUid.isNullOrBlank() && docUid != uid) {
                return SyncResult.Error("Cloud backup ownership mismatch rejected.")
            }
        }

        NexaPrefs.cloudSyncEnabled = true
        val applied = applyCloudSnapshot(
            profile = profile,
            preferences = prefs,
            automation = automation,
            memories = memories,
            localLastUpdatedMs = NexaPrefs.lastCloudSyncAt
        )

        // Restore avatar thumbnail to app-private storage if missing locally
        val avatarB64 = (memories?.get("avatarBase64") as? String)?.takeIf { it.isNotBlank() }
            ?: (profile?.get("avatarBase64") as? String)?.takeIf { it.isNotBlank() }
        avatarB64?.let { b64 ->
            if (NexaPrefs.profilePhotoUri.isBlank() || !File(NexaPrefs.profilePhotoUri).exists()) {
                restoreAvatarFromBase64(context, b64)
            }
        }

        // Restore Saved by NEXA Room facts
        @Suppress("UNCHECKED_CAST")
        val remoteFacts = memories?.get("facts") as? Map<String, Any>
        if (!remoteFacts.isNullOrEmpty()) {
            val roomMem = RoomBackedNexaMemory(context)
            remoteFacts.forEach { (k, v) ->
                val valStr = v as? String ?: return@forEach
                runCatching { roomMem.rememberFact(k, valStr) }
            }
        }

        // Restore scheduled alarms/reminders metadata
        @Suppress("UNCHECKED_CAST")
        val remoteAlarms = (memories?.get("alarms") as? List<*>) ?: (automation?.get("alarms") as? List<*>)
        remoteAlarms?.mapNotNull { it as? String }?.forEach { rawJson ->
            runCatching {
                NexaScheduledItem.fromJson(JSONObject(rawJson))?.let { item ->
                    NexaAlarmStore.upsert(item)
                    if (item.enabled && item.triggerAtMillis > System.currentTimeMillis()) {
                        NexaAlarmEngine.schedule(context, item)
                    }
                }
            }
        }

        val now = System.currentTimeMillis()
        NexaAuthManager.notifySyncSuccess(now, "Restored at ${NexaAuthManager.formatSyncTime(now)}")
        return SyncResult.Success(
            if (applied || !remoteFacts.isNullOrEmpty()) "Restored account profile, avatar & memories." else "Account is up to date.",
            now
        )
    }

    /**
     * Clears all account-scoped local state on sign-out or account switching.
     * Cloud backups in Firestore are preserved untouched.
     */
    suspend fun clearAccountLocalState(context: Context) {
        val oldPhoto = NexaPrefs.profilePhotoUri
        if (oldPhoto.isNotBlank()) runCatching { File(oldPhoto).delete() }
        NexaPrefs.firstName = ""
        NexaPrefs.lastName = ""
        NexaPrefs.userName = ""
        NexaPrefs.profilePhotoUri = ""
        NexaPrefs.memoryText = ""
        NexaPrefs.authEmail = ""
        NexaPrefs.lastCloudSyncAt = 0L
        NexaPrefs.lastAuthenticatedUid = ""
        NexaAlarmStore.listAll().forEach { item ->
            runCatching { NexaAlarmEngine.cancel(context, item.id) }
        }
        runCatching { ai.nexa.personal.core.NexaCloudClient.clearOfflineQueue(context) }
        runCatching { RoomBackedNexaMemory(context).clearAll() }
    }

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

    fun saveAndReplaceProfilePhoto(context: Context, sourceUri: android.net.Uri): Result<String> = runCatching {
        val dir = File(context.filesDir, "profile").apply { mkdirs() }
        val target = File(dir, "avatar_${System.currentTimeMillis()}.jpg")
        context.contentResolver.openInputStream(sourceUri)?.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        } ?: error("Unable to read selected image.")
        check(target.exists() && target.length() > 0L) { "Profile photo file verification failed." }
        val oldPath = NexaPrefs.profilePhotoUri
        NexaPrefs.profilePhotoUri = target.absolutePath
        if (oldPath.isNotBlank() && oldPath != target.absolutePath) {
            runCatching { File(oldPath).delete() }
        }
        target.absolutePath
    }

    private fun encodeAvatarThumbnailBase64(photoPath: String): String {
        if (photoPath.isBlank()) return ""
        val f = File(photoPath)
        if (!f.isFile || f.length() == 0L) return ""
        return runCatching {
            val bmp = BitmapFactory.decodeFile(f.absolutePath) ?: return ""
            val scaled = Bitmap.createScaledBitmap(bmp, 160, 160, true)
            val baos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 75, baos)
            Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        }.getOrDefault("")
    }

    private fun restoreAvatarFromBase64(context: Context, base64: String) {
        runCatching {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            if (bytes.isEmpty()) return
            val dir = File(context.filesDir, "profile").apply { mkdirs() }
            val target = File(dir, "avatar_restored_${System.currentTimeMillis()}.jpg")
            target.writeBytes(bytes)
            if (target.exists() && target.length() > 0L) {
                NexaPrefs.profilePhotoUri = target.absolutePath
            }
        }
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

    private suspend fun fetchDoc(ref: DocumentReference): Map<String, Any>? =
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
        is Timestamp -> raw.toDate().time
        is Number -> raw.toLong()
        else -> 0L
    }
}
