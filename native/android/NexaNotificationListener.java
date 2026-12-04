package ai.nexa.personal;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Notification access plus media control.
 * Keeps the last notifications in memory only, filters out one-time passwords and
 * never writes anything to disk or the network.
 */
public class NexaNotificationListener extends NotificationListenerService {

    private static final String TAG = "NexaListener";
    private static final int MAX_ITEMS = 40;

    private static volatile NexaNotificationListener instance;
    private static final ArrayDeque<Item> ITEMS = new ArrayDeque<Item>();

    public static class Item {
        public String pkg = "";
        public String app = "";
        public String title = "";
        public String text = "";
        public long time = 0L;

        public String key() {
            return pkg + "|" + title + "|" + (time / 5000L);
        }
    }

    public static boolean isConnected() {
        return instance != null;
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        instance = this;
        Log.i(TAG, "notification listener connected");
    }

    @Override
    public void onListenerDisconnected() {
        instance = null;
        super.onListenerDisconnected();
        Log.i(TAG, "notification listener disconnected");
    }

    @Override
    public void onDestroy() {
        instance = null;
        super.onDestroy();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (sbn == null) return;
            Notification notification = sbn.getNotification();
            if (notification == null) return;
            Bundle extras = notification.extras;
            if (extras == null) return;

            CharSequence titleValue = extras.getCharSequence(Notification.EXTRA_TITLE);
            CharSequence textValue = extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
            if (textValue == null) textValue = extras.getCharSequence(Notification.EXTRA_TEXT);
            String title = titleValue == null ? "" : titleValue.toString().trim();
            String body = textValue == null ? "" : textValue.toString().trim();
            if (title.isEmpty() && body.isEmpty()) return;

            Item item = new Item();
            item.pkg = sbn.getPackageName() == null ? "" : sbn.getPackageName();
            item.app = appLabel(item.pkg);
            item.title = NexaBridge.stripSecrets(title);
            item.text = NexaBridge.stripSecrets(body);
            item.time = sbn.getPostTime();

            synchronized (ITEMS) {
                for (Item existing : ITEMS) {
                    if (existing.key().equals(item.key())) {
                        existing.text = item.text;
                        existing.title = item.title;
                        existing.time = item.time;
                        return;
                    }
                }
                ITEMS.addFirst(item);
                while (ITEMS.size() > MAX_ITEMS) ITEMS.removeLast();
            }
        } catch (Exception e) {
            Log.w(TAG, "onNotificationPosted", e);
        }
    }

    private String appLabel(String pkg) {
        try {
            android.content.pm.PackageManager pm = getPackageManager();
            android.content.pm.ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            return pm.getApplicationLabel(info).toString();
        } catch (Exception e) {
            return pkg;
        }
    }

    public static List<Item> snapshot(int limit) {
        int max = limit <= 0 ? 20 : Math.min(limit, MAX_ITEMS);
        List<Item> copy = new ArrayList<Item>();
        synchronized (ITEMS) {
            for (Item item : ITEMS) {
                copy.add(item);
                if (copy.size() >= max) break;
            }
        }
        return copy;
    }

    public static void clear() {
        synchronized (ITEMS) {
            ITEMS.clear();
        }
    }

    /** play / pause / next / previous through the active media session. */
    public static boolean media(Context ctx, String action) {
        try {
            MediaSessionManager manager = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (manager == null) return false;
            ComponentName component = new ComponentName(ctx, NexaNotificationListener.class);
            List<MediaController> sessions = manager.getActiveSessions(component);
            MediaController controller = null;
            for (MediaController candidate : sessions) {
                if (candidate.getPlaybackState() == null) continue;
                if (controller == null) controller = candidate;
                if (candidate.getPlaybackState().getState() == PlaybackState.STATE_PLAYING) {
                    controller = candidate;
                    break;
                }
            }
            if (controller == null) return false;
            MediaController.TransportControls controls = controller.getTransportControls();
            if ("play".equals(action)) controls.play();
            else if ("pause".equals(action)) controls.pause();
            else if ("next".equals(action)) controls.skipToNext();
            else if ("previous".equals(action)) controls.skipToPrevious();
            else return false;
            return true;
        } catch (Exception e) {
            Log.w(TAG, "media control failed", e);
            return false;
        }
    }
}
