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

enum class NexaRecurrence { NONE, DAILY, WEEKDAYS, WEEKLY }

data class NexaScheduledItem(
    val id: String,
    val kind: NexaScheduleKind,
    val title: String,
    val hour: Int,
    val minute: Int,
    val triggerAtMillis: Long,
    val recurrence: NexaRecurrence = NexaRecurrence.NONE,
    val enabled: Boolean = true,
    val speakAloud: Boolean = true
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
    }

    companion object {
        fun fromJson(o: JSONObject): NexaScheduledItem? = runCatching {
            NexaScheduledItem(
                id = o.getString("id"),
                kind = NexaScheduleKind.valueOf(o.optString("kind", "REMINDER")),
                title = o.optString("title", "NEXA Reminder"),
                hour = o.optInt("hour", 9),
                minute = o.optInt("minute", 0),
                triggerAtMillis = o.getLong("triggerAtMillis"),
                recurrence = NexaRecurrence.valueOf(o.optString("recurrence", "NONE")),
                enabled = o.optBoolean("enabled", true),
                speakAloud = o.optBoolean("speakAloud", true)
            )
        }.getOrNull()
    }
}

sealed class ScheduleResult {
    data class Scheduled(val item: NexaScheduledItem, val message: String) : ScheduleResult()
    data class PermissionRequired(val message: String) : ScheduleResult()
    data class Failed(val message: String) : ScheduleResult()
}

object NexaAlarmStore {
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

    fun saveAll(items: List<NexaScheduledItem>) {
        val arr = JSONArray()
        items.forEach { arr.put(it.toJson()) }
        NexaPrefs.alarmRecordsJson = arr.toString()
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
        nowMillis: Long = System.currentTimeMillis()
    ): Long {
        val cal = Calendar.getInstance().apply {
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

    fun nextRecurrenceMillis(item: NexaScheduledItem, nowMillis: Long = System.currentTimeMillis()): Long? {
        if (item.recurrence == NexaRecurrence.NONE) return null
        val cal = Calendar.getInstance().apply {
            timeInMillis = maxOf(item.triggerAtMillis, nowMillis)
            set(Calendar.HOUR_OF_DAY, item.hour.coerceIn(0, 23))
            set(Calendar.MINUTE, item.minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        while (cal.timeInMillis <= nowMillis) {
            when (item.recurrence) {
                NexaRecurrence.DAILY -> cal.add(Calendar.DAY_OF_YEAR, 1)
                NexaRecurrence.WEEKLY -> cal.add(Calendar.WEEK_OF_YEAR, 1)
                NexaRecurrence.WEEKDAYS -> {
                    cal.add(Calendar.DAY_OF_YEAR, 1)
                    while (cal.get(Calendar.DAY_OF_WEEK) == Calendar.SATURDAY ||
                        cal.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY
                    ) {
                        cal.add(Calendar.DAY_OF_YEAR, 1)
                    }
                }
                NexaRecurrence.NONE -> return null
            }
        }
        return cal.timeInMillis
    }

    fun schedule(context: Context, item: NexaScheduledItem): ScheduleResult {
        if (!NexaPrefs.secureStorageAvailable) {
            return ScheduleResult.Failed("Encrypted local storage is unavailable.")
        }
        if (item.triggerAtMillis <= System.currentTimeMillis()) {
            return ScheduleResult.Failed("Scheduled time must be in the future.")
        }
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            ?: return ScheduleResult.Failed("AlarmManager service is unavailable.")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
            openExactAlarmSettings(context)
            return ScheduleResult.PermissionRequired(
                "Android requires Alarms & Reminders permission. Please allow it in the opened settings, then repeat your command."
            )
        }

        val deduplicated = NexaAlarmStore.listAll().firstOrNull {
            it.id != item.id &&
                it.enabled &&
                it.kind == item.kind &&
                it.hour == item.hour &&
                it.minute == item.minute &&
                it.recurrence == item.recurrence &&
                it.title.equals(item.title, ignoreCase = true)
        }?.let { existing -> item.copy(id = existing.id) } ?: item

        return try {
            val pi = buildPendingIntent(context, deduplicated.id, ACTION_FIRE, PendingIntent.FLAG_UPDATE_CURRENT)
                ?: return ScheduleResult.Failed("Unable to allocate PendingIntent.")
            if (deduplicated.kind == NexaScheduleKind.ALARM) {
                val showIntent = PendingIntent.getActivity(
                    context,
                    deduplicated.id.hashCode(),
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
                    NexaCloudClient.syncReminderToCloud(
                        context = context,
                        id = deduplicated.id,
                        title = deduplicated.title,
                        kind = deduplicated.kind.name.lowercase(),
                        triggerAtMillis = deduplicated.triggerAtMillis,
                        recurrence = deduplicated.recurrence.name.lowercase()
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
        val delayMs = (item.triggerAtMillis - System.currentTimeMillis()).coerceAtLeast(1_000L)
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
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val pi = buildPendingIntent(context, existing.id, ACTION_FIRE, PendingIntent.FLAG_NO_CREATE)
        if (pi != null) {
            am?.cancel(pi)
            pi.cancel()
        }
        runCatching {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork("nexa_rem_${existing.id}")
        }
        NexaAlarmStore.remove(id)
        mirrorAlarmToRoom(context, existing, deleted = true)
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { NexaCloudClient.cancelReminderInCloud(context, id) }
        }
        return true
    }

    fun pause(context: Context, id: String): Boolean {
        val existing = NexaAlarmStore.listAll().firstOrNull { it.id == id } ?: return false
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val pi = buildPendingIntent(context, existing.id, ACTION_FIRE, PendingIntent.FLAG_NO_CREATE)
        if (pi != null) {
            am?.cancel(pi)
            pi.cancel()
        }
        runCatching {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork("nexa_rem_${existing.id}")
        }
        val paused = existing.copy(enabled = false)
        NexaAlarmStore.upsert(paused)
        mirrorAlarmToRoom(context, paused, deleted = false)
        return true
    }

    fun resume(context: Context, id: String): ScheduleResult {
        val existing = NexaAlarmStore.listAll().firstOrNull { it.id == id }
            ?: return ScheduleResult.Failed("Alarm not found.")
        val nextMillis = computeNextTriggerMillis(existing.hour, existing.minute)
        return schedule(context, existing.copy(enabled = true, triggerAtMillis = nextMillis))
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
                            completed = false,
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
        val nextMillis = System.currentTimeMillis() + minutes * 60_000L
        val cal = Calendar.getInstance().apply { timeInMillis = nextMillis }
        val snoozed = existing.copy(
            triggerAtMillis = nextMillis,
            hour = cal.get(Calendar.HOUR_OF_DAY),
            minute = cal.get(Calendar.MINUTE)
        )
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.cancel(id.hashCode())
        return schedule(context, snoozed)
    }

    fun dismiss(context: Context, id: String) {
        stopAlarmRing()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.cancel(id.hashCode())
        val existing = NexaAlarmStore.listAll().firstOrNull { it.id == id } ?: return
        val next = nextRecurrenceMillis(existing, System.currentTimeMillis() + 1_000L)
        if (next != null) {
            schedule(context, existing.copy(triggerAtMillis = next))
        } else {
            cancel(context, id)
        }
    }

    fun restoreAll(context: Context) {
        val now = System.currentTimeMillis()
        NexaAlarmStore.listAll().forEach { item ->
            if (!item.enabled) return@forEach
            val target = if (item.triggerAtMillis <= now) {
                nextRecurrenceMillis(item, now)
            } else {
                // Recompute wall-clock trigger if timezone shifted for clock-based alarms
                if (item.recurrence != NexaRecurrence.NONE) {
                    computeNextTriggerMillis(item.hour, item.minute, tomorrow = false, nowMillis = now)
                } else item.triggerAtMillis
            }
            if (target == null || target <= now) {
                cancel(context, item.id)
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
            "$id:$action".hashCode(),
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

    fun fireNotificationAndUi(context: Context, item: NexaScheduledItem) {
        ensureChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = if (item.kind == NexaScheduleKind.ALARM) CHANNEL_ALARMS else CHANNEL_REMINDERS

        val snoozePi = buildPendingIntent(context, item.id, ACTION_SNOOZE, PendingIntent.FLAG_UPDATE_CURRENT)
        val dismissPi = buildPendingIntent(context, item.id, ACTION_DISMISS, PendingIntent.FLAG_UPDATE_CURRENT)
        val fullScreenIntent = Intent(context, NexaAlarmActivity::class.java)
            .putExtra(EXTRA_ID, item.id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val fullScreenPi = PendingIntent.getActivity(
            context, item.id.hashCode(), fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (item.kind == NexaScheduleKind.ALARM) "NEXA Alarm" else "NEXA Reminder"
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(item.title)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(if (item.kind == NexaScheduleKind.ALARM) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .addAction(0, "Snooze 10m", snoozePi)
            .addAction(0, "Dismiss", dismissPi)
        if (item.kind == NexaScheduleKind.ALARM) {
            builder.setFullScreenIntent(fullScreenPi, true)
        } else {
            builder.setContentIntent(fullScreenPi)
        }
        nm.notify(item.id.hashCode(), builder.build())

        if (item.kind == NexaScheduleKind.ALARM) {
            startAlarmRing(context)
            runCatching { context.startActivity(fullScreenIntent) }
        }
        if (item.speakAloud && NexaPrefs.speakRemindersAloud) {
            runCatching {
                ai.nexa.personal.audio.NexaTts(context.applicationContext).speak(
                    "${title}: ${item.title}",
                    NexaPrefs.language,
                    NexaPrefs.voiceGender
                )
            }
        }
    }

    @Volatile
    private var activeRingtone: android.media.Ringtone? = null

    fun startAlarmRing(context: Context) {
        stopAlarmRing()
        runCatching {
            val uri = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM)
                ?: android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION)
                ?: return
            val ringtone = android.media.RingtoneManager.getRingtone(context.applicationContext, uri) ?: return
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
        }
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

    fun stopAlarmRing() {
        runCatching { activeRingtone?.stop() }
        activeRingtone = null
    }
}

class NexaAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        NexaPrefs.init(context)
        val id = intent?.getStringExtra(NexaAlarmEngine.EXTRA_ID) ?: return
        when (intent.action) {
            NexaAlarmEngine.ACTION_SNOOZE -> NexaAlarmEngine.snooze(context, id, 10)
            NexaAlarmEngine.ACTION_DISMISS -> NexaAlarmEngine.dismiss(context, id)
            else -> {
                val item = NexaAlarmStore.listAll().firstOrNull { it.id == id } ?: return
                NexaAlarmEngine.fireNotificationAndUi(context, item)
                if (item.recurrence != NexaRecurrence.NONE) {
                    val next = NexaAlarmEngine.nextRecurrenceMillis(item, System.currentTimeMillis() + 2_000L)
                    if (next != null) NexaAlarmEngine.schedule(context, item.copy(triggerAtMillis = next))
                } else if (item.kind == NexaScheduleKind.REMINDER) {
                    NexaAlarmStore.remove(id)
                }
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
        if (System.currentTimeMillis() >= item.triggerAtMillis - 5_000L) {
            NexaAlarmEngine.fireNotificationAndUi(applicationContext, item)
            if (item.recurrence != NexaRecurrence.NONE) {
                val next = NexaAlarmEngine.nextRecurrenceMillis(item, System.currentTimeMillis() + 2_000L)
                if (next != null) NexaAlarmEngine.schedule(applicationContext, item.copy(triggerAtMillis = next))
            } else {
                NexaAlarmStore.remove(id)
            }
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
            "মিনিট" to "minute", "मिनट" to "minute",
            "ঘণ্টা" to "hour", "ঘন্টা" to "hour", "घंटा" to "hour",
            "সুবহ" to "morning", "সুবেহ" to "morning", "সকাল" to "morning", "ৰাতিপুৱা" to "morning", "सुबह" to "morning",
            "বজে" to "baje", "বাজি" to "baje", "बजे" to "baje",
            "বাদ" to "after", "পিছত" to "after", "बाद" to "after",
            "কাল" to "tomorrow", "কাইলৈ" to "tomorrow", "कल" to "tomorrow",
            "এলার্ম" to "alarm", "এলাৰ্ম" to "alarm", "अलार्म" to "alarm",
            "ইয়াদ" to "remind", "ইয়াদ" to "remind", "মনত" to "remind", "याद" to "remind",
            "বন্ধ কৰো" to "cancel", "বন্ধ করো" to "cancel", "বंद करो" to "cancel", "बंद करो" to "cancel", "বন্ধ" to "cancel", "बंद" to "cancel",
            "স্নুজ" to "snooze", "स्नूज़" to "snooze",
            "rati puwa" to "morning", "puwa" to "morning",
            "raat" to "night", "rat" to "night", "rati" to "night",
            "aji" to "today", "aaj" to "today"
        )
        for ((from, to) in replacements) {
            s = s.replace(from, to)
        }
        return s.replace(Regex("\\s+"), " ").trim()
    }

    fun handle(context: Context, raw: String): String? {
        val text = normalizeMultilingual(raw)
        val hasAlarmWord = text.contains("alarm") || text.contains("wake me up") ||
            text.contains("baje") || text.contains("utha") || text.contains("jaga")
        val hasReminderWord = text.contains("remind") || text.contains("yaad") ||
            text.contains("monot") || text.contains("monot rakhiba")

        if (!hasAlarmWord && !hasReminderWord) return null

        // Snooze active alarm/reminder (e.g. "snooze alarm for 10 minutes")
        if (text.contains("snooze")) {
            val mins = Regex("(\\d{1,2})\\s*(minute|minutes|min|mins)").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 10
            val all = NexaAlarmStore.listAll()
            val target = all.firstOrNull { (hasAlarmWord && it.kind == NexaScheduleKind.ALARM) || (hasReminderWord && it.kind == NexaScheduleKind.REMINDER) }
                ?: all.firstOrNull()
                ?: return "No alarm found to snooze."
            return when (val res = NexaAlarmEngine.snooze(context, target.id, mins)) {
                is ScheduleResult.Scheduled -> "Snoozed for $mins minutes: ${res.message}"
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
                is ScheduleResult.Scheduled -> res.message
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
                all.firstOrNull { it.hour == timeMatch.first && it.minute == timeMatch.second }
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

        // Relative alarm: e.g. "2 minute after 1 alarm ..."
        val relAlarm = Regex("(\\d{1,3})\\s*(seconds?|secs?|minutes?|mins?|hours?)\\s*(?:after|in|later)\\b").find(text)
        if (hasAlarmWord && relAlarm != null) {
            val amount = relAlarm.groupValues[1].toLongOrNull() ?: 0L
            val unit = relAlarm.groupValues[2]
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
                    is ScheduleResult.Scheduled -> res.message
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
                is ScheduleResult.Scheduled -> res.message
                is ScheduleResult.PermissionRequired -> res.message
                is ScheduleResult.Failed -> res.message
            }
        }

        // Relative reminder: English, Hindi ("baad"), Assamese ("pisot")
        val relAfter = Regex("remind me to (.+?) (?:after|in) (\\d{1,3})\\s*(seconds?|secs?|minutes?|mins?|hours?)").find(text)
            ?: Regex("remind me (?:after|in) (\\d{1,3})\\s*(seconds?|secs?|minutes?|mins?|hours?) to (.+)").find(text)
            ?: Regex("(\\d{1,3})\\s*(minutes?|mins?|minute|minit|hours?|ghanta)\\s*(?:baad|pisot)\\s*(?:yaad|monot|remind).*?(?:for|to|ke liye)?\\s*(.*)").find(text)
        if (relAfter != null) {
            val groups = relAfter.groupValues
            val isHindiOrAssamese = groups[1].toLongOrNull() != null && (text.contains("baad") || text.contains("pisot"))
            val isFirstPattern = !isHindiOrAssamese && groups[2].toLongOrNull() != null
            val amount = when {
                isHindiOrAssamese -> groups[1].toLongOrNull() ?: 0L
                isFirstPattern -> groups[2].toLongOrNull() ?: 0L
                else -> groups[1].toLongOrNull() ?: 0L
            }
            val unit = when {
                isHindiOrAssamese -> groups[2]
                isFirstPattern -> groups[3]
                else -> groups[2]
            }
            val rawTask = when {
                isHindiOrAssamese -> groups.getOrNull(3).orEmpty().ifBlank { "NEXA Reminder" }
                isFirstPattern -> groups[1]
                else -> groups[3]
            }.trim()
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
                is ScheduleResult.Scheduled -> res.message
                is ScheduleResult.PermissionRequired -> res.message
                is ScheduleResult.Failed -> res.message
            }
        }

        // Recurring or clock-time alarm / reminder
        val hasSpecificWeekday = listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")
            .any { text.contains(it) }
        val recurrence = when {
            text.contains("every day") || text.contains("daily") || text.contains("har roz") || text.contains("protidin") -> NexaRecurrence.DAILY
            text.contains("weekday") -> NexaRecurrence.WEEKDAYS
            text.contains("every week") || text.contains("weekly") || (text.contains("every") && hasSpecificWeekday) -> NexaRecurrence.WEEKLY
            else -> NexaRecurrence.NONE
        }
        val tomorrow = text.contains("tomorrow") || text.contains("kal") || text.contains("kailoi")
        val time = parseClockTime(text)
        if (time == null) {
            return "What time should I set that ${if (hasAlarmWord && !hasReminderWord) "alarm" else "reminder"} for?"
        }
        val kind = if (hasAlarmWord && !hasReminderWord) NexaScheduleKind.ALARM else NexaScheduleKind.REMINDER
        val title = if (kind == NexaScheduleKind.ALARM) {
            "Alarm"
        } else {
            text.replace(Regex("\\b(hey\\s+nexa|nexa|remind\\s+me|reminder|every\\s+day|daily|every\\s+(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday)|tomorrow|today|kal|kailoi|morning|night|evening|diya|lagai|set|for|at|to|baje)\\b"), " ")
                .replace(Regex("\\b\\d{1,2}(:\\d{2})?\\s*(am|pm)?\\b"), " ")
                .replace(Regex("[,]+"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
                .ifBlank { "NEXA Reminder" }
                .replaceFirstChar(Char::uppercase)
        }
        val triggerAt = NexaAlarmEngine.computeNextTriggerMillis(time.first, time.second, tomorrow = tomorrow)
        val item = NexaScheduledItem(
            id = UUID.randomUUID().toString(),
            kind = kind,
            title = title,
            hour = time.first,
            minute = time.second,
            triggerAtMillis = triggerAt,
            recurrence = recurrence
        )
        return when (val res = NexaAlarmEngine.schedule(context, item)) {
            is ScheduleResult.Scheduled -> res.message
            is ScheduleResult.PermissionRequired -> res.message
            is ScheduleResult.Failed -> res.message
        }
    }

    fun parseClockTime(text: String): Pair<Int, Int>? {
        val normalized = normalizeMultilingual(text)
        val m = Regex("(?:at|for|to|baje|tat)?\\s*(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm|baje|tat)?\\b").find(normalized)
            ?: return null
        var hour = m.groupValues[1].toIntOrNull() ?: return null
        val minute = m.groupValues[2].ifBlank { "0" }.toIntOrNull() ?: 0
        val ampm = m.groupValues[3].lowercase(Locale.US)
        val isMorning = normalized.contains("morning") || normalized.contains("subah") || normalized.contains("ratipua") || normalized.contains("puwa")
        val isEvening = normalized.contains("evening") || normalized.contains("night") ||
            normalized.contains("shaam") || normalized.contains("godhuli") || normalized.contains("rati") || normalized.contains("raat")
        if ((ampm == "pm" || (ampm != "am" && isEvening)) && hour in 1..11) hour += 12
        if ((ampm == "am" || (ampm != "pm" && isMorning)) && hour == 12) hour = 0
        if (hour !in 0..23 || minute !in 0..59) return null
        return Pair(hour, minute)
    }
}
