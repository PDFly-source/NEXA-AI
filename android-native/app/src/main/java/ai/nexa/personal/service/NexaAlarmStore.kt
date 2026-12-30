package ai.nexa.personal.service

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import ai.nexa.personal.R
import ai.nexa.personal.core.NexaCloudClient
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.ui.NexaAlarmActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

enum class NexaScheduleKind { ALARM, REMINDER }

enum class NexaRecurrence { NONE, DAILY, WEEKDAYS, WEEKLY, MONTHLY, YEARLY }

enum class NexaReminderStyle(val displayName: String) {
    BANNER("Banner"),
    ALARM("Alarm Reminder"),
    SILENT("No Reminder")
}

enum class NexaReminderStatus(val displayName: String) {
    ACTIVE("Active"),
    PAUSED("Paused"),
    COMPLETED("Completed"),
    CANCELLED("Cancelled")
}

data class TestTriggerResult(
    val ok: Boolean,
    val message: String,
    val missingPermission: String = "",
    val openNotificationSettings: Boolean = false,
    val openChannelSettings: Boolean = false
)

data class NexaScheduledItem(
    val id: String,
    val kind: NexaScheduleKind,
    val title: String,
    val hour: Int,
    val minute: Int,
    val triggerAtMillis: Long,
    val recurrence: NexaRecurrence = NexaRecurrence.NONE,
    val enabled: Boolean = true,
    val speakAloud: Boolean = true,
    val style: NexaReminderStyle = if (kind == NexaScheduleKind.ALARM) NexaReminderStyle.ALARM else NexaReminderStyle.BANNER,
    val timezoneId: String = NexaReminderTimeCalculator.DEFAULT_TIMEZONE_ID,
    val location: String = "",
    val remarks: String = "",
    val status: NexaReminderStatus = if (enabled) NexaReminderStatus.ACTIVE else NexaReminderStatus.PAUSED,
    val anchorMonth: Int = 0,
    val anchorDay: Int = 0,
    val selectedWeekday: Int = 0,
    val soundEnabled: Boolean = true,
    val vibrate: Boolean = true
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("kind", kind.name)
        put("title", title)
        put("hour", hour)
        put("minute", minute)
        put("triggerAtMillis", triggerAtMillis)
        put("recurrence", recurrence.name)
        put("enabled", enabled)
        put("speakAloud", speakAloud)
        put("style", style.name)
        put("timezoneId", timezoneId)
        put("location", location)
        put("remarks", remarks)
        put("status", status.name)
        put("anchorMonth", anchorMonth)
        put("anchorDay", anchorDay)
        put("selectedWeekday", selectedWeekday)
        put("soundEnabled", soundEnabled)
        put("vibrate", vibrate)
    }

    companion object {
        fun fromJson(o: JSONObject): NexaScheduledItem? = runCatching {
            val kind = runCatching { NexaScheduleKind.valueOf(o.optString("kind", "REMINDER")) }
                .getOrDefault(NexaScheduleKind.REMINDER)
            val enabled = o.optBoolean("enabled", true)
            val style = runCatching {
                NexaReminderStyle.valueOf(
                    o.optString("style", if (kind == NexaScheduleKind.ALARM) "ALARM" else "BANNER")
                )
            }.getOrDefault(if (kind == NexaScheduleKind.ALARM) NexaReminderStyle.ALARM else NexaReminderStyle.BANNER)
            val status = runCatching {
                NexaReminderStatus.valueOf(o.optString("status", if (enabled) "ACTIVE" else "PAUSED"))
            }.getOrDefault(if (enabled) NexaReminderStatus.ACTIVE else NexaReminderStatus.PAUSED)
            val rec = runCatching { NexaRecurrence.valueOf(o.optString("recurrence", "NONE")) }
                .getOrDefault(NexaRecurrence.NONE)
            NexaScheduledItem(
                id = o.getString("id"),
                kind = kind,
                title = o.optString("title", "NEXA Reminder"),
                hour = o.optInt("hour", 9),
                minute = o.optInt("minute", 0),
                triggerAtMillis = o.getLong("triggerAtMillis"),
                recurrence = rec,
                enabled = enabled,
                speakAloud = o.optBoolean("speakAloud", true),
                style = style,
                timezoneId = o.optString("timezoneId", NexaReminderTimeCalculator.DEFAULT_TIMEZONE_ID)
                    .ifBlank { NexaReminderTimeCalculator.DEFAULT_TIMEZONE_ID },
                location = o.optString("location", ""),
                remarks = o.optString("remarks", ""),
                status = status,
                anchorMonth = o.optInt("anchorMonth", 0),
                anchorDay = o.optInt("anchorDay", 0),
                selectedWeekday = o.optInt("selectedWeekday", 0),
                soundEnabled = o.optBoolean("soundEnabled", true),
                vibrate = o.optBoolean("vibrate", true)
            )
        }.getOrNull()
    }
}

enum class NexaSchedulingState {
    SAVED,
    SCHEDULED_EXACT,
    SCHEDULED_INEXACT,
    PERMISSION_REQUIRED,
    FAILED,
    DELIVERED
}

sealed class ScheduleResult {
    data class Scheduled(
        val item: NexaScheduledItem,
        val message: String,
        val state: NexaSchedulingState = NexaSchedulingState.SCHEDULED_EXACT
    ) : ScheduleResult()
    data class PermissionRequired(val message: String, val state: NexaSchedulingState = NexaSchedulingState.PERMISSION_REQUIRED) : ScheduleResult()
    data class Failed(val message: String, val state: NexaSchedulingState = NexaSchedulingState.FAILED) : ScheduleResult()
}

object NexaAlarmStore {
    private val _revision = MutableStateFlow(0L)
    val revision: StateFlow<Long> = _revision.asStateFlow()

    fun listAll(): List<NexaScheduledItem> {
        val raw = NexaPrefs.alarmRecordsJson
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { NexaScheduledItem.fromJson(it) }?.let(::add)
                }
            }.sortedBy { it.triggerAtMillis }
        }.getOrDefault(emptyList())
    }

    fun selectNextUpcoming(
        items: List<NexaScheduledItem>,
        nowMillis: Long = System.currentTimeMillis()
    ): NexaScheduledItem? = items
        .asSequence()
        .filter { it.enabled && it.status == NexaReminderStatus.ACTIVE && it.triggerAtMillis > nowMillis }
        .minByOrNull { it.triggerAtMillis }

    fun nextUpcoming(nowMillis: Long = System.currentTimeMillis()): NexaScheduledItem? =
        selectNextUpcoming(listAll(), nowMillis)

    fun saveAll(items: List<NexaScheduledItem>) {
        val arr = JSONArray()
        items.forEach { arr.put(it.toJson()) }
        NexaPrefs.alarmRecordsJson = arr.toString()
        _revision.value = _revision.value + 1L
    }

    fun upsert(item: NexaScheduledItem) {
        val current = listAll().filterNot { it.id == item.id } + item
        saveAll(current)
    }

    fun remove(id: String) {
        saveAll(listAll().filterNot { it.id == id })
    }
}

/**
 * Native Android AlarmManager + WorkManager alarm & reminder engine.
 * Never claims an alarm is scheduled unless AlarmManager confirms exact scheduling.
 */
object NexaAlarmEngine {
    const val CHANNEL_ALARMS = "nexa_alarms"
    const val CHANNEL_REMINDERS = "nexa_reminders"
    const val ACTION_FIRE = "ai.nexa.personal.action.ALARM_FIRE"
    const val ACTION_SNOOZE = "ai.nexa.personal.action.ALARM_SNOOZE"
    const val ACTION_DISMISS = "ai.nexa.personal.action.ALARM_DISMISS"
    const val EXTRA_ID = "alarm_id"

    fun canScheduleExact(context: Context): Boolean {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) am.canScheduleExactAlarms() else true
    }

    fun openExactAlarmSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                        .setData(Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    fun computeNextTriggerMillis(
        hour: Int,
        minute: Int,
        tomorrow: Boolean = false,
        nowMillis: Long = System.currentTimeMillis(),
        timezoneId: String = NexaReminderTimeCalculator.DEFAULT_TIMEZONE_ID
    ): Long {
        val cal = Calendar.getInstance(NexaReminderTimeCalculator.safeTimeZone(timezoneId)).apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (tomorrow) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        } else if (cal.timeInMillis <= nowMillis) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    fun nextRecurrenceMillis(item: NexaScheduledItem, nowMillis: Long = System.currentTimeMillis()): Long? =
        NexaReminderTimeCalculator.computeNextOccurrence(
            baseTriggerMillis = maxOf(item.triggerAtMillis, nowMillis),
            hour24 = item.hour,
            minute = item.minute,
            recurrence = item.recurrence,
            zoneId = item.timezoneId,
            anchorDayOfMonth = item.anchorDay,
            anchorMonth1Based = item.anchorMonth,
            selectedWeekdayCalendar = item.selectedWeekday,
            nowMillis = nowMillis
        )

    fun schedule(context: Context, item: NexaScheduledItem): ScheduleResult {
        if (!NexaPrefs.secureStorageAvailable) {
            return ScheduleResult.Failed("Encrypted local storage is unavailable.")
        }
        if (item.triggerAtMillis <= System.currentTimeMillis()) {
            return ScheduleResult.Failed("Scheduled time must be in the future.")
        }

        val normalized = item.copy(
            enabled = true,
            status = NexaReminderStatus.ACTIVE,
            timezoneId = NexaReminderTimeCalculator.safeTimeZone(item.timezoneId).id
        )

        // "No Reminder" (SILENT): save & manage the scheduled event without notification or alarm sound.
        if (normalized.style == NexaReminderStyle.SILENT) {
            NexaAlarmStore.upsert(normalized)
            mirrorAlarmToRoom(context, normalized, deleted = false)
            val whenText = NexaReminderTimeCalculator.formatFullDateTime(normalized.triggerAtMillis, normalized.timezoneId)
            return ScheduleResult.Scheduled(normalized, "Saved quietly (No Reminder) for $whenText: ${normalized.title}.")
        }

        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            ?: return ScheduleResult.Failed("AlarmManager service is unavailable.")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
            openExactAlarmSettings(context)
            return ScheduleResult.PermissionRequired(
                "Android requires Alarms & Reminders permission. Please allow it in the opened settings, then repeat your command."
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS)
            != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            return ScheduleResult.PermissionRequired(
                "Notifications permission is required so your alarm or reminder can alert you. Please grant Notifications in Permissions."
            )
        }

        val deduplicated = NexaAlarmStore.listAll().firstOrNull {
            it.id != normalized.id &&
                it.enabled &&
                it.status == NexaReminderStatus.ACTIVE &&
                it.kind == normalized.kind &&
                it.hour == normalized.hour &&
                it.minute == normalized.minute &&
                it.recurrence == normalized.recurrence &&
                it.timezoneId == normalized.timezoneId &&
                it.title.equals(normalized.title, ignoreCase = true)
        }?.let { existing -> normalized.copy(id = existing.id) } ?: normalized

        return try {
            val pi = buildPendingIntent(context, deduplicated.id, ACTION_FIRE, PendingIntent.FLAG_UPDATE_CURRENT)
                ?: return ScheduleResult.Failed("Unable to allocate PendingIntent.")
            if (deduplicated.style == NexaReminderStyle.ALARM || deduplicated.kind == NexaScheduleKind.ALARM) {
                val showIntent = PendingIntent.getActivity(
                    context,
                    NexaReminderIdentity.notificationId("show:${deduplicated.id}"),
                    Intent(context, NexaAlarmActivity::class.java)
                        .putExtra(EXTRA_ID, deduplicated.id)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                am.setAlarmClock(AlarmManager.AlarmClockInfo(deduplicated.triggerAtMillis, showIntent), pi)
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, deduplicated.triggerAtMillis, pi)
                scheduleWorkBackup(context, deduplicated)
            }
            NexaAlarmStore.upsert(deduplicated)
            mirrorAlarmToRoom(context, deduplicated, deleted = false)
            CoroutineScope(Dispatchers.IO).launch {
                runCatching {
                    ai.nexa.personal.auth.NexaCloudAccountSync.markDirtyAndSaveVault(context, ai.nexa.personal.auth.SyncCategory.REMINDERS)
                }
                runCatching {
                    NexaCloudClient.syncReminderToCloud(
                        context = context,
                        id = deduplicated.id,
                        title = deduplicated.title,
                        kind = deduplicated.kind.name,
                        triggerAtMillis = deduplicated.triggerAtMillis,
                        recurrence = deduplicated.recurrence.name
                    )
                }
            }
            val timeStr = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(deduplicated.triggerAtMillis))
            val recLabel = if (deduplicated.recurrence != NexaRecurrence.NONE) " (${deduplicated.recurrence.name.lowercase()})" else ""
            val kindLabel = if (deduplicated.kind == NexaScheduleKind.ALARM) "Alarm" else "Reminder"
            ScheduleResult.Scheduled(deduplicated, "$kindLabel set for $timeStr$recLabel: ${deduplicated.title}.")
        } catch (se: SecurityException) {
            openExactAlarmSettings(context)
            ScheduleResult.PermissionRequired("Exact alarm permission denied. Please grant it in Settings.")
        } catch (e: Exception) {
            ScheduleResult.Failed("Could not schedule ${deduplicated.kind.name.lowercase()}: ${e.localizedMessage ?: "unknown error"}")
        }
    }

    private fun scheduleWorkBackup(context: Context, item: NexaScheduledItem) {
        // Schedule recovery backup 45s AFTER target trigger so it never competes with exact AlarmManager delivery.
        val delayMs = (item.triggerAtMillis - System.currentTimeMillis()).coerceAtLeast(1_000L) + 45_000L
        val req = OneTimeWorkRequestBuilder<NexaReminderBackupWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(EXTRA_ID to item.id))
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork("nexa_rem_${item.id}", ExistingWorkPolicy.REPLACE, req)
    }

    fun cancel(context: Context, id: String): Boolean {
        stopAlarmRing()
        val existing = NexaAlarmStore.listAll().firstOrNull { it.id == id } ?: return false
        cancelSystemAlarms(context, existing.id)
        NexaAlarmStore.remove(id)
        mirrorAlarmToRoom(context, existing, deleted = true)
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { NexaCloudClient.cancelReminderInCloud(context, id) }
        }
        return true
    }

    /** Marks a reminder CANCELLED while retaining it for history/filtering; Delete removes permanently. */
    fun cancelKeepRecord(context: Context, id: String): Boolean {
        stopAlarmRing()
        val existing = NexaAlarmStore.listAll().firstOrNull { it.id == id } ?: return false
        cancelSystemAlarms(context, existing.id)
        val cancelled = existing.copy(enabled = false, status = NexaReminderStatus.CANCELLED)
        NexaAlarmStore.upsert(cancelled)
        mirrorAlarmToRoom(context, cancelled, deleted = true)
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { NexaCloudClient.cancelReminderInCloud(context, id) }
        }
        return true
    }

    fun delete(context: Context, id: String): Boolean = cancel(context, id)

    fun complete(context: Context, id: String): Boolean {
        stopAlarmRing()
        val existing = NexaAlarmStore.listAll().firstOrNull { it.id == id } ?: return false
        cancelScheduledAlarmsOnly(context, existing.id)
        val done = existing.copy(enabled = false, status = NexaReminderStatus.COMPLETED)
        NexaAlarmStore.upsert(done)
        mirrorAlarmToRoom(context, done, deleted = false)
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { NexaCloudClient.completeReminderInCloud(context, id) }
        }
        return true
    }

    /** Cancels only future AlarmManager & WorkManager schedules; keeps any posted notification visible in tray. */
    fun cancelScheduledAlarmsOnly(context: Context, id: String) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val pi = buildPendingIntent(context, id, ACTION_FIRE, PendingIntent.FLAG_NO_CREATE)
        if (pi != null) {
            am?.cancel(pi)
            pi.cancel()
        }
        runCatching {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork("nexa_rem_$id")
        }
    }

    fun cancelNotification(context: Context, id: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.cancel(NexaReminderIdentity.notificationId(id))
        nm?.cancel(id.hashCode())
    }

    private fun cancelSystemAlarms(context: Context, id: String) {
        cancelScheduledAlarmsOnly(context, id)
        cancelNotification(context, id)
    }

    fun pause(context: Context, id: String): Boolean {
        val existing = NexaAlarmStore.listAll().firstOrNull { it.id == id } ?: return false
        cancelSystemAlarms(context, existing.id)
        val paused = existing.copy(enabled = false, status = NexaReminderStatus.PAUSED)
        NexaAlarmStore.upsert(paused)
        mirrorAlarmToRoom(context, paused, deleted = false)
        return true
    }

    fun resume(context: Context, id: String): ScheduleResult {
        val existing = NexaAlarmStore.listAll().firstOrNull { it.id == id }
            ?: return ScheduleResult.Failed("Alarm not found.")
        val nextMillis = if (existing.triggerAtMillis > System.currentTimeMillis()) {
            existing.triggerAtMillis
        } else {
            nextRecurrenceMillis(existing, System.currentTimeMillis())
                ?: computeNextTriggerMillis(existing.hour, existing.minute)
        }
        return schedule(context, existing.copy(enabled = true, status = NexaReminderStatus.ACTIVE, triggerAtMillis = nextMillis))
    }

    private fun mirrorAlarmToRoom(context: Context, item: NexaScheduledItem, deleted: Boolean) {
        val appCtx = context.applicationContext
        val currentUid = ai.nexa.personal.auth.NexaAuthManager.currentUser(appCtx)?.uid.orEmpty()
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            runCatching {
                val db = ai.nexa.personal.memory.room.MemoryRoomDatabase.get(appCtx)
                val dao = db.memoryDao()
                if (deleted) {
                    dao.softDeleteAlarmRecord(item.id, System.currentTimeMillis())
                } else {
                    val now = System.currentTimeMillis()
                    dao.upsertAlarmRecord(
                        ai.nexa.personal.memory.room.AlarmRecordEntity(
                            id = item.id,
                            uid = currentUid,
                            kind = item.kind.name,
                            title = item.title,
                            hour = item.hour,
                            minute = item.minute,
                            triggerAtMillis = item.triggerAtMillis,
                            recurrence = item.recurrence.name,
                            enabled = item.enabled,
                            speakAloud = item.speakAloud,
                            completed = item.status == NexaReminderStatus.COMPLETED,
                            createdAt = now,
                            updatedAt = now,
                            schemaVersion = 2,
                            syncStatus = "local",
                            deleted = false
                        )
                    )
                }
            }
        }
    }

    fun snooze(context: Context, id: String, minutes: Int = 10): ScheduleResult {
        stopAlarmRing()
        val existing = NexaAlarmStore.listAll().firstOrNull { it.id == id }
            ?: return ScheduleResult.Failed("Alarm not found.")
        val safeMins = minutes.coerceIn(1, 120)
        val nextMillis = System.currentTimeMillis() + safeMins * 60_000L
        val cal = Calendar.getInstance(NexaReminderTimeCalculator.safeTimeZone(existing.timezoneId)).apply {
            timeInMillis = nextMillis
        }
        val snoozed = existing.copy(
            triggerAtMillis = nextMillis,
            hour = cal.get(Calendar.HOUR_OF_DAY),
            minute = cal.get(Calendar.MINUTE),
            enabled = true,
            status = NexaReminderStatus.ACTIVE
        )
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.cancel(NexaReminderIdentity.notificationId(id))
        nm?.cancel(id.hashCode())
        return schedule(context, snoozed)
    }

    fun dismiss(context: Context, id: String) {
        stopAlarmRing()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.cancel(NexaReminderIdentity.notificationId(id))
        nm?.cancel(id.hashCode())
        val existing = NexaAlarmStore.listAll().firstOrNull { it.id == id } ?: return
        val next = nextRecurrenceMillis(existing, System.currentTimeMillis() + 1_000L)
        if (next != null) {
            schedule(context, existing.copy(triggerAtMillis = next))
        } else {
            complete(context, id)
        }
    }

    fun restoreAll(context: Context) {
        val now = System.currentTimeMillis()
        NexaAlarmStore.listAll().forEach { item ->
            if (!item.enabled || item.status != NexaReminderStatus.ACTIVE) return@forEach
            val target = if (item.triggerAtMillis <= now) {
                nextRecurrenceMillis(item, now)
            } else {
                item.triggerAtMillis
            }
            if (target == null || target <= now) {
                complete(context, item.id)
            } else {
                schedule(context, item.copy(triggerAtMillis = target))
            }
        }
    }

    private fun buildPendingIntent(context: Context, id: String, action: String, flags: Int): PendingIntent? {
        val intent = Intent(context, NexaAlarmReceiver::class.java)
            .setAction(action)
            .setData(Uri.parse("nexa-alarm://item/$id"))
            .putExtra(EXTRA_ID, id)
        return PendingIntent.getBroadcast(
            context,
            NexaReminderIdentity.notificationId("$id:$action"),
            intent,
            flags or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ALARMS, "NEXA Alarms", NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_REMINDERS, "NEXA Reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
            }
        )
    }

    fun checkNotificationAndChannel(context: Context, channelId: String): TestTriggerResult {
        ensureChannels(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS)
            != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            return TestTriggerResult(
                ok = false,
                message = "POST_NOTIFICATIONS permission is denied. Grant Notifications in Android Settings.",
                missingPermission = "POST_NOTIFICATIONS",
                openNotificationSettings = true
            )
        }
        val nm = context.getSystemService(NotificationManager::class.java)
            ?: return TestTriggerResult(false, "Android NotificationManager is unavailable.")
        if (!androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            return TestTriggerResult(
                ok = false,
                message = "Notifications are disabled for NEXA in Android Settings.",
                missingPermission = "Notifications Disabled",
                openNotificationSettings = true
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = nm.getNotificationChannel(channelId)
            if (ch != null && ch.importance == NotificationManager.IMPORTANCE_NONE) {
                return TestTriggerResult(
                    ok = false,
                    message = "Notification channel '${ch.name}' is blocked. Enable it in Android Channel Settings.",
                    missingPermission = "Channel '${ch.name}' Blocked",
                    openChannelSettings = true
                )
            }
        }
        return TestTriggerResult(true, "Ready")
    }

    /** Immediate, offline Test Reminder notification. Does NOT create any scheduled reminder. */
    fun fireTestReminder(context: Context): TestTriggerResult {
        val gate = checkNotificationAndChannel(context, CHANNEL_REMINDERS)
        if (!gate.ok) return gate
        return try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return TestTriggerResult(false, "NotificationManager unavailable.")
            val notifId = NexaReminderIdentity.notificationId("nexa_test_reminder")
            val notification = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("NEXA Test Reminder")
                .setContentText("Your test reminder is working correctly.")
                .setStyle(NotificationCompat.BigTextStyle().bigText("Your test reminder is working correctly."))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .build()
            nm.notify(notifId, notification)
            TestTriggerResult(true, "NEXA Test Reminder posted to the Android notification tray.")
        } catch (se: SecurityException) {
            TestTriggerResult(false, "Notification permission denied: ${se.localizedMessage}", missingPermission = "POST_NOTIFICATIONS", openNotificationSettings = true)
        } catch (e: Exception) {
            TestTriggerResult(false, "Failed to post test reminder: ${e.localizedMessage ?: "unknown error"}")
        }
    }

    /** Immediate, offline Test Alarm notification + sound/vibration + Stop & Snooze actions. Does NOT create a future alarm. */
    fun fireTestAlarm(context: Context, playSound: Boolean = true, vibrate: Boolean = true): TestTriggerResult {
        val gate = checkNotificationAndChannel(context, CHANNEL_ALARMS)
        if (!gate.ok) return gate
        return try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return TestTriggerResult(false, "NotificationManager unavailable.")
            val testId = "nexa_test_alarm"
            val notifId = NexaReminderIdentity.notificationId(testId)
            val stopPi = buildPendingIntent(context, testId, ACTION_DISMISS, PendingIntent.FLAG_UPDATE_CURRENT)
            val snoozePi = buildPendingIntent(context, testId, ACTION_SNOOZE, PendingIntent.FLAG_UPDATE_CURRENT)
            val fullScreenIntent = Intent(context, NexaAlarmActivity::class.java)
                .putExtra(EXTRA_ID, testId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val fullScreenPi = PendingIntent.getActivity(
                context, notifId, fullScreenIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_ALARMS)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("NEXA Test Alarm")
                .setContentText("Your test alarm is working correctly. Tap Stop to silence.")
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setAutoCancel(true)
                .addAction(0, "Stop", stopPi)
                .addAction(0, "Snooze 5m", snoozePi)
                .setFullScreenIntent(fullScreenPi, true)
                .build()
            nm.notify(notifId, notification)
            startAlarmRing(context, playSound = playSound, vibrate = vibrate, autoStopMs = 15_000L)
            TestTriggerResult(true, "NEXA Test Alarm triggered with notification tray entry and Stop/Snooze actions.")
        } catch (se: SecurityException) {
            TestTriggerResult(false, "Alarm notification blocked: ${se.localizedMessage}", missingPermission = "POST_NOTIFICATIONS", openNotificationSettings = true)
        } catch (e: Exception) {
            TestTriggerResult(false, "Failed to trigger test alarm: ${e.localizedMessage ?: "unknown error"}")
        }
    }

    fun fireNotificationAndUi(context: Context, item: NexaScheduledItem) {
        if (item.style == NexaReminderStyle.SILENT) {
            return
        }
        ensureChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val isAlarmStyle = item.style == NexaReminderStyle.ALARM || item.kind == NexaScheduleKind.ALARM
        val channel = if (isAlarmStyle) CHANNEL_ALARMS else CHANNEL_REMINDERS

        val notifId = NexaReminderIdentity.notificationId(item.id)
        val snoozePi = buildPendingIntent(context, item.id, ACTION_SNOOZE, PendingIntent.FLAG_UPDATE_CURRENT)
        val dismissPi = buildPendingIntent(context, item.id, ACTION_DISMISS, PendingIntent.FLAG_UPDATE_CURRENT)
        val fullScreenIntent = Intent(context, NexaAlarmActivity::class.java)
            .putExtra(EXTRA_ID, item.id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val fullScreenPi = PendingIntent.getActivity(
            context, notifId, fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val timeLabel = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(item.triggerAtMillis))
        val title = if (isAlarmStyle) "NEXA Alarm · $timeLabel" else "NEXA Reminder · $timeLabel"
        val bodyText = buildString {
            append(item.title)
            if (item.location.isNotBlank()) append(" · ").append(item.location)
            if (item.remarks.isNotBlank()) append("\n").append(item.remarks)
        }
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(item.title)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setPriority(if (isAlarmStyle) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_HIGH)
            .setCategory(if (isAlarmStyle) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .addAction(0, "Open NEXA", fullScreenPi)
            .addAction(0, "Snooze 10m", snoozePi)
            .addAction(0, "Dismiss", dismissPi)
        if (isAlarmStyle) {
            builder.setFullScreenIntent(fullScreenPi, true)
        } else {
            builder.setContentIntent(fullScreenPi)
        }
        nm.notify(notifId, builder.build())

        if (isAlarmStyle) {
            startAlarmRing(context, playSound = item.soundEnabled, vibrate = item.vibrate)
            runCatching { context.startActivity(fullScreenIntent) }
        }
        NexaReminderAnnouncementCoordinator.announce(context, item)
    }

    @Volatile
    private var activeRingtone: android.media.Ringtone? = null

    fun startAlarmRing(context: Context, playSound: Boolean = true, vibrate: Boolean = true, autoStopMs: Long = 0L) {
        stopAlarmRing()
        if (playSound) {
            runCatching {
                val uri = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM)
                    ?: android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION)
                    ?: return@runCatching
                val ringtone = android.media.RingtoneManager.getRingtone(context.applicationContext, uri) ?: return@runCatching
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    ringtone.audioAttributes = android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_ALARM)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    ringtone.isLooping = true
                }
                ringtone.play()
                activeRingtone = ringtone
                if (autoStopMs > 0L) {
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                        if (activeRingtone === ringtone) stopAlarmRing()
                    }, autoStopMs)
                }
            }
        }
        if (vibrate) {
            runCatching {
                val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? android.os.VibratorManager)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    context.getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator
                }
                if (vibrator?.hasVibrator() == true) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        vibrator.vibrate(android.os.VibrationEffect.createOneShot(800L, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
                    } else {
                        @Suppress("DEPRECATION")
                        vibrator.vibrate(800L)
                    }
                }
            }
        }
    }

    fun stopAlarmRing() {
        runCatching { activeRingtone?.stop() }
        activeRingtone = null
    }
}

class NexaAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        NexaPrefs.init(context)
        val id = intent?.getStringExtra(NexaAlarmEngine.EXTRA_ID) ?: return
        if (id == "nexa_test_alarm") {
            NexaAlarmEngine.stopAlarmRing()
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(NexaReminderIdentity.notificationId(id))
            if (intent.action == NexaAlarmEngine.ACTION_SNOOZE) {
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                    { NexaAlarmEngine.fireTestAlarm(context) },
                    5 * 60_000L
                )
            }
            return
        }
        when (intent.action) {
            NexaAlarmEngine.ACTION_SNOOZE -> NexaAlarmEngine.snooze(context, id, 10)
            NexaAlarmEngine.ACTION_DISMISS -> NexaAlarmEngine.dismiss(context, id)
            else -> {
                val item = NexaAlarmStore.listAll().firstOrNull { it.id == id } ?: return
                if (!item.enabled || item.status != NexaReminderStatus.ACTIVE) return
                val actualMs = System.currentTimeMillis()
                val driftMs = actualMs - item.triggerAtMillis
                runCatching {
                    android.util.Log.i(
                        "NexaAlarmTiming",
                        "DELIVERED id=${item.id} title=\"${item.title}\" scheduled=${item.triggerAtMillis} actual=$actualMs driftMs=$driftMs"
                    )
                }
                if (item.recurrence != NexaRecurrence.NONE) {
                    val next = NexaAlarmEngine.nextRecurrenceMillis(item, actualMs + 2_000L)
                    if (next != null) NexaAlarmEngine.schedule(context, item.copy(triggerAtMillis = next))
                } else {
                    NexaAlarmEngine.complete(context, id)
                }
                if (item.id.startsWith("routine_")) {
                    val routineId = item.id.removePrefix("routine_")
                    val appCtx = context.applicationContext
                    Thread({
                        runCatching { ai.nexa.personal.power.NexaRoutineEngine.runRoutineNow(appCtx, routineId) }
                    }, "nexa-routine-exec").start()
                }
                NexaAlarmEngine.fireNotificationAndUi(context, item)
            }
        }
    }
}

class NexaReminderBackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        NexaPrefs.init(applicationContext)
        val id = inputData.getString(NexaAlarmEngine.EXTRA_ID) ?: return Result.success()
        val item = NexaAlarmStore.listAll().firstOrNull { it.id == id } ?: return Result.success()
        if (!item.enabled || item.status != NexaReminderStatus.ACTIVE) return Result.success()
        if (System.currentTimeMillis() >= item.triggerAtMillis - 5_000L) {
            if (item.recurrence != NexaRecurrence.NONE) {
                val next = NexaAlarmEngine.nextRecurrenceMillis(item, System.currentTimeMillis() + 2_000L)
                if (next != null) NexaAlarmEngine.schedule(applicationContext, item.copy(triggerAtMillis = next))
            } else {
                NexaAlarmEngine.complete(applicationContext, id)
            }
            NexaAlarmEngine.fireNotificationAndUi(applicationContext, item)
        }
        return Result.success()
    }
}

/**
 * Deterministic voice command parser for alarms and reminders:
 * - "set an alarm for 6 AM" / "set an alarm for tomorrow at 7"
 * - "remind me to drink water after 30 minutes"
 * - "remind me every day to take a break"
 * - "cancel my 6 AM alarm"
 * - "show all my reminders"
 * - "change my reminder to 9 PM"
 */
object NexaAlarmVoiceParser {
    internal fun normalizeMultilingual(raw: String): String {
        var s = raw.lowercase(Locale.US).trim()
        val bnDigits = charArrayOf('০', '১', '২', '৩', '৪', '৫', '৬', '৭', '৮', '৯')
        val devDigits = charArrayOf('०', '१', '२', '३', '४', '५', '६', '७', '८', '९')
        for (i in 0..9) {
            s = s.replace(bnDigits[i], ('0' + i))
            s = s.replace(devDigits[i], ('0' + i))
        }
        val replacements = listOf(
            "দো" to "2", "দুই" to "2", "दो" to "2",
            "দছ" to "10", "দশ" to "10", "दस" to "10",
            "সাত" to "7", "सात" to "7",
            "পাঁচ" to "5", "পাঁচ" to "5", "पांच" to "5", "पाँच" to "5",
            "তিন" to "3", "तीन" to "3",
            "চাৰি" to "4", "চার" to "4", "चार" to "4",
            "ছয়" to "6", "ছয়" to "6", "छह" to "6",
            "আঠ" to "8", "আট" to "8", "आठ" to "8",
            "নয়" to "9", "নয়" to "9", "नौ" to "9",
            "এক" to "1", "एक" to "1",
            "এঘণ্টাৰ" to "1 hour", "এঘণ্টা" to "1 hour", "এঘন্টাৰ" to "1 hour", "এঘন্টা" to "1 hour", "আধা ঘণ্টা" to "30 minute",
            "মিনিটৰ" to "minute", "মিনিট" to "minute", "मिनट" to "minute",
            "ঘণ্টাৰ" to "hour", "ঘণ্টা" to "hour", "ঘন্টা" to "hour", "घंटा" to "hour", "ঘণ্টে" to "hour", "घंटे" to "hour",
            "ছেকেণ্ড" to "second", "সেকেন্ড" to "second", "सेकंड" to "second",
            "সুবহ" to "morning", "সুবেহ" to "morning", "সকাল" to "morning", "ৰাতিপুৱা" to "morning", "পুৱা" to "morning", "পূৱা" to "morning", "सुबह" to "morning",
            "সন্ধিয়া" to "evening", "সন্ধ্যা" to "evening", "সন্ধা" to "evening", "বিয়লি" to "evening", "বিয়লি" to "evening", "গধূলি" to "evening", "शाम" to "evening",
            "ৰাতি" to "night", "রাত" to "night", "रात" to "night",
            "বজাত" to "baje", "বজে" to "baje", "বাজি" to "baje", "बजे" to "baje",
            "ke baad" to "after", "ke bad" to "after", "के बाद" to "after", "বাদ" to "after", "পিছত" to "after", "बाद" to "after", "baad" to "after", "pisot" to "after",
            "আজি" to "today", "আজ" to "today", "आज" to "today",
            "কাল" to "tomorrow", "কাইলৈ" to "tomorrow", "कल" to "tomorrow",
            "প্ৰতিদিনে" to "daily", "প্রতিদিনে" to "daily", "প্রতিদিন" to "daily", "প্ৰতিদিন" to "daily", "रोज" to "daily", "हर दिन" to "daily", "हर रोज" to "daily",
            "এলার্ম" to "alarm", "এলাৰ্ম" to "alarm", "अलार्म" to "alarm",
            "টাইমাৰ" to "timer", "টাইমার" to "timer", "टाइमर" to "timer",
            "ইয়াদ" to "remind", "ইয়াদ" to "remind", "মনত পেলাবা" to "remind", "মনত পেলাই দিবা" to "remind", "মনত" to "remind", "याद दिलाना" to "remind", "याद" to "remind", "রিমাইণ্ডাৰ" to "reminder",
            "লগাই দিয়া" to "set", "লগাই দিবা" to "set", "দিবা" to "set", "দিয়া" to "set", "लगा दो" to "set", "लगाओ" to "set", "लगा" to "set", "lagao" to "set", "laga do" to "set", "logua" to "set", "set karo" to "set",
            "দেখুওৱা" to "show", "দেখাও" to "show", "दिखाओ" to "show", "কেইটা" to "", "কৰা" to "", "করো" to "",
            "বন্ধ কৰো" to "cancel", "বন্ধ করো" to "cancel", "বন্ধ কৰা" to "cancel", "বंद करो" to "cancel", "बंद करो" to "cancel", "বন্ধ" to "cancel", "बंद" to "cancel",
            "স্নুজ" to "snooze", "स्नूज़" to "snooze",
            "পানী খাবলৈ" to "drink water", "पानी पीने" to "drink water",
            "ঔষধ খাবলৈ" to "take medicine", "ঔষধ" to "medicine", "dawa" to "medicine", "दवा" to "medicine",
            "ফোন কৰিবলৈ" to "call", "फोन करने" to "call",
            "পঢ়িবলৈ" to "study", "পঢ়া" to "study",
            "তিনি" to "3", "দহ" to "10",
            "one" to "1", "two" to "2", "three" to "3", "four" to "4", "five" to "5",
            "six" to "6", "seven" to "7", "eight" to "8", "nine" to "9", "ten" to "10",
            "rati puwa" to "morning", "puwa" to "morning", "subah" to "morning",
            "shaam" to "evening", "sham" to "evening", "sandhya" to "evening", "godhuli" to "evening",
            "raat" to "night", "rat" to "night", "rati" to "night",
            "aji" to "today", "aaj" to "today",
            "kali" to "tomorrow", "kailoi" to "tomorrow",
            "har roz" to "daily", "har din" to "daily", "protidine" to "daily", "protidin" to "daily", "roz" to "daily",
            "ghante" to "hour", "ghanta" to "hour",
            "বজাৰ" to "baje", "tat" to "baje", "তাত" to "baje"
        )
        for ((from, to) in replacements) {
            s = s.replace(from, to)
        }
        // Normalize short English time units strictly on word boundaries so "minute"/"second" are never mangled.
        s = s.replace(Regex("\\bmins?\\b"), "minute")
        s = s.replace(Regex("\\bsecs?\\b"), "second")
        s = s.replace(Regex("\\bhrs?\\b"), "hour")
        s = s.replace(Regex("\\bek\\b"), "1")
        // Normalize standalone Hinglish "bad" when used after a time unit (e.g. "2 minute bad")
        s = s.replace(Regex("(\\b(?:second|seconds|minute|minutes|hour|hours)\\b)\\s+bad\\b"), "$1 after")
        return s.replace(Regex("\\s+"), " ").trim()
    }

    private fun verifyReadbackAndRespond(scheduled: NexaScheduledItem, baseMsg: String): String {
        val readBack = NexaAlarmStore.listAll().firstOrNull {
            it.id == scheduled.id && it.enabled && it.status == NexaReminderStatus.ACTIVE
        }
        return if (readBack != null) {
            "Done. $baseMsg"
        } else {
            "Could not verify the saved item in local storage. Please check Permissions and try again."
        }
    }

    fun handle(context: Context, raw: String): String? {
        val text = normalizeMultilingual(raw)
        val hasTimerWord = text.contains("timer")
        val hasRepeatAlarm = (text.contains("repeat") || text.contains("every day") || text.contains("daily")) &&
            parseClockTime(text) != null
        val hasAlarmWord = text.contains("alarm") || text.contains("wake me up") ||
            text.contains("baje") || text.contains("utha") || text.contains("jaga") || hasRepeatAlarm
        val hasReminderWord = text.contains("remind") || text.contains("yaad") ||
            text.contains("monot") || text.contains("monot rakhiba")

        if (!hasAlarmWord && !hasReminderWord && !hasTimerWord) return null

        // Snooze active alarm/reminder (e.g. "snooze alarm for 10 minutes")
        if (text.contains("snooze")) {
            val mins = Regex("(\\d{1,2})\\s*(minute|minutes)").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 10
            val all = NexaAlarmStore.listAll()
            val target = all.firstOrNull { (hasAlarmWord && it.kind == NexaScheduleKind.ALARM) || (hasReminderWord && it.kind == NexaScheduleKind.REMINDER) }
                ?: all.firstOrNull()
                ?: return "No alarm found to snooze."
            return when (val res = NexaAlarmEngine.snooze(context, target.id, mins)) {
                is ScheduleResult.Scheduled -> verifyReadbackAndRespond(res.item, "Snoozed for $mins minutes: ${res.message}")
                is ScheduleResult.PermissionRequired -> res.message
                is ScheduleResult.Failed -> res.message
            }
        }

        // List alarms/reminders
        if ((text.contains("show") || text.contains("list") || text.contains("what are") ||
                text.contains("dikhao") || text.contains("dekhua")) &&
            (hasAlarmWord || hasReminderWord)
        ) {
            val all = NexaAlarmStore.listAll()
            if (all.isEmpty()) return "You have no scheduled alarms or reminders."
            return all.joinToString("\n") { item ->
                val t = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(item.triggerAtMillis))
                val rec = if (item.recurrence != NexaRecurrence.NONE) " (${item.recurrence.name.lowercase()})" else ""
                val paused = if (!item.enabled) " [paused]" else ""
                "• ${item.kind.name.lowercase().replaceFirstChar(Char::uppercase)} at $t$rec$paused: ${item.title}"
            }
        }

        // Pause / resume alarm or reminder
        if (text.startsWith("pause") || text.startsWith("rokh") || text.contains("pause my")) {
            val all = NexaAlarmStore.listAll()
            val target = all.firstOrNull {
                it.enabled && ((hasAlarmWord && it.kind == NexaScheduleKind.ALARM) || (hasReminderWord && it.kind == NexaScheduleKind.REMINDER))
            } ?: return "No active alarm or reminder found to pause."
            return if (NexaAlarmEngine.pause(context, target.id)) {
                "Paused ${target.kind.name.lowercase()}: ${target.title}."
            } else {
                "Could not pause ${target.title}."
            }
        }

        if (text.startsWith("resume") || text.startsWith("chalu") || text.contains("resume my")) {
            val all = NexaAlarmStore.listAll()
            val target = all.firstOrNull {
                !it.enabled && ((hasAlarmWord && it.kind == NexaScheduleKind.ALARM) || (hasReminderWord && it.kind == NexaScheduleKind.REMINDER))
            } ?: return "No paused alarm or reminder found to resume."
            return when (val res = NexaAlarmEngine.resume(context, target.id)) {
                is ScheduleResult.Scheduled -> verifyReadbackAndRespond(res.item, res.message)
                is ScheduleResult.PermissionRequired -> res.message
                is ScheduleResult.Failed -> res.message
            }
        }

        // Cancel alarm/reminder
        if (text.startsWith("cancel") || text.startsWith("delete") || text.startsWith("remove") ||
            text.startsWith("turn off") || text.contains("band kar") || text.contains("bondho kor") ||
            text.contains("cancel")
        ) {
            val all = NexaAlarmStore.listAll()
            if (all.isEmpty()) return "There are no scheduled alarms or reminders to cancel."
            if (text.contains("all") || text.contains("sab") || text.contains("sob")) {
                val filtered = all.filter {
                    (hasAlarmWord && it.kind == NexaScheduleKind.ALARM) ||
                        (hasReminderWord && it.kind == NexaScheduleKind.REMINDER)
                }
                filtered.forEach { NexaAlarmEngine.cancel(context, it.id) }
                return "Cancelled ${filtered.size} scheduled item(s)."
            }
            val timeMatch = parseClockTime(text)
            val target = if (timeMatch != null) {
                all.firstOrNull {
                    (it.hour == timeMatch.first || it.hour == (timeMatch.first + 12) % 24) &&
                        it.minute == timeMatch.second
                }
            } else {
                val cleanQuery = text.replace(Regex("^(cancel|delete|remove|turn off)\\s+(my|the)?\\s*"), "")
                    .replace("alarm", "").replace("reminder", "").trim()
                all.firstOrNull { it.title.lowercase(Locale.US).contains(cleanQuery) && cleanQuery.isNotBlank() }
                    ?: all.firstOrNull { (hasAlarmWord && it.kind == NexaScheduleKind.ALARM) || (hasReminderWord && it.kind == NexaScheduleKind.REMINDER) }
            }
            return if (target != null && NexaAlarmEngine.cancel(context, target.id)) {
                "Cancelled ${target.kind.name.lowercase()}: ${target.title}."
            } else {
                "Could not find a matching alarm or reminder to cancel."
            }
        }

        // In-app timer (e.g., "set timer for 5 minutes", "10 second timer")
        if (hasTimerWord && !hasAlarmWord && !hasReminderWord) {
            val tm = Regex("(\\d{1,4})\\s*(seconds?|minutes?|hours?)").find(text)
                ?: return "How long should I set the timer for?"
            val amount = tm.groupValues[1].toLongOrNull() ?: return "How long should I set the timer for?"
            val unit = tm.groupValues[2]
            val mult = when {
                unit.startsWith("sec") -> 1_000L
                unit.startsWith("min") -> 60_000L
                else -> 3_600_000L
            }
            val triggerAt = System.currentTimeMillis() + (amount * mult).coerceIn(1_000L, 86_400_000L)
            val cal = Calendar.getInstance().apply { timeInMillis = triggerAt }
            val item = NexaScheduledItem(
                id = UUID.randomUUID().toString(),
                kind = NexaScheduleKind.ALARM,
                title = "Timer ($amount $unit)",
                hour = cal.get(Calendar.HOUR_OF_DAY),
                minute = cal.get(Calendar.MINUTE),
                triggerAtMillis = triggerAt
            )
            return when (val res = NexaAlarmEngine.schedule(context, item)) {
                is ScheduleResult.Scheduled -> verifyReadbackAndRespond(res.item, res.message)
                is ScheduleResult.PermissionRequired -> res.message
                is ScheduleResult.Failed -> res.message
            }
        }

        // Relative alarm: e.g. "alarm set karo 2 min ke bad", "2 minute after alarm", "after 2 minutes alarm"
        val relAlarm = Regex("(\\d{1,3})\\s*(seconds?|minutes?|hours?)\\s*(?:after|in|later)\\b").find(text)
        val relAlarmPrefix = Regex("(?:after|in)\\s*(\\d{1,3})\\s*(seconds?|minutes?|hours?)\\b").find(text)
        val relAlarmMatch = if (hasAlarmWord) (relAlarm ?: relAlarmPrefix) else null
        if (relAlarmMatch != null) {
            val amount = relAlarmMatch.groupValues[1].toLongOrNull() ?: 0L
            val unit = relAlarmMatch.groupValues[2]
            if (amount > 0L) {
                val mult = when {
                    unit.startsWith("sec") -> 1_000L
                    unit.startsWith("min") -> 60_000L
                    else -> 3_600_000L
                }
                val triggerAt = System.currentTimeMillis() + amount * mult
                val cal = Calendar.getInstance().apply { timeInMillis = triggerAt }
                val item = NexaScheduledItem(
                    id = UUID.randomUUID().toString(),
                    kind = NexaScheduleKind.ALARM,
                    title = "Alarm",
                    hour = cal.get(Calendar.HOUR_OF_DAY),
                    minute = cal.get(Calendar.MINUTE),
                    triggerAtMillis = triggerAt
                )
                return when (val res = NexaAlarmEngine.schedule(context, item)) {
                    is ScheduleResult.Scheduled -> verifyReadbackAndRespond(res.item, res.message)
                    is ScheduleResult.PermissionRequired -> res.message
                    is ScheduleResult.Failed -> res.message
                }
            }
        }

        // Edit / change alarm or reminder time
        if (text.startsWith("change") || text.startsWith("reschedule") || text.startsWith("move")) {
            val newTime = parseClockTime(text) ?: return "Please tell me the new time, for example 9 PM."
            val all = NexaAlarmStore.listAll()
            val target = all.firstOrNull {
                (hasAlarmWord && it.kind == NexaScheduleKind.ALARM) || (hasReminderWord && it.kind == NexaScheduleKind.REMINDER)
            } ?: return "No active reminder or alarm found to update."
            val nextMillis = NexaAlarmEngine.computeNextTriggerMillis(newTime.first, newTime.second)
            val updated = target.copy(hour = newTime.first, minute = newTime.second, triggerAtMillis = nextMillis)
            return when (val res = NexaAlarmEngine.schedule(context, updated)) {
                is ScheduleResult.Scheduled -> verifyReadbackAndRespond(res.item, res.message)
                is ScheduleResult.PermissionRequired -> res.message
                is ScheduleResult.Failed -> res.message
            }
        }

        // Relative reminder: English, Hindi ("after"/"baad"), Assamese ("after"/"pisot")
        val relAfter = Regex("remind me to (.+?) (?:after|in) (\\d{1,3})\\s*(seconds?|minutes?|hours?)").find(text)
            ?: Regex("remind me (?:after|in) (\\d{1,3})\\s*(seconds?|minutes?|hours?) to (.+)").find(text)
            ?: Regex("(\\d{1,3})\\s*(seconds?|minutes?|hours?)\\s*(?:after|baad|pisot)\\b(.*)").find(text)
        if (relAfter != null) {
            val groups = relAfter.groupValues
            val isFirstPattern = groups[1].toLongOrNull() == null && groups.getOrNull(2)?.toLongOrNull() != null
            val amount = if (isFirstPattern) groups[2].toLongOrNull() ?: 0L else groups[1].toLongOrNull() ?: 0L
            val unit = if (isFirstPattern) groups[3] else groups[2]
            val rawTask = (if (isFirstPattern) groups[1] else groups.getOrNull(3).orEmpty())
                .replace(Regex("\\b(remind|me|to|for|ke liye|set|karo|ki|moka|mok)\\b"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (rawTask.isBlank()) {
                return "What should I remind you about after $amount $unit?"
            }
            val mult = when {
                unit.startsWith("sec") -> 1_000L
                unit.startsWith("min") -> 60_000L
                else -> 3_600_000L
            }
            val triggerAt = System.currentTimeMillis() + amount * mult
            val cal = Calendar.getInstance().apply { timeInMillis = triggerAt }
            val item = NexaScheduledItem(
                id = UUID.randomUUID().toString(),
                kind = NexaScheduleKind.REMINDER,
                title = rawTask.replaceFirstChar(Char::uppercase),
                hour = cal.get(Calendar.HOUR_OF_DAY),
                minute = cal.get(Calendar.MINUTE),
                triggerAtMillis = triggerAt
            )
            return when (val res = NexaAlarmEngine.schedule(context, item)) {
                is ScheduleResult.Scheduled -> verifyReadbackAndRespond(res.item, res.message)
                is ScheduleResult.PermissionRequired -> res.message
                is ScheduleResult.Failed -> res.message
            }
        }

        // Recurring or clock-time alarm / reminder
        val weekdayMap = mapOf(
            "sunday" to Calendar.SUNDAY,
            "monday" to Calendar.MONDAY,
            "tuesday" to Calendar.TUESDAY,
            "wednesday" to Calendar.WEDNESDAY,
            "thursday" to Calendar.THURSDAY,
            "friday" to Calendar.FRIDAY,
            "saturday" to Calendar.SATURDAY
        )
        val matchedWeekday = weekdayMap.entries.firstOrNull { text.contains(it.key) }?.value ?: 0
        val recurrence = when {
            text.contains("every year") || text.contains("yearly") || text.contains("annually") -> NexaRecurrence.YEARLY
            text.contains("every month") || text.contains("monthly") -> NexaRecurrence.MONTHLY
            text.contains("every day") || text.contains("daily") || text.contains("har roz") || text.contains("protidin") -> NexaRecurrence.DAILY
            text.contains("weekday") -> NexaRecurrence.WEEKDAYS
            text.contains("every week") || text.contains("weekly") || (text.contains("every") && matchedWeekday != 0) -> NexaRecurrence.WEEKLY
            else -> NexaRecurrence.NONE
        }
        val tomorrow = text.contains("tomorrow") || text.contains("kal") || text.contains("kailoi") || text.contains("kali")
        val parsed = parseClockTimeDetailed(text)
        if (parsed == null) {
            return if (hasAlarmWord && !hasReminderWord) {
                "What time should I set that alarm for? For example, say 'alarm set karo 2 min ke bad' or '6 AM'."
            } else {
                "What should I remind you about, and when? For example, 'remind me in 2 minutes to drink water'."
            }
        }
        if (parsed.isAmbiguousAmPm) {
            val minStr = "%02d".format(parsed.minute)
            return "Did you mean ${parsed.rawHour}:$minStr AM or ${parsed.rawHour}:$minStr PM?"
        }
        val time = Pair(parsed.hour24, parsed.minute)
        val kind = if (hasAlarmWord && !hasReminderWord) NexaScheduleKind.ALARM else NexaScheduleKind.REMINDER
        val style = when {
            text.contains("no reminder") || text.contains("silent") -> NexaReminderStyle.SILENT
            kind == NexaScheduleKind.ALARM -> NexaReminderStyle.ALARM
            else -> NexaReminderStyle.BANNER
        }
        val title = if (kind == NexaScheduleKind.ALARM) {
            "Alarm"
        } else {
            text.replace(Regex("\\b(hey\\s+nexa|nexa|remind\\s+me|reminder|remind|every\\s+day|daily|every\\s+week|weekly|every\\s+month|monthly|every\\s+year|yearly|annually|every\\s+(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday)|no\\s+reminder|silent|tomorrow|today|kal|kailoi|kali|morning|night|evening|diya|lagai|set|for|at|to|baje|a)\\b"), " ")
                .replace(Regex("\\b\\d{1,2}(:\\d{2})?\\s*(am|pm)?\\b"), " ")
                .replace(Regex("[,]+"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
                .ifBlank { "NEXA Reminder" }
                .replaceFirstChar(Char::uppercase)
        }
        val tzId = NexaReminderTimeCalculator.DEFAULT_TIMEZONE_ID
        val nowMs = System.currentTimeMillis()
        val triggerAt = if (matchedWeekday != 0 && recurrence == NexaRecurrence.WEEKLY) {
            NexaReminderTimeCalculator.computeNextOccurrence(
                baseTriggerMillis = nowMs,
                hour24 = time.first,
                minute = time.second,
                recurrence = NexaRecurrence.WEEKLY,
                zoneId = tzId,
                selectedWeekdayCalendar = matchedWeekday,
                nowMillis = nowMs
            ) ?: NexaAlarmEngine.computeNextTriggerMillis(time.first, time.second, tomorrow = tomorrow, nowMillis = nowMs, timezoneId = tzId)
        } else {
            NexaAlarmEngine.computeNextTriggerMillis(time.first, time.second, tomorrow = tomorrow, nowMillis = nowMs, timezoneId = tzId)
        }
        val anchorCal = Calendar.getInstance(NexaReminderTimeCalculator.safeTimeZone(tzId)).apply { timeInMillis = triggerAt }
        val item = NexaScheduledItem(
            id = UUID.randomUUID().toString(),
            kind = kind,
            title = title,
            hour = time.first,
            minute = time.second,
            triggerAtMillis = triggerAt,
            recurrence = recurrence,
            style = style,
            timezoneId = tzId,
            anchorMonth = anchorCal.get(Calendar.MONTH) + 1,
            anchorDay = anchorCal.get(Calendar.DAY_OF_MONTH),
            selectedWeekday = matchedWeekday
        )
        return when (val res = NexaAlarmEngine.schedule(context, item)) {
            is ScheduleResult.Scheduled -> verifyReadbackAndRespond(res.item, res.message)
            is ScheduleResult.PermissionRequired -> res.message
            is ScheduleResult.Failed -> res.message
        }
    }

    data class ParsedClockTime(
        val hour24: Int,
        val minute: Int,
        val rawHour: Int,
        val isAmbiguousAmPm: Boolean
    )

    fun parseClockTimeDetailed(text: String): ParsedClockTime? {
        val normalized = normalizeMultilingual(text)
        val m = Regex("(?:at|for|to|baje|tat)?\\s*(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm|baje|tat)?\\b").find(normalized)
            ?: return null
        val rawHour = m.groupValues[1].toIntOrNull() ?: return null
        var hour = rawHour
        val minute = m.groupValues[2].ifBlank { "0" }.toIntOrNull() ?: 0
        val ampm = m.groupValues[3].lowercase(Locale.US)
        val isMorning = normalized.contains("morning") || normalized.contains("subah") || normalized.contains("ratipua") || normalized.contains("puwa")
        val isEvening = normalized.contains("evening") || normalized.contains("night") ||
            normalized.contains("shaam") || normalized.contains("godhuli") || normalized.contains("rati") || normalized.contains("raat")
        val explicitAmPm = ampm == "am" || ampm == "pm"
        val is24Hour = rawHour > 12 || rawHour == 0
        val isAmbiguous = !explicitAmPm && !isMorning && !isEvening && !is24Hour && rawHour in 1..12

        if ((ampm == "pm" || (ampm != "am" && isEvening)) && hour in 1..11) hour += 12
        if ((ampm == "am" || (ampm != "pm" && isMorning)) && hour == 12) hour = 0
        if (hour !in 0..23 || minute !in 0..59) return null
        return ParsedClockTime(hour, minute, rawHour, isAmbiguous)
    }

    fun parseClockTime(text: String): Pair<Int, Int>? {
        val parsed = parseClockTimeDetailed(text) ?: return null
        return Pair(parsed.hour24, parsed.minute)
    }
}
