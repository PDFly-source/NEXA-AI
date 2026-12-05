package __PACKAGE__;

import android.os.Looper;
import android.util.Log;

/**
 * Keeps one bad background callback from turning into "NEXA AI has stopped".
 *
 * The wake service, the live socket, TTS and the overlay all run callbacks on threads the
 * WebView does not own. A single uncaught exception there kills the whole process, which is
 * what the owner sees as an app crash even though the UI itself was healthy. This guard logs
 * every uncaught exception with the {@code NexaCrash} tag, records it for diagnostics, and
 * contains background-thread failures so the service keeps running. Main-thread failures are
 * still handed to the platform handler: a broken UI must be visible, not silently frozen.
 */
public final class NexaCrashGuard {

    private static final String TAG = "NexaCrash";
    private static volatile boolean installed;
    /** Last contained failure, surfaced by the plugin's getDiagnostics. */
    public static volatile String last = "";

    private NexaCrashGuard() {}

    public static void install() {
        if (installed) return;
        installed = true;
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        try {
            Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
                @Override
                public void uncaughtException(Thread thread, Throwable error) {
                    boolean main = isMain(thread);
                    String where = thread == null ? "unknown" : thread.getName();
                    try {
                        last = where + ": " + (error == null ? "unknown" : error.getClass().getSimpleName()
                                + (error.getMessage() == null ? "" : " - " + error.getMessage()));
                        Log.e(TAG, "uncaught on " + where + (main ? " (main)" : " (background)"), error);
                    } catch (Throwable ignored) {
                        // Logging must never be the reason we crash.
                    }
                    if (main) {
                        if (previous != null) previous.uncaughtException(thread, error);
                        return;
                    }
                    // Background: contain it. The service and the page stay alive.
                }
            });
        } catch (Throwable e) {
            Log.w(TAG, "could not install the crash guard", e);
        }
    }

    private static boolean isMain(Thread thread) {
        try {
            return thread != null && thread == Looper.getMainLooper().getThread();
        } catch (Throwable e) {
            return false;
        }
    }

    /** Runs a callback so a failure inside it can never escape into the process. */
    public static void guard(String where, Runnable work) {
        if (work == null) return;
        try {
            work.run();
        } catch (Throwable e) {
            try {
                last = where + ": " + e.getClass().getSimpleName();
                Log.e(TAG, "contained failure in " + where, e);
            } catch (Throwable ignored) {}
        }
    }
}
