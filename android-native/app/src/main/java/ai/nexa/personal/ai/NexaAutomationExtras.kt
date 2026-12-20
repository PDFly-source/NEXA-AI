package ai.nexa.personal.ai

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import android.provider.Settings

/**
 * Extra deterministic productivity and navigation automations.
 * Every external action opens a reviewable Android app/screen; this layer never
 * silently sends messages, creates calendar records, changes secure settings or pays.
 */
internal object NexaAutomationExtras {
    fun route(context: Context, raw: String): String? {
        val ctx = context.applicationContext
        val command = raw.trim()
        val lower = command.lowercase()
        if (command.isBlank()) return null

        val calendarPrefix = listOf("add calendar event ", "create calendar event ", "schedule event ")
            .firstOrNull { lower.startsWith(it) }
        if (calendarPrefix != null) {
            val title = command.substring(calendarPrefix.length).trim()
            if (title.isBlank()) return "Tell me the calendar event title."
            return launch(ctx, Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
                .putExtra(CalendarContract.Events.TITLE, title)
                .putExtra(CalendarContract.Events.DESCRIPTION, "Created from a NEXA voice request."),
                "Calendar opened with “$title” as a draft. Review the date, time and details, then save it.",
                "Could not open the calendar app.")
        }

        val navigatePrefix = listOf("navigate to ", "directions to ", "take me to ")
            .firstOrNull { lower.startsWith(it) }
        if (navigatePrefix != null) {
            val place = command.substring(navigatePrefix.length).trim()
            if (place.isBlank()) return "Tell me the destination."
            val uri = Uri.parse("google.navigation:q=" + Uri.encode(place))
            return launch(ctx, Intent(Intent.ACTION_VIEW, uri), "Opening navigation to $place.", "No compatible maps app is available.")
        }

        val mapsPrefix = listOf("search maps for ", "find on maps ")
            .firstOrNull { lower.startsWith(it) }
        if (mapsPrefix != null) {
            val place = command.substring(mapsPrefix.length).trim()
            if (place.isBlank()) return "Tell me what place to search for."
            return launch(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(place))),
                "Opening map results for $place.", "No compatible maps app is available.")
        }

        val sharePrefix = listOf("share a note ", "share note ")
            .firstOrNull { lower.startsWith(it) }
        if (sharePrefix != null) {
            val note = command.substring(sharePrefix.length).trim()
            if (note.isBlank()) return "Tell me what note to share."
            val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, note)
            return launch(ctx, Intent.createChooser(intent, "Share note").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                "The Android share sheet is open. Choose the app and recipient yourself.", "Could not open the share sheet.")
        }

        val settingsPrefix = listOf("open app settings for ", "app settings for ")
            .firstOrNull { lower.startsWith(it) }
        if (settingsPrefix != null) {
            val label = command.substring(settingsPrefix.length).trim()
            if (label.isBlank()) return "Tell me the app name."
            val pm = ctx.packageManager
            val app = pm.getInstalledApplications(0).firstOrNull {
                pm.getApplicationLabel(it).toString().equals(label, ignoreCase = true)
            } ?: return "$label is not installed."
            return launch(ctx, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + app.packageName)),
                "Opening settings for $label. Review any changes before saving.", "Could not open app settings.")
        }

        if (lower in setOf("open battery saver settings", "battery saver settings", "manage battery optimization")) {
            return launch(ctx, Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS),
                "Opening Battery Saver settings. Review and change it there.", "Battery settings are unavailable on this phone.")
        }

        if (lower in setOf("open notification settings", "notification settings")) {
            return launch(ctx, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName),
                "Opening NEXA notification settings.", "Could not open notification settings.")
        }
        return null
    }

    private fun launch(context: Context, intent: Intent, success: String, failure: String): String =
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            success
        } catch (_: Exception) {
            failure
        }
}
