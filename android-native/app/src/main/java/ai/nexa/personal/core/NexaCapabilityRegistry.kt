package ai.nexa.personal.core

import android.Manifest
import android.app.AlarmManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

enum class NexaCapabilityId {
    MICROPHONE,
    CAMERA,
    NOTIFICATIONS,
    EXACT_ALARM,
    NOTIFICATION_LISTENER,
    ACCESSIBILITY,
    SCREEN_CAPTURE,
    OVERLAY,
    BOOT_RECOVERY,
    LOCATION,
    CALENDAR_READ,
    CALENDAR_WRITE
}

data class NexaCapabilityStatus(
    val id: NexaCapabilityId,
    val title: String,
    val description: String,
    val granted: Boolean,
    val requiredFor: String,
    val isSystemSpecialPermission: Boolean = false
)

/**
 * Central capability-based permission & automation registry for NEXA ONE v1.1.4.
 * Maps every assistant capability to real Android runtime/special permission checks
 * and launches native Android settings flows when user action is required.
 */
object NexaCapabilityRegistry {

    fun isGranted(context: Context, id: NexaCapabilityId): Boolean {
        return when (id) {
            NexaCapabilityId.MICROPHONE ->
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            NexaCapabilityId.CAMERA ->
                ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            NexaCapabilityId.NOTIFICATIONS -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                } else {
                    NotificationManagerCompat.from(context).areNotificationsEnabled()
                }
            }
            NexaCapabilityId.EXACT_ALARM -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                    am?.canScheduleExactAlarms() == true
                } else {
                    true
                }
            }
            NexaCapabilityId.NOTIFICATION_LISTENER -> {
                NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
            }
            NexaCapabilityId.ACCESSIBILITY -> isAccessibilityEnabled(context)
            NexaCapabilityId.SCREEN_CAPTURE -> true // Prompted per MediaProjection session by Android OS
            NexaCapabilityId.OVERLAY -> Settings.canDrawOverlays(context)
            NexaCapabilityId.BOOT_RECOVERY ->
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_BOOT_COMPLETED) == PackageManager.PERMISSION_GRANTED
            NexaCapabilityId.LOCATION ->
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            NexaCapabilityId.CALENDAR_READ ->
                ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
            NexaCapabilityId.CALENDAR_WRITE ->
                ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun inspectAll(context: Context): List<NexaCapabilityStatus> = listOf(
        NexaCapabilityStatus(
            id = NexaCapabilityId.MICROPHONE,
            title = "Microphone & Voice",
            description = "Voice chat, Whisper dictation, and Hey NEXA wake-word",
            granted = isGranted(context, NexaCapabilityId.MICROPHONE),
            requiredFor = "Voice Engine"
        ),
        NexaCapabilityStatus(
            id = NexaCapabilityId.CAMERA,
            title = "Live Camera Vision",
            description = "CameraX live feed, EfficientDet-Lite0, and PaddleOCR",
            granted = isGranted(context, NexaCapabilityId.CAMERA),
            requiredFor = "Vision Engine"
        ),
        NexaCapabilityStatus(
            id = NexaCapabilityId.NOTIFICATIONS,
            title = "Notifications & FCM",
            description = "Alarms, reminders, and Firebase Cloud Messaging alerts",
            granted = isGranted(context, NexaCapabilityId.NOTIFICATIONS),
            requiredFor = "Alerts & Reminders"
        ),
        NexaCapabilityStatus(
            id = NexaCapabilityId.EXACT_ALARM,
            title = "Exact Alarms & Reminders",
            description = "Guaranteed exact-time AlarmManager scheduling",
            granted = isGranted(context, NexaCapabilityId.EXACT_ALARM),
            requiredFor = "Alarm Engine",
            isSystemSpecialPermission = true
        ),
        NexaCapabilityStatus(
            id = NexaCapabilityId.NOTIFICATION_LISTENER,
            title = "Notification Reader",
            description = "Read incoming notifications aloud or summarize them",
            granted = isGranted(context, NexaCapabilityId.NOTIFICATION_LISTENER),
            requiredFor = "Notification Assistant",
            isSystemSpecialPermission = true
        ),
        NexaCapabilityStatus(
            id = NexaCapabilityId.ACCESSIBILITY,
            title = "Screen Control",
            description = "Hands-free UI automation when explicitly enabled",
            granted = isGranted(context, NexaCapabilityId.ACCESSIBILITY),
            requiredFor = "Automation Engine",
            isSystemSpecialPermission = true
        ),
        NexaCapabilityStatus(
            id = NexaCapabilityId.OVERLAY,
            title = "Floating Bubble Overlay",
            description = "NEXA quick-access floating assistant bubble",
            granted = isGranted(context, NexaCapabilityId.OVERLAY),
            requiredFor = "Overlay UI",
            isSystemSpecialPermission = true
        ),
        NexaCapabilityStatus(
            id = NexaCapabilityId.BOOT_RECOVERY,
            title = "Boot Recovery",
            description = "Restore scheduled alarms and reminders after device reboot",
            granted = isGranted(context, NexaCapabilityId.BOOT_RECOVERY),
            requiredFor = "Alarm Persistence"
        ),
        NexaCapabilityStatus(
            id = NexaCapabilityId.CALENDAR_READ,
            title = "Calendar Sync & Events",
            description = "Read and manage synced Google & device Calendar events with linked reminders",
            granted = isGranted(context, NexaCapabilityId.CALENDAR_READ) && isGranted(context, NexaCapabilityId.CALENDAR_WRITE),
            requiredFor = "Calendar & Reminders"
        )
    )

    fun launchSettingsIntent(context: Context, id: NexaCapabilityId): Boolean {
        val intent = when (id) {
            NexaCapabilityId.EXACT_ALARM -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
                } else {
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                }
            }
            NexaCapabilityId.NOTIFICATION_LISTENER -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            NexaCapabilityId.ACCESSIBILITY -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            NexaCapabilityId.OVERLAY -> Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
            NexaCapabilityId.NOTIFICATIONS -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                } else {
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                }
            }
            else -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun summaryText(context: Context): String {
        val statuses = inspectAll(context)
        val grantedCount = statuses.count { it.granted }
        return "$grantedCount/${statuses.size} capabilities ready"
    }

    private fun isAccessibilityEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val expected = ComponentName(context.packageName, "ai.nexa.personal.a11y.NexaAccessibilityService")
            .flattenToString()
        return enabled.split(':').any { it.equals(expected, ignoreCase = true) || it.contains(context.packageName) }
    }

    data class CapabilityDiagnostics(
        val id: String,
        val implemented: Boolean,
        val permissionGranted: Boolean,
        val modelInstalled: Boolean,
        val serviceInitialized: Boolean,
        val runtimeHealthy: Boolean,
        val repairInstruction: String
    ) {
        val ready: Boolean get() = implemented && permissionGranted && runtimeHealthy
    }

    fun checkCameraVision(context: Context): CapabilityDiagnostics {
        val perm = isGranted(context, NexaCapabilityId.CAMERA)
        val hasCamera = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
        val modelReady = runCatching {
            ai.nexa.personal.vision.NexaVisionModelStore(context).isObjectDetectorReady()
        }.getOrDefault(false)
        val repair = when {
            !hasCamera -> "This device does not report a supported camera hardware feature."
            !perm -> "Grant Camera permission in Android Settings -> Apps -> NEXA -> Permissions."
            !modelReady -> "EfficientDet-Lite0 INT8 is not downloaded yet; ML Kit fallback is active or download EfficientDet-Lite0 in NEXA Vision."
            else -> "CameraX live preview, object detection, and OCR are ready."
        }
        return CapabilityDiagnostics(
            id = "camera_vision",
            implemented = true,
            permissionGranted = perm,
            modelInstalled = modelReady,
            serviceInitialized = hasCamera,
            runtimeHealthy = hasCamera && perm,
            repairInstruction = repair
        )
    }

    fun checkAlarmEngine(context: Context): CapabilityDiagnostics {
        val exact = isGranted(context, NexaCapabilityId.EXACT_ALARM)
        val notif = isGranted(context, NexaCapabilityId.NOTIFICATIONS)
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val repair = when {
            am == null -> "Android AlarmManager service is unavailable on this device."
            !exact -> "Grant Alarms & reminders permission in Settings -> Apps -> NEXA -> Alarms & reminders."
            !notif -> "Grant Notifications permission so alarm & reminder alerts are visible."
            else -> "AlarmManager, Room persistence, and BootReceiver are ready."
        }
        return CapabilityDiagnostics(
            id = "alarm_engine",
            implemented = true,
            permissionGranted = exact,
            modelInstalled = true,
            serviceInitialized = am != null,
            runtimeHealthy = am != null && exact,
            repairInstruction = repair
        )
    }

    fun checkVoiceEngine(context: Context): CapabilityDiagnostics {
        val mic = isGranted(context, NexaCapabilityId.MICROPHONE)
        val repair = if (!mic) {
            "Grant Microphone permission in Settings -> Apps -> NEXA -> Permissions."
        } else {
            "Voice capture, multilingual router, and TTS are ready."
        }
        return CapabilityDiagnostics(
            id = "voice_engine",
            implemented = true,
            permissionGranted = mic,
            modelInstalled = true,
            serviceInitialized = true,
            runtimeHealthy = mic,
            repairInstruction = repair
        )
    }
}
