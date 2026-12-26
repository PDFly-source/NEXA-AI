package ai.nexa.personal.core

import android.content.Context
import android.os.Build
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

data class CloudApiResult(
    val ok: Boolean,
    val statusCode: Int,
    val body: JSONObject? = null,
    val queuedOffline: Boolean = false,
    val error: String = ""
)

/**
 * Native HTTPS client for NEXA ONE Cloudflare Cloud Intelligence Worker.
 *
 * - Authenticates every user-scoped call with fresh FirebaseAuth.currentUser ID token.
 * - Queues mutations in encrypted/app-private NexaPrefs when offline and drains on reconnect.
 * - Uses X-Idempotency-Key to prevent duplicate automations/reminders during retries.
 * - Never exposes service-account keys or WebViews.
 */
object NexaCloudClient {

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    internal const val PREF_OFFLINE_QUEUE = "nexa_cloud_offline_queue"
    const val DEFAULT_PUSH_WORKER_URL = "https://nexa-push-reminder.sbn50088.workers.dev"

    fun baseUrl(): String = normalizeBaseUrl(NexaPrefs.remoteConfigUrl).ifBlank { DEFAULT_PUSH_WORKER_URL }

    internal fun normalizeBaseUrl(rawUrl: String): String = rawUrl
        .trim()
        .trimEnd('/')
        .takeIf { it.startsWith("https://") }
        ?.substringBefore("/api/v1")
        .orEmpty()

    suspend fun registerCurrentDevice(context: Context, fcmToken: String): CloudApiResult {
        val body = buildDeviceRegisterPayload(
            deviceId = "${Build.MANUFACTURER}-${Build.MODEL}".replace(" ", "_").take(60),
            fcmToken = fcmToken,
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
            androidVersion = Build.VERSION.RELEASE ?: Build.VERSION.SDK_INT.toString(),
            timezone = TimeZone.getDefault().id
        )
        return postWithRetry(context, "/api/v1/assistant/devices/register", body, queueOnFailure = true)
    }

    internal fun buildDeviceRegisterPayload(
        deviceId: String,
        fcmToken: String,
        deviceModel: String,
        androidVersion: String,
        timezone: String
    ): JSONObject = JSONObject().apply {
        put("deviceId", deviceId)
        put("fcmToken", fcmToken)
        put("deviceModel", deviceModel)
        put("androidVersion", androidVersion)
        put("appVersion", "1.1.4")
        put("timezone", timezone)
    }

    suspend fun syncReminderToCloud(
        context: Context,
        id: String,
        title: String,
        kind: String,
        triggerAtMillis: Long,
        recurrence: String
    ): CloudApiResult {
        val body = buildReminderPayload(id, title, kind, triggerAtMillis, recurrence, TimeZone.getDefault().id)
        return postWithRetry(context, "/api/v1/assistant/reminders", body, queueOnFailure = true)
    }

    internal fun canonicalReminderKind(kind: String): String =
        if (kind.trim().equals("ALARM", ignoreCase = true)) "ALARM" else "REMINDER"

    internal fun canonicalRecurrence(recurrence: String): String =
        recurrence.trim().uppercase().let {
            if (it in setOf("NONE", "DAILY", "WEEKDAYS", "WEEKLY", "MONTHLY")) it else "NONE"
        }

    internal fun buildReminderPayload(
        id: String,
        title: String,
        kind: String,
        triggerAtMillis: Long,
        recurrence: String,
        timezone: String
    ): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title.take(160))
        put("kind", canonicalReminderKind(kind))
        put("triggerAtMillis", triggerAtMillis)
        put("recurrence", canonicalRecurrence(recurrence))
        put("timezone", timezone)
        put("idempotencyKey", "rem:$id:$triggerAtMillis")
    }

    suspend fun cancelReminderInCloud(context: Context, id: String): CloudApiResult {
        val body = buildCancelReminderPayload(id)
        return postWithRetry(context, "/api/v1/assistant/reminders/$id/cancel", body, queueOnFailure = true)
    }

    suspend fun snoozeReminderInCloud(context: Context, id: String, minutes: Int = 10): CloudApiResult {
        val body = JSONObject().apply {
            put("id", id)
            put("minutes", minutes.coerceIn(1, 120))
            put("idempotencyKey", "snooze:$id:${System.currentTimeMillis() / 60_000}")
        }
        return postWithRetry(context, "/api/v1/assistant/reminders/$id/snooze", body, queueOnFailure = true)
    }

    suspend fun completeReminderInCloud(context: Context, id: String): CloudApiResult {
        val body = JSONObject().apply {
            put("id", id)
            put("idempotencyKey", "complete:$id")
        }
        return postWithRetry(context, "/api/v1/assistant/reminders/$id/complete", body, queueOnFailure = true)
    }

    internal fun buildCancelReminderPayload(id: String): JSONObject = JSONObject().apply {
        put("id", id)
        put("idempotencyKey", "cancel:$id")
    }

    suspend fun createAutomation(
        context: Context,
        title: String,
        promptOrAction: String,
        scheduleType: String,
        cronOrTime: String = ""
    ): CloudApiResult {
        val body = buildAutomationPayload(title, promptOrAction, scheduleType, cronOrTime, TimeZone.getDefault().id)
        return postWithRetry(context, "/api/v1/assistant/automations", body, queueOnFailure = true)
    }

    internal fun buildAutomationPayload(
        title: String,
        promptOrAction: String,
        scheduleType: String,
        cronOrTime: String,
        timezone: String
    ): JSONObject {
        val idem = "auto:${UUID.nameUUIDFromBytes("$title:$scheduleType:$cronOrTime".toByteArray())}"
        return JSONObject().apply {
            put("title", title.take(140))
            put("promptOrAction", promptOrAction.take(1000))
            put("scheduleType", scheduleType)
            put("cronOrTime", cronOrTime)
            put("timezone", timezone)
            put("idempotencyKey", idem)
        }
    }

    suspend fun drainOfflineQueue(context: Context): Int {
        val base = baseUrl()
        if (base.isBlank()) return 0
        val raw = context.getSharedPreferences("nexa_cloud_sync", Context.MODE_PRIVATE)
            .getString(PREF_OFFLINE_QUEUE, "") ?: ""
        if (raw.isBlank()) return 0
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return 0
        val remaining = JSONArray()
        var drained = 0
        for (i in 0 until arr.length()) {
            val entry = arr.optJSONObject(i) ?: continue
            val path = entry.optString("path")
            val body = entry.optJSONObject("body") ?: JSONObject()
            val res = postWithRetry(context, path, body, queueOnFailure = false)
            if (res.ok) drained++ else remaining.put(entry)
        }
        context.getSharedPreferences("nexa_cloud_sync", Context.MODE_PRIVATE)
            .edit()
            .putString(PREF_OFFLINE_QUEUE, if (remaining.length() == 0) "" else remaining.toString())
            .apply()
        return drained
    }

    fun clearOfflineQueue(context: Context) {
        context.getSharedPreferences("nexa_cloud_sync", Context.MODE_PRIVATE)
            .edit()
            .remove(PREF_OFFLINE_QUEUE)
            .apply()
    }

    internal fun enqueueOfflineAction(context: Context, path: String, body: JSONObject) {
        val prefs = context.getSharedPreferences("nexa_cloud_sync", Context.MODE_PRIVATE)
        val arr = runCatching { JSONArray(prefs.getString(PREF_OFFLINE_QUEUE, "") ?: "[]") }.getOrDefault(JSONArray())
        val idemKey = body.optString("idempotencyKey")
        if (idemKey.isNotBlank()) {
            for (i in 0 until arr.length()) {
                val existing = arr.optJSONObject(i) ?: continue
                if (existing.optString("path") == path &&
                    existing.optJSONObject("body")?.optString("idempotencyKey") == idemKey
                ) {
                    return
                }
            }
        }
        val entry = JSONObject().put("path", path).put("body", body).put("queuedAt", System.currentTimeMillis())
        arr.put(entry)
        prefs.edit().putString(PREF_OFFLINE_QUEUE, arr.toString()).apply()
    }

    private suspend fun fetchFirebaseIdToken(): String? {
        val user = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull() ?: return null
        return suspendCancellableCoroutine { cont ->
            user.getIdToken(false)
                .addOnSuccessListener { res -> if (cont.isActive) cont.resume(res.token) }
                .addOnFailureListener { if (cont.isActive) cont.resume(null) }
        }
    }

    private suspend fun postWithRetry(
        context: Context,
        path: String,
        body: JSONObject,
        queueOnFailure: Boolean
    ): CloudApiResult {
        val base = baseUrl()
        if (base.isBlank()) {
            if (queueOnFailure) enqueueOfflineAction(context, path, body)
            return CloudApiResult(ok = false, statusCode = 0, queuedOffline = queueOnFailure, error = "Worker HTTPS URL not configured")
        }
        val token = fetchFirebaseIdToken()
        if (token.isNullOrBlank()) {
            if (queueOnFailure) enqueueOfflineAction(context, path, body)
            return CloudApiResult(ok = false, statusCode = 401, queuedOffline = queueOnFailure, error = "Firebase ID token unavailable")
        }

        val idemKey = body.optString("idempotencyKey").ifBlank { UUID.randomUUID().toString() }
        var lastErr = ""
        for (attempt in 0 until 3) {
            try {
                val req = Request.Builder()
                    .url("$base$path")
                    .header("Authorization", "Bearer $token")
                    .header("X-Idempotency-Key", idemKey)
                    .post(body.toString().toRequestBody(jsonMedia))
                    .build()
                http.newCall(req).execute().use { resp ->
                    val respText = resp.body?.string().orEmpty()
                    val parsed = runCatching { JSONObject(respText) }.getOrNull()
                    if (resp.isSuccessful) {
                        return CloudApiResult(ok = true, statusCode = resp.code, body = parsed)
                    }
                    lastErr = "HTTP ${resp.code}"
                    if (resp.code in 400..499 && resp.code != 429) {
                        return CloudApiResult(ok = false, statusCode = resp.code, body = parsed, error = lastErr)
                    }
                }
            } catch (e: Exception) {
                lastErr = e.localizedMessage ?: "network error"
            }
            delay(400L * (attempt + 1))
        }
        if (queueOnFailure) enqueueOfflineAction(context, path, body)
        return CloudApiResult(ok = false, statusCode = 0, queuedOffline = queueOnFailure, error = lastErr)
    }
}
