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
import android.app.Person;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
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
    /* live session: the call-style notification the user can hang up from anywhere */
    private static final int SESSION_NOTIFICATION_ID = 4214;
    private static final String SESSION_CHANNEL_ID = "nexa-live-session";
    private boolean sessionActive = false;
    private boolean muted = false;
    /** True once startForeground() succeeded for this service instance. */
    private boolean foregroundUp = false;
    private long sessionStartedAt = 0L;
    private AudioManager audioManager;
    private AudioFocusRequest focusRequest;
    public static final String ACTION_HANGUP = "ai.nexa.personal.action.HANGUP";
    public static final String ACTION_MUTE = "ai.nexa.personal.action.MUTE";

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
        try {
            return handleStart(intent);
        } catch (Throwable e) {
            Log.e("NexaCrash", "voice onStartCommand failed", e);
            NexaCrashGuard.last = "voice service: " + e.getClass().getSimpleName();
            running = false;
            try { stopSelf(); } catch (Throwable ignored) {}
            return START_NOT_STICKY;
        }
    }

    private int handleStart(Intent intent) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopEverything();
            stopSelf();
            return START_NOT_STICKY;
        }
        // Same 5 second rule as NexaWakeService: claim the foreground slot before any work.
        if (!ensureForeground()) return START_NOT_STICKY;
        if (ACTION_HANGUP.equals(action)) {
            endSession();
            startListening(400);
            return START_STICKY;
        }
        if (ACTION_MUTE.equals(action)) {
            toggleMute();
            return START_STICKY;
        }
        startInForeground();
        running = true;
        stopped = false;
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

    private void createSessionChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        try {
            NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager == null) return;
            NotificationChannel channel = new NotificationChannel(
                SESSION_CHANNEL_ID, "NEXA live session", NotificationManager.IMPORTANCE_HIGH
            );
            channel.setDescription("Shows the active NEXA voice session with hang up and mute.");
            channel.setShowBadge(false);
            channel.setSound(null, null);
            manager.createNotificationChannel(channel);
        } catch (Exception ignored) {}
    }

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

    /**
     * The active session as a call: timer, Hang up in red, Mute in grey. CallStyle is what
     * Android keeps alive when the screen is off and other apps are in front, which is the
     * difference between "the bubble sometimes works" and a session that stays connected.
     */
    private Notification buildSessionNotification() {
        Intent open = new Intent(this, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent openIntent = PendingIntent.getActivity(this, 10, open, flags);

        Intent hang = new Intent(this, NexaVoiceService.class).setAction(ACTION_HANGUP);
        PendingIntent hangIntent = PendingIntent.getService(this, 11, hang, flags);
        Intent mute = new Intent(this, NexaVoiceService.class).setAction(ACTION_MUTE);
        PendingIntent muteIntent = PendingIntent.getService(this, 12, mute, flags);

        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            ? new Notification.Builder(this, SESSION_CHANNEL_ID)
            : new Notification.Builder(this);
        builder.setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_CALL)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setWhen(sessionStartedAt)
            .setUsesChronometer(true)
            .setShowWhen(true)
            .addAction(new Notification.Action.Builder(null, muted ? "Unmute" : "Mute", muteIntent).build())
            .addAction(new Notification.Action.Builder(null, "Hang up", hangIntent).build());

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Person me = new Person.Builder().setName("NEXA Assistant").setImportant(true).build();
            return new Notification.Builder(this, SESSION_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentIntent(openIntent)
                .setOngoing(true)
                .setWhen(sessionStartedAt)
                .setUsesChronometer(true)
                .setShowWhen(true)
                .setStyle(Notification.CallStyle.forOngoingCall(me, hangIntent))
                .addAction(new Notification.Action.Builder(null, muted ? "Unmute" : "Mute", muteIntent).build())
                .build();
        }
        return builder.setContentTitle("NEXA Assistant")
            .setContentText(muted ? "Muted" : "Listening")
            .build();
    }

    private void startSession() {
        if (sessionActive) return;
        sessionActive = true;
        sessionStartedAt = System.currentTimeMillis();
        createSessionChannel();
        try {
            NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager != null) manager.notify(SESSION_NOTIFICATION_ID, buildSessionNotification());
        } catch (Exception e) {
            Log.w(TAG, "session notification failed", e);
        }
        requestFocus();
        NexaBubble.setAccent(NexaBridge.themeAccent(this));
        NexaBubble.show(this, bubbleActions());
    }

    private void endSession() {
        sessionActive = false;
        muted = false;
        try {
            NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager != null) manager.cancel(SESSION_NOTIFICATION_ID);
        } catch (Exception ignored) {}
        abandonFocus();
        NexaBubble.hide(this);
    }

    private void toggleMute() {
        muted = !muted;
        if (muted) {
            try { if (recognizer != null) recognizer.cancel(); } catch (Exception ignored) {}
            listening = false;
        } else {
            startListening(250);
        }
        try {
            NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager != null && sessionActive) manager.notify(SESSION_NOTIFICATION_ID, buildSessionNotification());
        } catch (Exception ignored) {}
    }

    private NexaBubble.Actions bubbleActions() {
        return new NexaBubble.Actions() {
            @Override public void onMuteToggle() { toggleMute(); }
            @Override public boolean isMuted() { return muted; }
            @Override public void onStop() {
                endSession();
                stopEverything();
                stopSelf();
            }
            @Override public void onOpen() {
                try {
                    startActivity(NexaBubble.openApp(NexaVoiceService.this));
                } catch (Exception ignored) {}
            }
        };
    }

    private void requestFocus() {
        try {
            if (audioManager == null) audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (audioManager == null) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build())
                    .build();
                audioManager.requestAudioFocus(focusRequest);
            } else {
                audioManager.requestAudioFocus(null, AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);
            }
            audioManager.setMode(AudioManager.MODE_IN_COMMUNICATION);
        } catch (Exception e) {
            Log.w(TAG, "audio focus: " + e);
        }
    }

    private void abandonFocus() {
        try {
            if (audioManager == null) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusRequest != null) {
                audioManager.abandonAudioFocusRequest(focusRequest);
            } else {
                audioManager.abandonAudioFocus(null);
            }
            audioManager.setMode(AudioManager.MODE_NORMAL);
        } catch (Exception ignored) {}
    }

    private void startInForeground() {
        ensureForeground();
    }

    /** Claims the microphone foreground slot; retries without the type, then stops honestly. */
    private boolean ensureForeground() {
        if (foregroundUp) return true;
        Notification notification = buildNotification();
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
            foregroundUp = true;
            return true;
        } catch (Exception typed) {
            Log.w(TAG, "startForeground with microphone type failed, retrying without it", typed);
        }
        try {
            startForeground(NOTIFICATION_ID, notification);
            foregroundUp = true;
            return true;
        } catch (Exception plain) {
            Log.e(TAG, "startForeground failed, stopping instead of running blind", plain);
            running = false;
            stopped = true;
            stopSelf();
            return false;
        }
    }

    private void stopEverything() {
        endSession();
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
        NexaBubble.hide(this);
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
        startSession();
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
        NexaBubble.hide(this);
        Log.i(TAG, "command captured: " + command);
    }

    // RecognitionListener

    @Override public void onReadyForSpeech(Bundle params) {}
    @Override public void onBeginningOfSpeech() {}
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

    /** Live amplitude for the bubble bars, so they move with the voice instead of guessing. */
    @Override
    public void onRmsChanged(float rmsdB) {
        NexaBubble.setLevel(Math.max(0f, Math.min(1f, (rmsdB + 2f) / 12f)));
    }
}
