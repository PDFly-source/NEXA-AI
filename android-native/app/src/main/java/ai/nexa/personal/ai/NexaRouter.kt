package ai.nexa.personal.ai

import android.content.Context
import org.json.JSONObject
import java.util.Locale

/**
 * The fast path: a deterministic, offline answer for the commands a phone can do in
 * milliseconds. It runs before the model, so "torch on" never waits for a network round trip
 * and a command is never answered with a description of what NEXA could do.
 */
object NexaRouter {

    /** Returns the spoken confirmation, or null when the model should handle it. */
    fun route(ctx: Context, raw: String?): String? {
        val text = raw?.lowercase(Locale.US)?.trim()?.trimEnd('.', '!', '?') ?: return null
        if (text.isEmpty()) return null

        NexaAutomation.route(ctx, text)?.let { return it }

        if (text in setOf("stop", "cancel", "chup", "ruko", "band karo", "bas")) return "Theek hai."

        if (text.contains("read my notifications") || text.contains("read notifications") ||
            text.contains("what notifications") || text.contains("notification padh") ||
            text.contains("messages aaye") || text.contains("missed notifications")) {
            return run(ctx, NexaTools.READ_NOTIFICATIONS, JSONObject())
        }

        torch(text)?.let { return it }
        alarm(text)?.let { return run(ctx, NexaTools.SET_ALARM, it) }
        timer(text)?.let { return run(ctx, NexaTools.SET_TIMER, it) }
        volume(text)?.let { return run(ctx, NexaTools.SET_VOLUME, it) }
        if (text.startsWith("call ") || text.startsWith("phone karo ")) {
            val who = text.removePrefix("call ").removePrefix("phone karo ").trim()
            if (who.isNotEmpty()) return run(ctx, NexaTools.CALL_CONTACT, JSONObject().put("contact", who))
        }
        if (text.contains("battery") || text.contains("kitni charge") || text == "what is the time" || text == "time kya hai") {
            return run(ctx, NexaTools.DEVICE_STATUS, JSONObject())
        }
        settingsPanel(text)?.let { return run(ctx, NexaTools.OPEN_SETTINGS, JSONObject().put("panel", it)) }
        if (text.startsWith("play ") && (text.contains("youtube") || text.contains("video"))) {
            val query = text.removePrefix("play ").replace("on youtube", "").replace("youtube", "").trim()
            if (query.isNotEmpty()) return run(ctx, NexaTools.PLAY_YOUTUBE, JSONObject().put("query", query))
        }
        if (isOpenVerb(text)) {
            val target = NexaTools.cleanAppName(text)
            if (target.isNotEmpty() && target.split(" ").size <= 3) {
                return run(ctx, NexaTools.OPEN_APP, JSONObject().put("app_name", target))
            }
        }
        return null
    }

    private fun run(ctx: Context, tool: String, args: JSONObject): String = NexaTools.execute(ctx, tool, args)

    private fun isOpenVerb(text: String): Boolean {
        val verbs = listOf("open ", "launch ", "start ", "kholo", "khol ", "khulo", "kholi", "चालू", "खोल", "খোল", "ওপেন")
        return verbs.any { text.startsWith(it) || text.endsWith(it) }
    }

    private fun torch(text: String): String? {
        if (!listOf("torch", "flashlight", "flash", "light").any { text.contains(it) }) return null
        val on = listOf("on", "chalu", "start").any { text.contains(it) }
        val off = listOf("off", "band", "stop").any { text.contains(it) }
        if (!on && !off) return null
        return if (on) "Torch on." else "Torch off."
    }

    private fun volume(text: String): JSONObject? {
        if (!text.contains("volume") && !text.contains("awaaz")) return null
        if (text.contains("mute") || text.contains("band")) return JSONObject().put("direction", "mute")
        if (text.contains("up") || text.contains("badhao") || text.contains("zyada")) return JSONObject().put("direction", "up")
        if (text.contains("down") || text.contains("kam")) return JSONObject().put("direction", "down")
        val match = Regex("(\\d{1,3})").find(text) ?: return null
        return JSONObject().put("level", match.groupValues[1].toInt())
    }

    private fun alarm(text: String): JSONObject? {
        if (!text.contains("alarm")) return null
        val match = Regex("(\\d{1,2})[:.\\s]?(\\d{2})?\\s*(am|pm)?").find(text.replace("alarm", "").trim()) ?: return null
        var hour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: 0
        val meridiem = match.groupValues[3].lowercase(Locale.US)
        if (meridiem == "pm" && hour < 12) hour += 12
        if (meridiem == "am" && hour == 12) hour = 0
        if (hour > 23 || minute > 59) return null
        return JSONObject().put("hour", hour).put("minute", minute)
    }

    private fun timer(text: String): JSONObject? {
        if (!text.contains("timer")) return null
        val match = Regex("(\\d{1,3})\\s*(second|sec|minute|min|hour|ghanta|minute)").find(text) ?: return null
        val value = match.groupValues[1].toIntOrNull() ?: return null
        val unit = match.groupValues[2]
        val seconds = when {
            unit.startsWith("hour") || unit == "ghanta" -> value * 3600
            unit.startsWith("min") -> value * 60
            else -> value
        }
        return JSONObject().put("seconds", seconds)
    }

    private fun settingsPanel(text: String): String? {
        if (!text.contains("setting")) return null
        return when {
            text.contains("wifi") || text.contains("wi-fi") -> "wifi"
            text.contains("bluetooth") -> "bluetooth"
            text.contains("battery") -> "battery"
            text.contains("display") -> "display"
            text.contains("sound") -> "sound"
            text.contains("location") -> "location"
            text.contains("accessib") -> "accessibility"
            text.contains("data") -> "data"
            else -> "settings"
        }
    }
}
