package ai.nexa.personal.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import ai.nexa.personal.R
import ai.nexa.personal.ui.MainActivity

/**
 * Native Home-Screen Command Center Widget.
 * Launches Talk, Type, or Vision directly while keeping sensitive memories private.
 */
class NexaCommandWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (appWidgetId in appWidgetIds) {
            val views = RemoteViews(context.packageName, R.layout.nexa_command_widget)
            views.setOnClickPendingIntent(R.id.widget_talk_btn, launchPendingIntent(context, "nexa://talk", 101))
            views.setOnClickPendingIntent(R.id.widget_type_btn, launchPendingIntent(context, "nexa://type", 102))
            views.setOnClickPendingIntent(R.id.widget_vision_btn, launchPendingIntent(context, "nexa://vision", 103))
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }

    private fun launchPendingIntent(context: Context, deepLink: String, reqCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("nexa_deep_link", deepLink)
        }
        return PendingIntent.getActivity(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
