package ai.nexa.personal;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Foreground "Hey NEXA" listener with an optional floating bubble.
 *
 * Wake detection uses the phone's own on-device speech recogniser in a continuous loop
 * (RecognizerIntent.EXTRA_PREFER_OFFLINE). No audio leaves the device and no cloud
 * wake-word service is used. It costs battery, which is why the toggle explains it.
 */
public class NexaVoiceService extends Service implements RecognitionListener {

    private static final String TAG = "NexaVoice";
    public static final String ACTION_START = "ai.nexa.personal.action.START_WAKE";
    public static final String ACTION_STOP = "ai.nexa.personal.action.STOP_WAKE";
    private static final String CHANNEL_ID = "nexa-wake";
    private static final int NOTIFICATION_ID = 4211;

    public static volatile boolean running = false;

    private SpeechRecognizer recognizer;
    private boolean listening = false;
    private boolean stopped = false;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean awaitingCommand = false;
    private long commandDeadline = 0L;
    private WindowManager windowManager;
    private View bubble;
    private boolean bubbleShown = false;

    private static final String[] WAKE_PHRASES = new String[] {
        "hey nexa", "hey nex", "hey next", "hey nexus", "ok nexa", "okay nexa", "hi nexa", "hey nixa"
    };

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopEverything();
            stopSelf();
            return START_NOT_STICKY;
        }
        startInForeground();
        running = true;
        stopped = false;
        if (NexaBridge.overlayAllowed(this)) showBubble(false);
        startListening(0);
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        stopEverything();
        super.onDestroy();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        // Keep listening; the notification is the user's off switch.
        super.onTaskRemoved(rootIntent);
    }

    // ------------------------------------------------------------------ foreground

    private void createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        try {
            NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager == null) return;
            NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "Hey NEXA listener", NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("Keeps the on-device wake word listener running.");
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

        Intent stop = new Intent(this, NexaVoiceService.class);
        stop.setAction(ACTION_STOP);
        PendingIntent stopIntent = PendingIntent.getService(this, 1, stop, flags);

        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            ? new Notification.Builder(this, CHANNEL_ID)
            : new Notification.Builder(this);
        builder.setContentTitle("Hey NEXA is listening")
            .setContentText("On-device wake word. Tap to open NEXA.")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(new Notification.Action.Builder(
                android.R.drawable.ic_menu_close_clear_cancel, "Stop listening", stopIntent
            ).build());
        return builder.build();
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
        }
    }

    private void stopEverything() {
        stopped = true;
        running = false;
        listening = false;
        handler.removeCallbacksAndMessages(null);
        try {
            if (recognizer != null) {
                recognizer.cancel();
                recognizer.destroy();
            }
        } catch (Exception ignored) {}
        recognizer = null;
        hideBubble();
        try {
            stopForeground(true);
        } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------------ listening

    private void startListening(long delayMs) {
        handler.postDelayed(new Runnable() {
            public void run() {
                if (stopped) return;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                    && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    Log.w(TAG, "microphone permission missing");
                    return;
                }
                try {
                    if (recognizer == null) {
                        recognizer = SpeechRecognizer.createSpeechRecognizer(NexaVoiceService.this);
                        recognizer.setRecognitionListener(NexaVoiceService.this);
                    }
                    Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                    intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
                    String lang = NexaBridge.recall(NexaVoiceService.this, NexaBridge.KEY_TTS_LANG);
                    intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang.isEmpty() ? "en-IN" : lang);
                    intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
                    intent.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
                    intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
                    recognizer.startListening(intent);
                    listening = true;
                } catch (Exception e) {
                    listening = false;
                    startListening(3000);
                }
            }
        }, delayMs);
    }

    private void restartListening() {
        if (stopped) return;
        listening = false;
        startListening(1200);
    }

    private void checkPhrase(String spoken) {
        if (spoken == null) return;
        String value = spoken.toLowerCase(Locale.US);
        for (String phrase : WAKE_PHRASES) {
            if (value.contains(phrase)) {
                onWakeWord();
                return;
            }
        }
    }

    private void onWakeWord() {
        NexaBridge.remember(this, NexaBridge.KEY_WAKE_AT, String.valueOf(System.currentTimeMillis()));
        NexaBridge.speak(this, "Yes?");
        if (NexaBridge.overlayAllowed(this)) showBubble(true);
        awaitingCommand = true;
        commandDeadline = System.currentTimeMillis() + 9000L;
        handler.postDelayed(new Runnable() {
            public void run() {
                if (!awaitingCommand) return;
                if (System.currentTimeMillis() < commandDeadline) return;
                awaitingCommand = false;
                Log.i(TAG, "no command heard after the wake word");
            }
        }, 9500L);
        Log.i(TAG, "wake word detected");
    }

    /** Stores the captured command, shows it and lets the app run it. */
    private void deliverCommand(String spoken) {
        awaitingCommand = false;
        String command = spoken == null ? "" : spoken.trim();
        if (command.isEmpty()) return;
        NexaBridge.remember(
            this,
            NexaBridge.KEY_PENDING_COMMAND,
            command + "\n" + System.currentTimeMillis()
        );
        NexaBridge.notifyCommand(this, command);
        hideBubble();
        Log.i(TAG, "command captured: " + command);
    }

    // RecognitionListener

    @Override public void onReadyForSpeech(Bundle params) {}
    @Override public void onBeginningOfSpeech() {}
    @Override public void onRmsChanged(float rmsdB) {}
    @Override public void onBufferReceived(byte[] buffer) {}
    @Override public void onEndOfSpeech() {}

    @Override
    public void onError(int error) {
        restartListening();
    }

    @Override
    public void onResults(Bundle results) {
        String spoken = best(results);
        if (awaitingCommand && System.currentTimeMillis() <= commandDeadline + 4000L) {
            if (spoken != null && !spoken.trim().isEmpty()) {
                deliverCommand(spoken);
            } else {
                awaitingCommand = false;
            }
        } else {
            checkPhrase(spoken);
        }
        restartListening();
    }

    @Override
    public void onPartialResults(Bundle partialResults) {
        // While waiting for a command, partials are the command in progress, not a wake phrase.
        if (awaitingCommand) return;
        checkPhrase(best(partialResults));
    }

    @Override
    public void onEvent(int eventType, Bundle params) {}

    private String best(Bundle bundle) {
        try {
            ArrayList<String> matches = bundle.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            if (matches == null || matches.isEmpty()) return "";
            return matches.get(0);
        } catch (Exception e) {
            return "";
        }
    }

    // ------------------------------------------------------------------ bubble

    private void showBubble(boolean withHint) {
        if (bubbleShown) return;
        try {
            windowManager = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
            if (windowManager == null) return;
            TextView view = new TextView(this);
            view.setText(withHint ? "NEXA is here" : "NEXA");
            view.setTextColor(Color.WHITE);
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            view.setGravity(Gravity.CENTER);
            GradientDrawable background = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, new int[] { 0xFF22D3EE, 0xFFA855F7 }
            );
            background.setCornerRadius(64f);
            view.setBackground(background);
            int size = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, withHint ? 96 : 64, getResources().getDisplayMetrics());
            int height = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 64, getResources().getDisplayMetrics());

            int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                size, height, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            );
            params.gravity = Gravity.BOTTOM | Gravity.END;
            params.x = 24;
            params.y = 180;

            view.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    try {
                        Intent open = new Intent(NexaVoiceService.this, MainActivity.class);
                        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                        startActivity(open);
                    } catch (Exception ignored) {}
                }
            });
            view.setOnTouchListener(new View.OnTouchListener() {
                public boolean onTouch(View v, MotionEvent event) {
                    if (event.getAction() == MotionEvent.ACTION_UP) v.performClick();
                    return false;
                }
            });

            windowManager.addView(view, params);
            bubble = view;
            bubbleShown = true;
            handler.postDelayed(new Runnable() {
                public void run() {
                    hideBubble();
                }
            }, withHint ? 20000 : 6000);
        } catch (Exception e) {
            Log.w(TAG, "bubble failed", e);
        }
    }

    private void hideBubble() {
        try {
            if (bubble != null && windowManager != null) windowManager.removeView(bubble);
        } catch (Exception ignored) {}
        bubble = null;
        bubbleShown = false;
    }
}
