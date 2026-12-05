package __PACKAGE__;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

/**
 * Keeps the offline "Hey NEXA" listener alive in the background.
 *
 * Before this service the Vosk engine ran inside the WebView process, so Android paused it as
 * soon as the app went to the background and the wake word stopped answering. A foreground
 * service with the microphone type is the only way Android allows continuous capture, and the
 * low-importance notification is the user's visible off switch.
 *
 * The notification never lies: it says "listening" only while the recogniser is really reading
 * audio, and it changes to the reason when the engine stops.
 */
public class NexaWakeService extends Service implements NexaWakeWord.Listener {

    private static final String TAG = "NexaWakeService";
    public static final String ACTION_START = "ai.nexa.personal.action.START_OFFLINE_WAKE";
    public static final String ACTION_STOP = "ai.nexa.personal.action.STOP_OFFLINE_WAKE";
    private static final String CHANNEL_ID = "nexa-wake-offline";
    private static final int NOTIFICATION_ID = 4213;

    public static volatile boolean running = false;
    public static volatile String state = "stopped";
    private static volatile String wakePhrase = "";
    private static volatile long lastWakeAt = 0L;

    public static void start(Context ctx) {
        try {
            Intent intent = new Intent(ctx, NexaWakeService.class).setAction(ACTION_START);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(intent);
            } else {
                ctx.startService(intent);
            }
        } catch (Exception e) {
            Log.w(TAG, "start failed: " + e);
        }
    }

    public static void stop(Context ctx) {
        try {
            ctx.startService(new Intent(ctx, NexaWakeService.class).setAction(ACTION_STOP));
        } catch (Exception e) {
            Log.w(TAG, "stop failed: " + e);
        }
    }

    public static boolean isRunning() {
        return running;
    }

    public static String lastPhrase() {
        return wakePhrase;
    }

    public static long lastWake() {
        return lastWakeAt;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            shutdown();
            return START_NOT_STICKY;
        }
        startInForeground();
        running = true;
        state = "starting";
        NexaWakeWord.setListener(this);
        NexaWakeWord.start(this);
        updateNotification();
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        shutdown();
        super.onDestroy();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        // Swiping the app away must not turn the wake word off; the notification is the switch.
        super.onTaskRemoved(rootIntent);
    }

    private void shutdown() {
        running = false;
        state = "stopped";
        NexaWakeWord.setListener(null);
        NexaWakeWord.stop();
        try {
            stopForeground(true);
        } catch (Exception ignored) {}
        stopSelf();
    }

    // ------------------------------------------------------------------ notification

    private void createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        try {
            NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager == null) return;
            NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "Offline wake word", NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("Keeps the on-device Hey NEXA listener running.");
            channel.setShowBadge(false);
            manager.createNotificationChannel(channel);
        } catch (Exception ignored) {}
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent openIntent = PendingIntent.getActivity(this, 0, open, flags);

        Intent stop = new Intent(this, NexaWakeService.class).setAction(ACTION_STOP);
        PendingIntent stopIntent = PendingIntent.getService(this, 1, stop, flags);

        boolean listening = running && "listening".equals(state);
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            ? new Notification.Builder(this, CHANNEL_ID)
            : new Notification.Builder(this);
        builder.setContentTitle("NEXA is listening for \u201CHey NEXA\u201D")
            .setContentText(listening ? "Tap Stop to turn off wake word" : describeState())
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .setShowWhen(false)
            .setContentIntent(openIntent)
            .addAction(new Notification.Action.Builder(
                android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopIntent
            ).build());
        return builder.build();
    }

    private String describeState() {
        if ("starting".equals(state)) return "Loading the on-device model\u2026";
        if (state != null && state.startsWith("error:")) return "Stopped: " + state.substring(6);
        if ("stopped".equals(state)) return "Wake word is off";
        return "Tap Stop to turn off wake word";
    }

    private void startInForeground() {
        try {
            Notification notification = buildNotification();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
        } catch (Exception e) {
            Log.w(TAG, "startForeground failed", e);
            state = "error:" + e.getMessage();
        }
    }

    private void updateNotification() {
        try {
            NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager != null && running) manager.notify(NOTIFICATION_ID, buildNotification());
        } catch (Exception e) {
            Log.w(TAG, "updateNotification: " + e);
        }
    }

    // ------------------------------------------------------------------ engine callbacks

    @Override
    public void onWake(String phrase) {
        wakePhrase = phrase == null || phrase.isEmpty() ? "hey nexa" : phrase;
        lastWakeAt = System.currentTimeMillis();
        NexaBridge.remember(this, NexaBridge.KEY_WAKE_AT, String.valueOf(lastWakeAt));
        NexaBridge.emitWake(wakePhrase);
        // Free the microphone, acknowledge, then listen again. Speaking over an open
        // recogniser makes NEXA hear its own "Yes?" and wake itself.
        NexaWakeWord.pauseEngine();
        NexaBridge.speakWait(this, "Yes?", NexaBridge.recall(this, NexaBridge.KEY_TTS_LANG),
            NexaBridge.recall(this, NexaBridge.KEY_TTS_GENDER), new NexaBridge.SpeechDone() {
                @Override public void onDone(boolean spoken) {
                    NexaWakeWord.resumeEngine();
                }
            });
    }

    @Override
    public void onEngineError(String message) {
        String reason = message == null ? "wake engine error" : message;
        state = "error:" + reason;
        running = false;
        NexaBridge.emitWakeError(reason);
        updateNotification();
        Log.w(TAG, "engine error: " + reason);
    }

    @Override
    public void onEngineState(boolean isRunning, String reason) {
        if (isRunning) {
            state = "listening";
            running = true;
        } else if (reason != null && reason.startsWith("error")) {
            state = reason;
        } else {
            state = "stopped";
        }
        NexaBridge.emitWakeState(isRunning, reason);
        updateNotification();
    }
}
