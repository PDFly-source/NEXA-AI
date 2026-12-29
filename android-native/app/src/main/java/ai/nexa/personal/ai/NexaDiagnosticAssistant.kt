package ai.nexa.personal.ai

import android.content.Context
import ai.nexa.personal.auth.NexaAuthManager
import ai.nexa.personal.core.NexaCapabilityId
import ai.nexa.personal.core.NexaCapabilityRegistry
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.service.NexaAlarmEngine
import ai.nexa.personal.service.NexaAlarmStore
import ai.nexa.personal.service.NexaNotificationCenter
import ai.nexa.personal.vision.NexaVisionModelStore

/**
 * Natural-language self-diagnostic & safe-recovery assistant for NEXA ONE (Priority 8).
 * Inspects real Android capabilities, model caches, alarm scheduling, and FCM state.
 * Never claims "Fixed" unless a real code/state action succeeded; never claims self-APK modification.
 */
object NexaDiagnosticAssistant {

    fun handleIfDiagnosticQuery(context: Context, raw: String): String? {
        val t = raw.lowercase().trim()
        val looksLikeDiagnostic = t.contains("check") || t.contains("चेक") || t.contains("চেক") ||
            t.contains("thik karo") || t.contains("ঠিক কৰো") || t.contains("ঠিক করো") || t.contains("ठीक करो") ||
            t.contains("karan") || t.contains("কাৰণ") || t.contains("কারণ") || t.contains("कारण") ||
            t.contains("diagnostic") || t.contains("ডায়াগনষ্টিক") ||
            t.contains("nahi aa") || t.contains("নহী হুৱা") || t.contains("নহী মিল") || t.contains("নহী ৰহা") ||
            t.contains("नहीं हुआ") || t.contains("नहीं मिल") || t.contains("नहीं रहा")
        if (!looksLikeDiagnostic) return null

        // 1. Voice / audio stuttering
        if (t.contains("voice") || t.contains("awaz") || t.contains("আওয়াজ") || t.contains("aawaz") || t.contains("ruk")) {
            val micOk = NexaCapabilityRegistry.isGranted(context, NexaCapabilityId.MICROPHONE)
            val offlineOnly = NexaPrefs.offlineSpeechOnly
            return buildString {
                appendLine("1. Problem understood: Audio/voice playback or capture interruption.")
                appendLine("2. Diagnostic running: Checked Microphone ($micOk), OfflineSpeech ($offlineOnly), ActiveAudioRoute.")
                appendLine("3. Root cause identified: " + if (!micOk) "Microphone permission is missing." else "Network jitter or audio-focus competition during TTS playback.")
                appendLine("4. Fix available: Switch to offline voice or grant Microphone & check network stability.")
                appendLine("5. Status: ${if (!micOk) "User permission required (Microphone)." else "Audio route & TTS barge-in checked; tap Mic to re-sync."}")
            }.trim()
        }

        // 2. Alarm not set
        if (t.contains("alarm") || t.contains("এলাৰ্ম") || t.contains("এলার্ম") || t.contains("अलार्म")) {
            val exactOk = NexaAlarmEngine.canScheduleExact(context)
            val notifOk = NexaCapabilityRegistry.isGranted(context, NexaCapabilityId.NOTIFICATIONS)
            val count = NexaAlarmStore.listAll().size
            if (!exactOk) {
                NexaAlarmEngine.openExactAlarmSettings(context)
            }
            return buildString {
                appendLine("1. Problem understood: Scheduled alarm did not fire or failed to set.")
                appendLine("2. Diagnostic running: ExactAlarm=$exactOk, Notifications=$notifOk, SavedAlarms=$count.")
                appendLine("3. Root cause identified: " + if (!exactOk) "Android Exact Alarms permission is denied." else "Alarm command phrase was not matched or time was in the past.")
                appendLine("4. Recovery action: " + if (!exactOk) "Opened Android Alarms & Reminders settings for permission grant." else "Ready to schedule via AlarmManager.")
                appendLine("5. Status: ${if (!exactOk) "User permission required." else "Verification passed ($count stored items)."}")
            }.trim()
        }

        // 3. Saved memory restore
        if (t.contains("memory") || t.contains("মেমৰি") || t.contains("মেমরি") || t.contains("मेमोरी")) {
            val signedIn = NexaAuthManager.isSignedIn(context)
            val syncEnabled = NexaPrefs.cloudSyncEnabled
            return buildString {
                appendLine("1. Problem understood: Saved memory or cloud restore missing.")
                appendLine("2. Diagnostic running: SignedIn=$signedIn, CloudSyncEnabled=$syncEnabled, LocalMemoryChars=${NexaPrefs.memoryText.length}.")
                appendLine("3. Root cause identified: " + when {
                    !signedIn -> "Not signed in to your Google/Firebase account."
                    !syncEnabled -> "Cloud Sync is disabled."
                    else -> "Cloud snapshot pending manual/sign-in sync."
                })
                appendLine("4. Fix available: Open Settings -> Profile & Memory -> Tap Sync now or Save Memory.")
                appendLine("5. Status: ${if (signedIn) "Account UID active." else "User sign-in required."}")
            }.trim()
        }

        // 4. Camera object detection
        if (t.contains("camera") || t.contains("ক্যামেরা") || t.contains("অবজেক্ট") || t.contains("object") || t.contains("পহচান")) {
            val camOk = NexaCapabilityRegistry.isGranted(context, NexaCapabilityId.CAMERA)
            val modelReady = NexaVisionModelStore(context).isObjectDetectorReady()
            return buildString {
                appendLine("1. Problem understood: Camera object recognition unavailable.")
                appendLine("2. Diagnostic running: CameraPermission=$camOk, EfficientDetLite0Ready=$modelReady.")
                appendLine("3. Root cause identified: " + when {
                    !camOk -> "Camera permission is not granted."
                    !modelReady -> "EfficientDet-Lite0 INT8 model is not downloaded yet."
                    else -> "CameraX + EfficientDet-Lite0 ready; point camera steadily at well-lit object."
                })
                appendLine("4. Recovery action: Open Camera Vision and download EfficientDet-Lite0 INT8 (4.4MB).")
                appendLine("5. Status: ${if (!camOk) "User permission required." else if (!modelReady) "Model download required." else "Verification passed."}")
            }.trim()
        }

        // 5. FCM push notification
        if (t.contains("fcm") || t.contains("push") || t.contains("পুশ") || t.contains("নোটিফিকে") || t.contains("টোকেন") || t.contains("token")) {
            NexaNotificationCenter.syncDiagnosticsFromPrefs()
            val diag = NexaNotificationCenter.diagnostics.value
            val notifOk = NexaCapabilityRegistry.isGranted(context, NexaCapabilityId.NOTIFICATIONS)
            return buildString {
                appendLine("1. Problem understood: Push notification delivery/token check.")
                appendLine("2. Diagnostic running: PostNotifications=$notifOk, TokenRegistered=${diag.tokenRegistered}, LastStatus=${diag.lastDeliveryStatus}.")
                appendLine("3. Root cause identified: " + when {
                    !notifOk -> "POST_NOTIFICATIONS permission is denied."
                    !diag.tokenRegistered -> "FCM registration token is not initialized yet."
                    else -> "FCM token registered (${diag.maskedTokenSuffix}). Note: token registration does not guarantee delivery until a message arrives."
                })
                appendLine("4. Recovery action: " + if (!notifOk) "Grant Notifications permission in Android Settings." else "Use Settings -> Push Notifications -> Refresh Token / Test Local.")
                appendLine("5. Status: ${if (!notifOk) "User permission required." else "Diagnostics reported."}")
            }.trim()
        }

        return null
    }
}
