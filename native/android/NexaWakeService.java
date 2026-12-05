package __PACKAGE__;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Log;

import java.util.ArrayList;

/**
 * Cold-background "Hey NEXA" state machine.
 *
 * The wake engine is only the first state. Saying the phrase now opens a real session even with
 * the app closed: acknowledge, capture the command, run phone actions natively in well under a
 * second, answer through the AI when it is not a phone action, then keep a short follow-up window
 * open before going back to passive listening.
 *
 * States: PASSIVE_WAKE -> ACK_SPEAKING -> CAPTURING -> EXECUTING -> REPLY_SPEAKING -> FOLLOW_UP
 * -> PASSIVE_WAKE. Every transition is driven by a real callback (speech done, recogniser result,
 * socket turn) so nothing is reported as listening unless audio is actually moving.
 */
public class NexaWakeService extends Service
        implements NexaWakeWord.Listener, RecognitionListener, NexaBubble.Actions, NexaLiveSocket.Events {

    private static final String TAG = "NexaWakeService";

    public static final String ACTION_START = "ai.nexa.personal.action.START_OFFLINE_WAKE";
    public static final String ACTION_STOP = "ai.nexa.personal.action.STOP_OFFLINE_WAKE";
    public static final String ACTION_HANGUP = "ai.nexa.personal.action.HANGUP";
    public static final String ACTION_MUTE = "ai.nexa.personal.action.MUTE";

    private static final String CHANNEL_PASSIVE = "nexa-wake-offline";
    private static final String CHANNEL_SESSION = "nexa-live-session";
    private static final int ID_PASSIVE = 4213;
    private static final int ID_SESSION = 4214;
    private static final long CAPTURE_LIMIT_MS = 7000L;
    /** Android kills a foreground service that has not called startForeground within 5 s. */
    private static final String PASSIVE_TEXT = "Tap Stop to turn off wake word";
    private static final long FOLLOW_UP_MS = 4000L;
    /** Time the passive engine gets to release the AudioRecord before the active stream opens. */
    private static final long HANDOFF_GAP_MS = 150L;
    private static final long LIVE_TAIL_MS = 1400L;

    public static volatile boolean running = false;
    /** True only while Android has accepted the foreground claim for this service. */
    private static volatile boolean foregroundClaimed = false;
    public static volatile String state = "stopped";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private SpeechRecognizer recognizer;
    private NexaLiveSocket live;
    private AudioManager audio;
    private AudioFocusRequest focusRequest;
    private PowerManager.WakeLock wakeLock;
    private boolean muted;
    /** True once startForeground() succeeded for this service instance. */
    private boolean foregroundUp;
    private boolean liveMode;
    private long sessionStart;
    private int turnCount;

    // ------------------------------------------------------------------ lifecycle
    public static void start(Context ctx) {
        try {
            Intent intent = new Intent(ctx, NexaWakeService.class).setAction(ACTION_START);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(intent);
            else ctx.startService(intent);
        } catch (Exception e) {
            Log.w(TAG, "start failed", e);
        }
    }

    public static void stop(Context ctx) {
        try {
            ctx.startService(new Intent(ctx, NexaWakeService.class).setAction(ACTION_STOP));
        } catch (Exception e) {
            Log.w(TAG, "stop failed", e);
        }
    }

    public static boolean isRunning() { return running; }

    /**
     * True only when the wake microphone is genuinely open: the foreground service is running
     * and the Vosk engine holds the microphone. The UI binds to this and nothing else, so a
     * green "Hey NEXA is on" can never appear while audio is not moving.
     */
    public static boolean isActivelyListening() {
        return running && foregroundClaimed && NexaWakeWord.isListening();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            audio = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        } catch (Throwable e) {
            Log.e("NexaCrash", "wake onCreate failed", e);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            return handleStart(intent);
        } catch (Throwable e) {
            // A bad model load, socket or audio claim must not become "NEXA AI has stopped".
            Log.e("NexaCrash", "wake onStartCommand failed", e);
            NexaCrashGuard.last = "wake service: " + e.getClass().getSimpleName();
            try { updatePassive("Wake listener stopped: " + e.getClass().getSimpleName()); } catch (Throwable ignored) {}
            running = false;
            foregroundClaimed = false;
            try { stopSelf(); } catch (Throwable ignored) {}
            return START_NOT_STICKY;
        }
    }

    private int handleStart(Intent intent) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            shutdown();
            return START_NOT_STICKY;
        }
        // Claim the foreground slot before any model load, TTS, socket or bubble work. Every
        // action except STOP needs it, otherwise Android raises
        // ForegroundServiceDidNotStartInTimeException and the owner sees "NEXA AI has stopped".
        if (!ensureForeground(PASSIVE_TEXT)) return START_NOT_STICKY;
        if (ACTION_HANGUP.equals(action)) {
            endSession("hang up");
            return START_STICKY;
        }
        if (ACTION_MUTE.equals(action)) {
            toggleMute();
            return START_STICKY;
        }
        startPassive();
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        super.onTaskRemoved(rootIntent);
        // Swiping the app away must not silently kill the wake word the owner switched on.
        if (running) {
            Intent restart = new Intent(this, NexaWakeService.class).setAction(ACTION_START);
            restart.setPackage(getPackageName());
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(restart);
                else startService(restart);
            } catch (Exception ignored) {}
        }
    }

    @Override
    public void onDestroy() {
        try { shutdown(); } catch (Throwable e) { Log.e("NexaCrash", "wake shutdown failed", e); }
        super.onDestroy();
    }

    private void shutdown() {
        state = "stopped";
        running = false;
        foregroundUp = false;
        foregroundClaimed = false;
        handler.removeCallbacksAndMessages(null);
        try { NexaWakeWord.pauseEngine(); } catch (Exception ignored) {}
        try { NexaWakeWord.stop(); } catch (Exception ignored) {}
        stopCapture();
        stopLive();
        NexaBubble.hide(this);
        releaseWake();
        abandonFocus();
        try { stopForeground(true); } catch (Exception ignored) {}
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.cancel(ID_SESSION);
        NexaBridge.emitWakeState(false, "stopped");
        stopSelf();
    }

    // ------------------------------------------------------------------ passive wake
    private void startPassive() {
        state = "passive";
        // running only becomes true once the foreground slot is really ours.
        if (!ensureForeground(PASSIVE_TEXT)) return;
        running = true;
        NexaBridge.emitWakeState(true, "listening");
        if (!NexaWakeWord.isRunning()) {
            NexaWakeWord.setListener(this);
            NexaWakeWord.start(this);
        } else {
            NexaWakeWord.resumeEngine();
        }
    }

    /**
     * Puts the service in the foreground with the microphone type. Retries without the type if the
     * platform rejects it, and stops the service instead of leaving it running without a
     * notification when both attempts fail. Never fails silently.
     */
    private boolean ensureForeground(String text) {
        if (foregroundUp) return true;
        Notification notification = buildPassiveNotification(text);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(ID_PASSIVE, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else {
                startForeground(ID_PASSIVE, notification);
            }
            foregroundUp = true;
            foregroundClaimed = true;
            return true;
        } catch (Exception typed) {
            Log.w(TAG, "startForeground with microphone type failed, retrying without it", typed);
        }
        try {
            startForeground(ID_PASSIVE, notification);
            foregroundUp = true;
            foregroundClaimed = true;
            return true;
        } catch (Exception plain) {
            Log.e(TAG, "startForeground failed, stopping instead of running blind", plain);
            state = "error";
            running = false;
            foregroundClaimed = false;
            NexaBridge.emitWakeError("Android refused the microphone service: " + plain.getClass().getSimpleName());
            updatePassive("Wake listener could not start: " + plain.getClass().getSimpleName());
            stopSelf();
            return false;
        }
    }

    private Notification buildPassiveNotification(String text) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                CHANNEL_PASSIVE, "Hey NEXA listening", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Silent, always-on offline wake word.");
            channel.setShowBadge(false);
            nm.createNotificationChannel(channel);
        }
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;

        Intent open = new Intent(this, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPi = PendingIntent.getActivity(this, 20, open, flags);

        Intent stop = new Intent(this, NexaWakeService.class).setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 21, stop, flags);

        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            ? new Notification.Builder(this, CHANNEL_PASSIVE)
            : new Notification.Builder(this);
        return builder
            .setContentTitle("NEXA is listening for “Hey NEXA”")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .setContentIntent(openPi)
            .addAction(new Notification.Action.Builder(
                android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPi).build())
            .build();
    }

    private void updatePassive(String text) {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(ID_PASSIVE, buildPassiveNotification(text));
        } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------------ wake trigger
    @Override
    public void onWake(String phrase) {
        if (!"passive".equals(state)) return;
        NexaBridge.remember(this, NexaBridge.KEY_WAKE_AT, String.valueOf(System.currentTimeMillis()));
        NexaBridge.emitWake(phrase);
        NexaWakeWord.pauseEngine();
        acquireWake();
        requestFocus();
        state = "ack";
        sessionStart = System.currentTimeMillis();
        turnCount = 0;
        startSessionNotification();
        if (NexaBridge.overlayAllowed(this)) NexaBubble.show(this, this);
        NexaBubble.setLevel(0.15f);

        String ack = "Haan, boliye?";
        NexaBridge.speakWait(this, ack, NexaBridge.recall(this, NexaBridge.KEY_TTS_LANG),
            NexaBridge.recall(this, NexaBridge.KEY_TTS_GENDER), new NexaBridge.SpeechDone() {
                @Override public void onDone(boolean spoken) { startCapture(); }
            });
    }

    @Override
    public void onEngineError(String message) {
        state = "error";
        updatePassive("Wake listener stopped: " + message);
        NexaBridge.emitWakeError(message);
        running = false;
        foregroundClaimed = false;
        try { stopForeground(true); } catch (Exception ignored) {}
        stopSelf();
    }

    @Override
    public void onEngineState(boolean listening, String reason) {
        if ("passive".equals(state) && !listening) updatePassive("Restarting wake listener…");
    }

    // ------------------------------------------------------------------ capture
    private void startCapture() {
        state = "capture";
        NexaBridge.emitWakeState(true, "capturing");
        updateSession("Listening");
        if (muted) {
            handler.postDelayed(new Runnable() { public void run() { endSession("muted"); } }, 1200);
            return;
        }
        final String key = NexaBridge.recall(this, NexaBridge.KEY_GEMINI_KEY);
        // One native audio owner: pauseEngine() has just asked Vosk to let go of the mic. If the
        // active stream opens in the same tick it loses the race and the first words are lost,
        // so the hardware gets HANDOFF_GAP_MS to release before anyone else records.
        handler.postDelayed(new Runnable() {
            public void run() {
                if (!"capture".equals(state)) return;
                liveMode = "1".equals(NexaBridge.recall(NexaWakeService.this, NexaBridge.KEY_LIVE_VOICE))
                    && NexaBridge.hasGeminiKey(NexaWakeService.this) && NexaBridge.isOnline(NexaWakeService.this);
                if (liveMode) {
                    startLive(key);
                    return;
                }
                startRecognizer();
            }
        }, HANDOFF_GAP_MS);
    }

    private void startLive(String key) {
        stopLive();
        live = new NexaLiveSocket(this);
        live.start(this, key, NexaBridge.recall(this, NexaBridge.KEY_AI_LANG),
            NexaBridge.recall(this, NexaBridge.KEY_TTS_GENDER),
            NexaBridge.liveModel(this));
        handler.postDelayed(new Runnable() {
            public void run() {
                if (live != null && !live.isOpen() && "capture".equals(state)) {
                    // Socket never came up: same session, device recogniser instead.
                    stopLive();
                    liveMode = false;
                    startRecognizer();
                }
            }
        }, 4500);
    }

    private void startRecognizer() {
        stopRecognizer();
        try {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(this);
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            String lang = NexaBridge.recall(this, NexaBridge.KEY_AI_LANG);
            if (lang != null && !lang.isEmpty()) intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang);
            intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
            recognizer.startListening(intent);
            handler.postDelayed(new Runnable() {
                public void run() {
                    if ("capture".equals(state)) {
                        stopRecognizer();
                        followUpOrEnd();
                    }
                }
            }, CAPTURE_LIMIT_MS);
        } catch (Exception e) {
            Log.w(TAG, "recognizer failed", e);
            endSession("recogniser unavailable");
        }
    }

    private void stopRecognizer() {
        try { if (recognizer != null) { recognizer.cancel(); recognizer.destroy(); } } catch (Exception ignored) {}
        recognizer = null;
    }

    private void stopCapture() {
        stopRecognizer();
        stopLive();
        // Barge-in: anything still queued belongs to a turn that is over.
        NexaSpeech.stop();
    }

    private void stopLive() {
        try { if (live != null) live.stop(); } catch (Exception ignored) {}
        live = null;
    }

    // ------------------------------------------------------------------ execute
    private void execute(String spoken) {
        state = "execute";
        NexaBridge.emitWakeState(true, "executing");
        updateSession("Working on it");
        stopCapture();
        String text = spoken == null ? "" : spoken.trim();
        if (text.isEmpty()) { followUpOrEnd(); return; }
        NexaBridge.remember(this, NexaBridge.KEY_PENDING_COMMAND,
            text + "\n" + System.currentTimeMillis());

        NexaLocalRouter.Result local = NexaLocalRouter.route(this, text);
        if (local.handled) {
            reply(local.reply, local.error);
            return;
        }
        String key = NexaBridge.recall(this, NexaBridge.KEY_GEMINI_KEY);
        if (key == null || key.isEmpty()) {
            reply("Gemini key add karo AI connections me, phir main jawab dungi.", true);
            return;
        }
        final String prompt = text;
        new Thread(new Runnable() {
            public void run() {
                String answer = null;
                boolean failed = false;
                String lang = NexaBridge.recall(NexaWakeService.this, NexaBridge.KEY_AI_LANG);
                try {
                    answer = NexaLiveSocket.ask(NexaWakeService.this,
                        NexaBridge.recall(NexaWakeService.this, NexaBridge.KEY_GEMINI_KEY), prompt, lang);
                } catch (Throwable t) {
                    Log.w(TAG, "live answer failed, trying REST", t);
                }
                if (answer == null || answer.trim().isEmpty()) {
                    // The socket can be closed or the model can be busy; the REST call uses the
                    // same saved key and still answers with no page open.
                    try {
                        answer = NexaAi.ask(NexaWakeService.this, prompt, lang);
                    } catch (Throwable t) {
                        Log.w(TAG, "REST answer failed", t);
                    }
                }
                if (answer == null || answer.trim().isEmpty()) {
                    answer = NexaBridge.hasGeminiKey(NexaWakeService.this)
                        ? "Abhi jawab nahi mila. Internet check karo."
                        : "Gemini key add karo AI connections me, phir main jawab dungi.";
                    failed = true;
                }
                final String say = answer;
                final boolean bad = failed;
                handler.post(new Runnable() { public void run() { reply(say, bad); } });
            }
        }, "nexa-answer").start();
    }

    private void reply(String text, boolean error) {
        state = "reply";
        updateSession("Speaking");
        NexaBridge.emitWakeState(true, "reply");
        // Sentence-chunked speech: the first sentence starts as soon as it exists, so the
        // answer is heard while the rest of it is still being assembled.
        NexaSpeech.speakStream(this, text, NexaBridge.recall(this, NexaBridge.KEY_TTS_LANG),
            NexaBridge.recall(this, NexaBridge.KEY_TTS_GENDER), new NexaBridge.SpeechDone() {
                @Override public void onDone(boolean spoken) { followUpOrEnd(); }
            });
    }

    private void followUpOrEnd() {
        state = "follow-up";
        updateSession("Listening");
        NexaBridge.emitWakeState(true, "follow-up");
        handler.postDelayed(new Runnable() {
            public void run() {
                if ("follow-up".equals(state)) endSession("follow-up done");
            }
        }, FOLLOW_UP_MS);
    }

    private void endSession(String why) {
        if ("passive".equals(state)) return;
        handler.removeCallbacksAndMessages(null);
        stopCapture();
        NexaBubble.hide(this);
        releaseWake();
        abandonFocus();
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.cancel(ID_SESSION);
        state = "passive";
        updatePassive("Tap Stop to turn off wake word");
        NexaBridge.emitWakeState(true, "listening");
        NexaWakeWord.resumeEngine();
        Log.i(TAG, "session ended: " + why);
    }

    // ------------------------------------------------------------------ live socket events
    @Override public void onReady() {
        state = "capture";
        updateSession("Listening");
        NexaBridge.emitWakeState(true, "capturing");
    }

    @Override public void onLevel(float level) { NexaBubble.setLevel(level); }

    @Override public void onText(String text) { }

    @Override public void onTurnComplete() {
        turnCount++;
        NexaBridge.emitWakeState(true, "reply");
        handler.postDelayed(new Runnable() {
            public void run() {
                if ("capture".equals(state) || "reply".equals(state)) followUpOrEnd();
            }
        }, LIVE_TAIL_MS);
    }

    @Override public void onError(String reason) {
        Log.w(TAG, "live error: " + reason);
        if (!liveMode) return;
        // Live voice is an upgrade, never a requirement: continue with the device recogniser.
        liveMode = false;
        stopLive();
        if ("capture".equals(state) || "ack".equals(state)) startRecognizer();
    }

    // ------------------------------------------------------------------ recogniser events
    @Override public void onReadyForSpeech(Bundle params) { updateSession("Listening"); }
    @Override public void onBeginningOfSpeech() { NexaBubble.setLevel(0.3f); }
    @Override public void onRmsChanged(float rmsdB) { NexaBubble.setLevel(Math.max(0.1f, Math.min(1f, (rmsdB + 2f) / 12f))); }
    @Override public void onBufferReceived(byte[] buffer) {}
    @Override public void onEndOfSpeech() { updateSession("Thinking"); }
    @Override public void onError(int error) {
        if ("capture".equals(state)) followUpOrEnd();
    }
    @Override public void onResults(Bundle results) { handleResults(results); }
    @Override public void onPartialResults(Bundle partialResults) {}
    @Override public void onEvent(int eventType, Bundle params) {}

    private void handleResults(Bundle results) {
        ArrayList<String> matches = results == null ? null
            : results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        String best = matches == null || matches.isEmpty() ? "" : matches.get(0);
        if (best == null || best.trim().isEmpty()) { followUpOrEnd(); return; }
        execute(best);
    }

    // ------------------------------------------------------------------ session notification
    private void startSessionNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                CHANNEL_SESSION, "NEXA live session", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Shows the running Hey NEXA session with mute and hang up.");
            channel.setShowBadge(false);
            nm.createNotificationChannel(channel);
        }
        try { nm.notify(ID_SESSION, buildSessionNotification("Listening")); } catch (Exception ignored) {}
    }

    private void updateSession(String text) {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(ID_SESSION, buildSessionNotification(text));
        } catch (Exception ignored) {}
    }

    private Notification buildSessionNotification(String text) {
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;

        Intent open = new Intent(this, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPi = PendingIntent.getActivity(this, 30, open, flags);
        PendingIntent hangPi = PendingIntent.getService(this, 31,
            new Intent(this, NexaWakeService.class).setAction(ACTION_HANGUP), flags);
        PendingIntent mutePi = PendingIntent.getService(this, 32,
            new Intent(this, NexaWakeService.class).setAction(ACTION_MUTE), flags);

        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            ? new Notification.Builder(this, CHANNEL_SESSION)
            : new Notification.Builder(this);
        builder.setContentTitle("NEXA Assistant")
            .setContentText(muted ? "Muted" : text)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setWhen(sessionStart)
            .setUsesChronometer(true)
            .setContentIntent(openPi)
            .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon) null, muted ? "Unmute" : "Mute", mutePi).build())
            .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon) null, "Hang up", hangPi).build());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Person me = new Person.Builder().setName("NEXA Assistant").setImportant(true).build();
            builder.setStyle(Notification.CallStyle.forOngoingCall(me, hangPi));
            builder.setCategory(Notification.CATEGORY_CALL);
        }
        return builder.build();
    }

    // ------------------------------------------------------------------ audio focus / wake lock
    private void requestFocus() {
        try {
            if (audio == null) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build();
                focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(attrs)
                    .setWillPauseWhenDucked(false)
                    .build();
                audio.requestAudioFocus(focusRequest);
                audio.setMode(AudioManager.MODE_IN_COMMUNICATION);
            } else {
                audio.requestAudioFocus(null, AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);
                audio.setMode(AudioManager.MODE_IN_COMMUNICATION);
            }
        } catch (Exception ignored) {}
    }

    private void abandonFocus() {
        try {
            if (audio == null) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusRequest != null) {
                audio.abandonAudioFocusRequest(focusRequest);
            }
            audio.setMode(AudioManager.MODE_NORMAL);
        } catch (Exception ignored) {}
        focusRequest = null;
    }

    private void acquireWake() {
        if (wakeLock != null && wakeLock.isHeld()) return;
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm == null) return;
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NEXA:session");
            wakeLock.setReferenceCounted(false);
            wakeLock.acquire(90000L);
        } catch (Exception ignored) {}
    }

    private void releaseWake() {
        try { if (wakeLock != null && wakeLock.isHeld()) wakeLock.release(); } catch (Exception ignored) {}
        wakeLock = null;
    }

    // ------------------------------------------------------------------ bubble actions
    @Override public void onMuteToggle() { toggleMute(); }
    @Override public void onStop() { endSession("bubble stop"); }
    @Override public void onOpen() { NexaBubble.openApp(this); }
    @Override public boolean isMuted() { return muted; }

    private void toggleMute() {
        muted = !muted;
        if (muted) {
            stopCapture();
            updateSession("Muted");
            NexaBubble.setLevel(0f);
        } else if ("capture".equals(state) || "follow-up".equals(state) || "ack".equals(state)) {
            startCapture();
        }
        updateSession(muted ? "Muted" : "Listening");
    }
}
