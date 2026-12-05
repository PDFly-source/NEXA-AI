package __PACKAGE__;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/**
 * Home-screen orb widget: shows the last thing NEXA said and opens the assistant on tap.
 * It holds no data of its own; the text is one short line kept in preferences.
 */
public class NexaWidgetProvider extends AppWidgetProvider {

    public static final String ACTION_UPDATE = "ai.nexa.personal.WIDGET_UPDATE";

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        try {
            for (int id : ids) manager.updateAppWidget(id, build(context));
        } catch (Exception ignored) {}
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (intent == null || !ACTION_UPDATE.equals(intent.getAction())) return;
        try {
            AppWidgetManager manager = AppWidgetManager.getInstance(context);
            int[] ids = manager.getAppWidgetIds(new ComponentName(context, NexaWidgetProvider.class));
            for (int id : ids) manager.updateAppWidget(id, build(context));
        } catch (Exception ignored) {}
    }

    public static RemoteViews build(Context context) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.nexa_widget);
        String status = NexaBridge.recall(context, NexaBridge.KEY_WIDGET_STATUS);
        views.setTextViewText(R.id.widget_status,
            status == null || status.trim().isEmpty() ? "Tap to talk" : status.trim());
        try {
            Intent open = new Intent(context, MainActivity.class);
            open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pending = PendingIntent.getActivity(
                context, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            views.setOnClickPendingIntent(R.id.widget_root, pending);
        } catch (Exception ignored) {}
        return views;
    }

    public static void push(Context context, String status) {
        try {
            String line = status == null ? "" : status.trim();
            if (line.length() > 120) line = line.substring(0, 117) + "...";
            NexaBridge.remember(context, NexaBridge.KEY_WIDGET_STATUS, line);
            Intent intent = new Intent(context, NexaWidgetProvider.class);
            intent.setAction(ACTION_UPDATE);
            context.sendBroadcast(intent);
        } catch (Exception ignored) {}
    }
}
