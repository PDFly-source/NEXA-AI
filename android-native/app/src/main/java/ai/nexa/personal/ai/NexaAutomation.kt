package ai.nexa.personal.ai

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.os.BatteryManager
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.core.NexaPerms
import ai.nexa.personal.service.NexaNotificationListener
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Deterministic on-device actions. External side effects open a review UI, never auto-send/pay. */
object NexaAutomation {
    fun route(context: Context, raw: String): String? {
        val ctx = context.applicationContext
        val text = raw.trim().lowercase(Locale.ROOT)
        if (text.isBlank()) return null
        if (text in setOf("stop", "cancel", "bas", "never mind", "nevermind", "ruko")) return "Okay, stopped."

        if (text in setOf("who is calling", "who's calling", "incoming call", "read caller", "কোনে ফোন কৰিছে", "কোনে কল কৰিছে")) {
            if (!NexaPrefs.callAssistant) return "Call Assistant is off. Enable it in NEXA Control Studio first."
            if (!NexaPerms.notificationAccess(ctx)) return "Notification Access is required. Enable it in Android Settings, then return to NEXA."
            val call = NexaNotificationListener.latestCall()
                ?: return "No incoming-call notification is currently available. Android or the phone app may hide caller details."
            val label = runCatching {
                ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(call.app, 0)).toString()
            }.getOrDefault("Phone")
            val caller = (call.title + " " + call.text).trim()
                .replace(Regex("\\b\\d{6}\\b"), "[hidden]")
                .take(180)
            return if (caller.isBlank()) "An incoming call notification was detected from $label, but caller details are hidden."
                else "Incoming call notification from $label: $caller. NEXA has not answered or rejected the call."
        }

        if (text in setOf("read notifications", "read my notifications", "show notifications", "what are my notifications", "নোটিফিকেচন পঢ়া", "নোটিফিকেচন দেখুওৱা")) {
            if (!NexaPrefs.notificationReading) return "Notification reading is off. Enable it in NEXA Control Studio first."
            if (!NexaPerms.notificationAccess(ctx)) {
                return "Notification access is off. Open NEXA Control Studio and enable Notification Access in Android Settings first."
            }
            val entries = NexaNotificationListener.latest(5)
            if (entries.isEmpty()) return "There are no recent notifications available to read."
            return entries.joinToString(". ") { entry ->
                val appLabel = runCatching {
                    ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(entry.app, 0)).toString()
                }.getOrDefault(entry.app.substringAfterLast('.'))
                val safeText = (entry.title + " " + entry.text)
                    .replace(Regex("\\b\\d{6}\\b"), "[hidden]")
                    .replace(Regex("(?i)\\b(otp|pin|password|cvv|verification code)\\s*[:\\-]?\\s*\\S+"), "[hidden]")
                    .take(240)
                "$appLabel: $safeText"
            }
        }

        NexaAutomationExtras.route(ctx, raw)?.let { return it }

        if (text in setOf("list routines", "show routines", "my routines", "routine list", "মোৰ ৰুটিন দেখুওৱা", "ৰুটিন দেখুওৱা")) {
            val routines = NexaPrefs.routineList
            return if (routines.isEmpty()) "You have no saved routines yet. Say create routine named Focus: open Calendar, set a 25 minute timer."
            else "Your saved routines: " + routines.joinToString("; ") { it.substringBefore('|') } + "."
        }

        val deleteRoutine = Regex("^(?:delete|remove) routine\\s+(.+)$").find(text)
        if (deleteRoutine != null) {
            val name = deleteRoutine.groupValues[1].trim()
            val before = NexaPrefs.routineList
            val after = before.filterNot { it.substringBefore('|').equals(name, true) }
            if (after.size == before.size) return "I could not find a routine named $name."
            NexaPrefs.routineList = after
            return "Routine $name deleted."
        }

        val renameRoutine = Regex("^rename routine\\s+(.+?)\\s+to\\s+(.+)$").find(text)
        if (renameRoutine != null) {
            val oldName = renameRoutine.groupValues[1].trim()
            val newName = renameRoutine.groupValues[2].trim().take(40)
            if (newName.isBlank() || newName.contains('|')) return "Please give the routine a valid new name."
            val routines = NexaPrefs.routineList.toMutableList()
            val index = routines.indexOfFirst { it.substringBefore('|').equals(oldName, true) }
            if (index < 0) return "I could not find a routine named $oldName."
            if (routines.any { it.substringBefore('|').equals(newName, true) }) return "A routine named $newName already exists."
            routines[index] = newName + routines[index].substringAfter('|', "")
            NexaPrefs.routineList = routines
            return "Routine renamed to $newName."
        }

        createRoutine(text)?.let { (name, steps) ->
            NexaPrefs.routineList = (NexaPrefs.routineList.filterNot { it.substringBefore('|').equals(name, true) } +
                "${name}|${steps.joinToString(";;")}").takeLast(30).takeLast(30)
            return "Routine $name saved. Say, run $name, whenever you want."
        }
        val routineName = text.removePrefix("run routine ").removePrefix("run ").removePrefix("execute ").removePrefix("start routine ").removePrefix("চালু কৰা ").trim()
        NexaPrefs.routineList.firstOrNull { it.substringBefore('|').equals(routineName, true) }?.let { saved ->
            val steps = saved.substringAfter('|', "").split(";;").filter { it.isNotBlank() }
            if (steps.isEmpty()) return "That routine has no steps yet."
            val results = steps.mapIndexed { index, step ->
                val result = runCatching { route(ctx, step) }.getOrNull()
                when {
                    result == null -> "${index + 1}: unsupported — $step"
                    listOf("could not", "couldn't", "not available", "not installed", "permission or hardware", "valid alarm").any { marker -> result.lowercase(Locale.ROOT).contains(marker) } ->
                        "${index + 1}: failed — $step. $result"
                    else -> "${index + 1}: completed — $step. $result"
                }
            }
            val completed = results.count { it.contains(": completed —") }
            val failed = results.count { it.contains(": failed —") }
            val unsupported = results.count { it.contains(": unsupported —") }
            return "Routine $routineName finished. $completed completed, $failed failed, $unsupported unsupported. " + results.joinToString(". ")
        }

        if (text.contains("volume") || text.contains("awaaz") || text.contains("mute")) {
            val audio = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            when {
                text.contains("unmute") -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
                text.contains("mute") -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0)
                text.contains("badhao") || text.contains("increase") || text.contains("up") -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, 0)
                text.contains("kam") || text.contains("decrease") || text.contains("down") -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 0)
                Regex("\\d{1,3}").containsMatchIn(text) -> {
                    val percent = Regex("\\d{1,3}").find(text)!!.value.toInt().coerceIn(0, 100)
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, (max * percent / 100f).toInt(), 0)
                }
                else -> return null
            }
            return "Media volume updated."
        }

        if (text.contains("flashlight") || text.contains("torch")) {
            val on = listOf("on", "chalu", "start").any(text::contains)
            val off = listOf("off", "band", "stop").any(text::contains)
            if (!on && !off) return null
            return try {
                val manager = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                val camera = manager.cameraIdList.firstOrNull { manager.getCameraCharacteristics(it).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
                    ?: return "This phone has no available flashlight."
                manager.setTorchMode(camera, on)
                if (on) "Flashlight on." else "Flashlight off."
            } catch (_: Exception) { "Flashlight permission or hardware is unavailable." }
        }

        if (text.contains("timer")) {
            val m = Regex("(\\d{1,4})\\s*(seconds?|secs?|minutes?|mins?|hours?|hrs?)").find(text) ?: return null
            val amount = m.groupValues[1].toIntOrNull() ?: return null
            val unit = m.groupValues[2]
            val seconds = (when {
                unit.startsWith("hour") || unit.startsWith("hr") -> amount * 3600L
                unit.startsWith("min") -> amount * 60L
                else -> amount.toLong()
            }).coerceIn(1, 86400)
            return try {
                ctx.startActivity(Intent(AlarmClock.ACTION_SET_TIMER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(AlarmClock.EXTRA_LENGTH, seconds.toInt()).putExtra(AlarmClock.EXTRA_SKIP_UI, false))
                "Timer draft opened for "+seconds+" seconds. Confirm it in Clock."
            } catch (_: Exception) { "Clock app is not available." }
        }

        if (text.contains("alarm")) {
            val match = Regex("(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?").find(text) ?: return null
            var hour = match.groupValues[1].toIntOrNull() ?: return null
            val minute = match.groupValues[2].toIntOrNull() ?: 0
            when (match.groupValues[3]) { "pm" -> if (hour < 12) hour += 12; "am" -> if (hour == 12) hour = 0 }
            if (hour !in 0..23 || minute !in 0..59) return "Please say a valid alarm time."
            return try {
                ctx.startActivity(Intent(AlarmClock.ACTION_SET_ALARM).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(AlarmClock.EXTRA_HOUR, hour).putExtra(AlarmClock.EXTRA_MINUTES, minute)
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, false))
                "Alarm draft opened for "+("%02d:%02d".format(hour, minute))+". Confirm it in Clock."
            } catch (_: Exception) { "Clock app is not available." }
        }

        if (text.contains("what time") || text.contains("time kya") || text == "time" ||
            text.contains("today date") || (text.contains("today") && text.contains("date")) || text.contains("aaj ki date") || text.contains("what date") ||
            text.contains("battery") || text.contains("kitni battery")) {
            val battery = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val level = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            val now = Date()
            return buildString {
                if (text.contains("battery")) append("Battery $level percent. ")
                if (text.contains("date") || text.contains("aaj") || text.contains("today")) append(DateFormat.getDateInstance(DateFormat.FULL).format(now)).append(". ")
                if (text.contains("time") || text == "time" || text.contains("kya")) append(DateFormat.getTimeInstance(DateFormat.SHORT).format(now))
            }.trim().ifBlank { DateFormat.getDateTimeInstance().format(now) }
        }

        if (text.startsWith("call ") || text.startsWith("phone ")) {
            val contact = text.removePrefix("call ").removePrefix("phone ").trim()
            if (contact.isNotBlank()) return try {
                ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(contact))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                "Dialler opened. Review the number and tap Call."
            } catch (_: Exception) { "Could not open the dialler." }
        }

        if (text.contains("whatsapp")) {
            val message = text.substringAfter("whatsapp").replace(Regex("^(say|message|text|bolo)\\s*"), "").trim()
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"; putExtra(Intent.EXTRA_TEXT, message); setPackage("com.whatsapp")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return try {
                ctx.startActivity(share)
                "WhatsApp opened with a draft. Review recipient and message, then tap Send yourself."
            } catch (_: Exception) { "WhatsApp is not installed or could not be opened." }
        }

        if (text.contains("movie ticket") || text.contains("book tickets")) {
            return try {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q="+Uri.encode(raw))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                "Ticket search opened. Choose the show and seats; NEXA will not purchase or pay."
            } catch (_: Exception) { "Could not open ticket search." }
        }

        if (text.startsWith("open ") || text.startsWith("launch ")) {
            val label = raw.substringAfter(' ').trim()
            val pm = ctx.packageManager
            val match = pm.getInstalledApplications(0).firstOrNull { app -> pm.getApplicationLabel(app).toString().equals(label, true) }
            val launch = match?.let { pm.getLaunchIntentForPackage(it.packageName) }
            if (launch != null) return try {
                ctx.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); "$label opened."
            } catch (_: Exception) { "Could not open $label." }
        }
        return null
    }

    private fun createRoutine(text: String): Pair<String, List<String>>? {
        if (!text.startsWith("make a routine") && !text.startsWith("create routine") && !text.startsWith("routine banao")) return null
        val match = Regex("(?:called|named|ka naam)\\s+(.+?)(?::| with |,)(.+)").find(text) ?: return null
        val name = match.groupValues[1].trim().take(40)
        val steps = match.groupValues[2].split(",", " then ", " and then ").map { it.trim() }.filter { it.isNotBlank() }.take(10)
        return if (name.isNotBlank() && steps.isNotEmpty()) name to steps else null
    }
}
