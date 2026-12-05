package __PACKAGE__;

import android.content.Context;
import android.util.Log;

import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;
import org.vosk.android.RecognitionListener;
import org.vosk.android.SpeechService;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * Offline "Hey NEXA" detection on the phone itself.
 *
 * Before this class the wake word ran on the WebView's SpeechRecognition, which needs a
 * network round trip and stops working in airplane mode. Here the audio never leaves the
 * device: Vosk decodes 16 kHz PCM from the microphone against a small model that the owner
 * downloads once (about 39 MB, SHA-256 pinned in the shell).
 *
 * Failure is always reported, never swallowed: if the model folder is missing, Vosk cannot
 * load it, or the microphone is busy, the shell falls back to the online recogniser and the
 * status method says why.
 */
public class NexaWakeWord implements RecognitionListener {

    private static final String TAG = "NexaWakeWord";
    // "nexa" is not in the small model's vocabulary, so a grammar of only "hey nexa" can
    // never match. These are the phonetic neighbours Vosk actually returns for it.
    private static final Pattern WAKE = Pattern.compile(
            "\\b(?:hey|hay|hi|ok|okay|a)[\\s,]+(?:nex+[a4u]?|nex+[uo]s|neck?s?|next|nexa)\\b",
            Pattern.CASE_INSENSITIVE);
    // Said on its own, the bare name is a wake word too; inside a sentence it is not.
    private static final Pattern BARE = Pattern.compile("^\\s*nex+a[\\s.!?]*$", Pattern.CASE_INSENSITIVE);
    // After a hit, ignore repeats while the assistant answers, otherwise it re-triggers on
    // its own speech coming back through the microphone.
    private static final long COOLDOWN_MS = 2500L;

    public interface Listener {
        void onWake(String phrase);
        void onEngineError(String message);
        void onEngineState(boolean running, String reason);
    }

    private static NexaWakeWord instance;
    private static Listener listener;

    private final Context context;
    private Model model;
    private SpeechService speech;
    private boolean running = false;
    private boolean paused = false;
    private long lastHit = 0L;
    private String lastError = "";
    private final ExecutorService loader = Executors.newSingleThreadExecutor();

    private NexaWakeWord(Context ctx) {
        this.context = ctx.getApplicationContext();
    }

    public static void setListener(Listener l) {
        listener = l;
    }

    public static synchronized boolean isRunning() {
        return instance != null && instance.running;
    }

    /** True only while the Vosk engine is actually open on the microphone. */
    public static synchronized boolean isListening() {
        return instance != null && instance.running && instance.speech != null;
    }

    public static synchronized String lastError() {
        return instance == null ? "" : instance.lastError;
    }

    public static synchronized File modelDir(Context ctx) {
        return NexaBridge.voskModelDir(ctx);
    }

    /** Starts listening. Returns immediately; the model loads on a worker thread. */
    public static synchronized void start(final Context ctx) {
        if (instance != null && instance.running) return;
        final NexaWakeWord engine = new NexaWakeWord(ctx);
        instance = engine;
        engine.loader.execute(new Runnable() {
            @Override public void run() {
                engine.boot();
            }
        });
    }

    /** Frees the microphone while NEXA speaks, without dropping the loaded model. */
    public static synchronized void pauseEngine() {
        if (instance != null) instance.pause();
    }

    /** Starts listening again after the reply finished. */
    public static synchronized void resumeEngine() {
        if (instance != null) instance.resume();
    }

    public static synchronized void stop() {
        if (instance == null) return;
        instance.shutdown();
        instance = null;
    }

    private void boot() {
        File dir = modelDir(context);
        if (dir == null) {
            fail("wake model not downloaded");
            return;
        }
        try {
            model = new Model(dir.getAbsolutePath());
            Recognizer recognizer = new Recognizer(model, 16000.0f);
            speech = new SpeechService(recognizer, 16000.0f);
            speech.startListening(this);
            running = true;
            lastError = "";
            state(true, "offline");
        } catch (Exception e) {
            fail(e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    private void pause() {
        paused = true;
        try {
            if (speech != null) speech.stop();
        } catch (Exception e) {
            Log.w(TAG, "pause: " + e);
        }
    }

    private void resume() {
        paused = false;
        if (!running || speech == null) return;
        try {
            speech.startListening(this);
        } catch (Exception e) {
            fail("could not restart the wake engine");
        }
    }

    private void shutdown() {
        running = false;
        try {
            if (speech != null) { speech.stop(); speech.shutdown(); }
        } catch (Exception e) {
            Log.w(TAG, "shutdown: " + e);
        }
        speech = null;
        try {
            if (model != null) model.close();
        } catch (Exception e) {
            Log.w(TAG, "model close: " + e);
        }
        model = null;
        state(false, "stopped");
    }

    private void fail(String message) {
        running = false;
        lastError = message == null ? "wake engine failed" : message;
        Log.w(TAG, "wake engine: " + lastError);
        if (listener != null) listener.onEngineError(lastError);
        state(false, lastError);
    }

    private void state(boolean isRunning, String reason) {
        if (listener != null) listener.onEngineState(isRunning, reason);
    }

    private void hit(String phrase) {
        long now = System.currentTimeMillis();
        if (now - lastHit < COOLDOWN_MS) return;
        lastHit = now;
        if (listener != null) listener.onWake(phrase == null || phrase.isEmpty() ? "hey nexa" : phrase);
    }

    private void inspect(String json, String key) {
        if (json == null) return;
        try {
            JSONObject obj = new JSONObject(json);
            String text = obj.optString(key, "");
            if (text.isEmpty()) return;
            if (WAKE.matcher(text).find()) { hit("hey nexa"); return; }
            if (BARE.matcher(text.trim()).find()) hit("nexa");
        } catch (Exception e) {
            Log.w(TAG, "inspect: " + e);
        }
    }

    // ---- RecognitionListener ----

    @Override public void onPartialResult(String hypothesis) {
        if (paused) return;
        inspect(hypothesis, "partial");
    }

    @Override public void onResult(String hypothesis) {
        if (paused) return;
        inspect(hypothesis, "text");
    }

    @Override public void onFinalResult(String hypothesis) {
        if (!paused) inspect(hypothesis, "text");
        // Vosk ends the utterance after a pause; restart so listening never silently stops.
        if (running && !paused && speech != null) {
            try {
                speech.startListening(this);
            } catch (Exception e) {
                fail("could not restart the wake engine");
            }
        }
    }

    @Override public void onError(Exception e) {
        fail(e == null ? "wake engine error" : String.valueOf(e.getMessage()));
    }

    @Override public void onTimeout() {
        if (running && speech != null) {
            try {
                speech.startListening(this);
            } catch (Exception e) {
                fail("could not restart the wake engine");
            }
        }
    }
}
