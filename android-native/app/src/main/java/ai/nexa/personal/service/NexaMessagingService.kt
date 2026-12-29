package ai.nexa.personal.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import ai.nexa.personal.R
import ai.nexa.personal.core.NexaCloudClient
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.ui.MainActivity
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class NexaNotificationCategory(val channelId: String, val displayName: String) {
    NEXA_UPDATES("nexa_updates", "NEXA Updates"),
    AUTOMATION_ALERTS("nexa_automation_alerts", "Automation Alerts"),
    REMINDERS("nexa_fcm_reminders", "Reminders"),
    SECURITY_ALERTS("nexa_security_alerts", "Security Alerts"),
    SYSTEM_NOTIFICATIONS("nexa_system_notifications", "System Notifications");

    companion object {
        fun parse(raw: String?): NexaNotificationCategory {
            val normalized = raw?.trim()?.uppercase().orEmpty()
            return when (normalized) {
                "AUTOMATION", "TASK_COMPLETION", "TASK_FAILURE", "AI_RESPONSE", "SCHEDULED_SUMMARY" -> AUTOMATION_ALERTS
                "REMINDERS", "ALARMS" -> REMINDERS
                "ACCOUNT_SECURITY" -> SECURITY_ALERTS
                "APP_UPDATES" -> NEXA_UPDATES
                "MEMORY_SYNC", "BACKUP_COMPLETION", "DEVICE_SYNC", "SYSTEM_STATUS", "WAKE_SERVICE" -> SYSTEM_NOTIFICATIONS
                else -> entries.firstOrNull {
                    it.name.equals(raw, ignoreCase = true) ||
                        it.channelId.equals(raw, ignoreCase = true) ||
                        it.displayName.equals(raw, ignoreCase = true)
                } ?: SYSTEM_NOTIFICATIONS
            }
        }
    }
}

data class NexaNotificationRecord(
    val id: String,
    val title: String,
    val body: String,
    val category: NexaNotificationCategory,
    val deepLink: String?,
    val timestamp: Long
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("body", body)
        put("category", category.name)
        put("deepLink", deepLink ?: "")
        put("timestamp", timestamp)
    }

    companion object {
        fun fromJson(o: JSONObject): NexaNotificationRecord? = runCatching {
            NexaNotificationRecord(
                id = o.optString("id", UUID.randomUUID().toString()),
                title = o.optString("title", "NEXA"),
                body = o.optString("body", ""),
                category = NexaNotificationCategory.parse(o.optString("category")),
                deepLink = o.optString("deepLink").takeIf { it.isNotBlank() },
                timestamp = o.optLong("timestamp", System.currentTimeMillis())
            )
        }.getOrNull()
    }
}

data class FcmDiagnosticStatus(
    val tokenRegistered: Boolean = false,
    val maskedTokenSuffix: String = "",
    val lastTokenRefreshAtMs: Long = 0L,
    val lastDeliveryStatus: String = "No notifications received yet",
    val lastError: String = ""
)

object NexaNotificationCenter {
    const val EXTRA_DEEP_LINK = "nexa_deep_link"

    private val _history = MutableStateFlow<List<NexaNotificationRecord>>(emptyList())
    val history: StateFlow<List<NexaNotificationRecord>> = _history.asStateFlow()

    private val _diagnostics = MutableStateFlow(FcmDiagnosticStatus())
    val diagnostics: StateFlow<FcmDiagnosticStatus> = _diagnostics.asStateFlow()

    fun syncDiagnosticsFromPrefs() {
        val stored = NexaPrefs.fcmToken
        if (stored.isNotBlank()) {
            _diagnostics.value = _diagnostics.value.copy(
                tokenRegistered = true,
                maskedTokenSuffix = "••••" + stored.takeLast(6),
                lastError = ""
            )
        }
    }

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        NexaNotificationCategory.entries.forEach { cat ->
            val importance = if (cat == NexaNotificationCategory.SYSTEM_NOTIFICATIONS) {
                NotificationManager.IMPORTANCE_DEFAULT
            } else {
                NotificationManager.IMPORTANCE_HIGH
            }
            nm.createNotificationChannel(NotificationChannel(cat.channelId, cat.displayName, importance))
        }
        nm.createNotificationChannel(
            NotificationChannel("fcm_fallback_notification_channel", "NEXA Push", NotificationManager.IMPORTANCE_HIGH)
        )
    }

    fun hasPostNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun isCategoryEnabled(category: NexaNotificationCategory): Boolean {
        val raw = NexaPrefs.notificationCategoryPrefsJson
        if (raw.isBlank()) return true
        return runCatching { JSONObject(raw).optBoolean(category.name, true) }.getOrDefault(true)
    }

    fun setCategoryEnabled(category: NexaNotificationCategory, enabled: Boolean) {
        val obj = runCatching {
            if (NexaPrefs.notificationCategoryPrefsJson.isBlank()) JSONObject()
            else JSONObject(NexaPrefs.notificationCategoryPrefsJson)
        }.getOrDefault(JSONObject())
        obj.put(category.name, enabled)
        NexaPrefs.notificationCategoryPrefsJson = obj.toString()
    }

    fun loadHistory() {
        val raw = NexaPrefs.notificationHistoryJson
        if (raw.isBlank()) {
            _history.value = emptyList()
            return
        }
        val items = runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { NexaNotificationRecord.fromJson(it) }?.let(::add)
                }
            }
        }.getOrDefault(emptyList())
        _history.value = items
    }

    fun clearHistory() {
        _history.value = emptyList()
        NexaPrefs.notificationHistoryJson = ""
    }

    fun recordAndDisplay(
        context: Context,
        title: String,
        body: String,
        category: NexaNotificationCategory,
        deepLink: String? = null
    ): Boolean {
        val record = NexaNotificationRecord(
            id = UUID.randomUUID().toString(),
            title = title.take(120),
            body = body.take(500),
            category = category,
            deepLink = deepLink?.take(200),
            timestamp = System.currentTimeMillis()
        )
        loadHistoryIfEmpty()
        val updated = (listOf(record) + _history.value).take(50)
        _history.value = updated
        val arr = JSONArray().apply { updated.forEach { put(it.toJson()) } }
        NexaPrefs.notificationHistoryJson = arr.toString()
        val appCtx = context.applicationContext
        val currentUid = ai.nexa.personal.auth.NexaAuthManager.currentUser(appCtx)?.uid.orEmpty()
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            runCatching {
                ai.nexa.personal.memory.room.MemoryRoomDatabase.get(appCtx)
                    .memoryDao()
                    .upsertNotificationHistory(
                        ai.nexa.personal.memory.room.NotificationHistoryEntity(
                            id = record.id,
                            uid = currentUid,
                            title = record.title,
                            message = record.body,
                            category = record.category.name,
                            createdAt = record.timestamp,
                            deliveryStatus = "delivered",
                            relatedScheduleId = record.deepLink,
                            isRead = false
                        )
                    )
            }
        }

        if (!isCategoryEnabled(category)) {
            _diagnostics.value = _diagnostics.value.copy(lastDeliveryStatus = "Suppressed (${category.displayName} disabled)")
            return false
        }
        if (!hasPostNotificationPermission(context)) {
            _diagnostics.value = _diagnostics.value.copy(lastDeliveryStatus = "Blocked (POST_NOTIFICATIONS permission denied)")
            return false
        }

        ensureChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        val tapIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (!deepLink.isNullOrBlank()) putExtra(EXTRA_DEEP_LINK, deepLink)
        }
        val pi = PendingIntent.getActivity(
            context,
            record.id.hashCode(),
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, category.channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(record.title)
            .setContentText(record.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(record.body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        nm.notify(record.id.hashCode(), notification)
        _diagnostics.value = _diagnostics.value.copy(
            lastDeliveryStatus = "Delivered (${category.displayName}): ${record.title}",
            lastError = ""
        )
        return true
    }

    private fun loadHistoryIfEmpty() {
        if (_history.value.isEmpty() && NexaPrefs.notificationHistoryJson.isNotBlank()) {
            loadHistory()
        }
    }

    fun onTokenRefreshed(token: String) {
        if (token.isBlank()) return
        NexaPrefs.fcmToken = token
        _diagnostics.value = _diagnostics.value.copy(
            tokenRegistered = true,
            maskedTokenSuffix = "••••" + token.takeLast(6),
            lastTokenRefreshAtMs = System.currentTimeMillis(),
            lastError = ""
        )
    }

    fun refreshFcmToken(onResult: (Result<String>) -> Unit = {}) {
        syncDiagnosticsFromPrefs()
        runCatching {
            val messaging = FirebaseMessaging.getInstance()
            messaging.subscribeToTopic("nexa_all")
            messaging.token.addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    val token = task.result.orEmpty()
                    if (token.isNotBlank()) {
                        onTokenRefreshed(token)
                        onResult(Result.success(token))
                    } else {
                        val err = IllegalStateException("Empty FCM token")
                        _diagnostics.value = _diagnostics.value.copy(lastError = err.message ?: "Empty token")
                        onResult(Result.failure(err))
                    }
                } else {
                    val err = task.exception ?: IllegalStateException("FCM token fetch failed")
                    _diagnostics.value = _diagnostics.value.copy(lastError = err.localizedMessage ?: "FCM token fetch failed")
                    onResult(Result.failure(err))
                }
            }
        }.onFailure { err ->
            _diagnostics.value = _diagnostics.value.copy(lastError = err.localizedMessage ?: "FCM unavailable")
            onResult(Result.failure(err))
        }
    }
}

class NexaMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        NexaPrefs.init(applicationContext)
        NexaNotificationCenter.onTokenRefreshed(token)
        runCatching { FirebaseMessaging.getInstance().subscribeToTopic("nexa_all") }
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { NexaCloudClient.registerCurrentDevice(applicationContext, token) }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        NexaPrefs.init(applicationContext)
        val title = message.notification?.title ?: message.data["title"] ?: "NEXA ONE"
        val body = message.notification?.body ?: message.data["body"] ?: ""
        if (title.isBlank() && body.isBlank()) return
        val category = NexaNotificationCategory.parse(message.data["category"])
        val deepLink = message.data["deep_link"]
        NexaNotificationCenter.recordAndDisplay(applicationContext, title, body, category, deepLink)
    }
}
