package __PACKAGE__;

import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;

import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        // First line of the process we own: one bad background callback must never become
        // "NEXA AI has stopped" on the owner's phone.
        NexaCrashGuard.install();
        registerPlugin(NexaNativePlugin.class);
        super.onCreate(savedInstanceState);
        keepHeaderBelowSystemBars();
    }

    /**
     * Android 15 draws app content edge to edge, so the NEXA header was sliding under the
     * clock, network speed and battery icons. The header must always start below the system
     * bars, so the web view is inset by the real status/navigation bar and keyboard heights.
     * On older releases the window already insets its content, the listener then reports zero
     * and nothing changes.
     */
    private void keepHeaderBelowSystemBars() {
        try {
            final View content = findViewById(android.R.id.content);
            if (content == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return;
            content.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override
                public WindowInsets onApplyWindowInsets(View view, WindowInsets insets) {
                    try {
                        android.graphics.Insets bars = insets.getInsets(
                            WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                        android.graphics.Insets ime = insets.getInsets(WindowInsets.Type.ime());
                        int bottom = Math.max(bars.bottom, ime.bottom);
                        if (view.getPaddingTop() != bars.top || view.getPaddingBottom() != bottom
                            || view.getPaddingLeft() != bars.left || view.getPaddingRight() != bars.right) {
                            view.setPadding(bars.left, bars.top, bars.right, bottom);
                        }
                    } catch (Exception ignored) {}
                    return WindowInsets.CONSUMED;
                }
            });
            content.requestApplyInsets();
        } catch (Exception ignored) {}
    }

    /**
     * Rox behaviour: leaving NEXA in the middle of a listening session hands the session to
     * the floating bubble, so Mute / Stop / Open NEXA stay one tap away without reopening the
     * app. Nothing appears unless a session is live, the bubble switch is on and overlay is
     * really allowed.
     */
    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        showBubbleForActiveSession();
    }

    /**
     * BridgeActivity.onResume() is final, so the bubble is dismissed on window focus: coming
     * back to NEXA means the in-app orb is the control surface again.
     */
    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus) return;
        try { NexaBubble.hide(this); } catch (Exception ignored) {}
    }

    private void showBubbleForActiveSession() {
        try {
            if (!NexaBridge.sessionActive(this)) return;
            if (!NexaBridge.bubbleEnabled(this)) return;
            if (!NexaBridge.overlayAllowed(this)) return;
            NexaBubble.setAccent(NexaBridge.themeAccent(this));
            NexaBubble.show(this, new NexaBubble.Actions() {
                @Override public void onMuteToggle() {
                    boolean muted = !NexaBridge.sessionMuted();
                    NexaBridge.setSessionMuted(muted);
                    bubbleAction(muted ? "mute" : "unmute");
                }
                @Override public boolean isMuted() { return NexaBridge.sessionMuted(); }
                @Override public void onStop() {
                    bubbleAction("stop");
                    NexaBridge.setSessionActive(MainActivity.this, false);
                    NexaBubble.hide(MainActivity.this);
                }
                @Override public void onOpen() {
                    NexaBubble.hide(MainActivity.this);
                    startActivity(NexaBubble.openApp(MainActivity.this));
                }
            });
        } catch (Exception ignored) {}
    }

    /** Runs the bubble choice inside the shell, which owns the live session. */
    private void bubbleAction(String action) {
        try {
            if (getBridge() != null && getBridge().getWebView() != null) {
                getBridge().getWebView().evaluateJavascript(
                    "window.NexaBubbleAction&&window.NexaBubbleAction('" + action + "')", null);
            }
        } catch (Exception ignored) {}
    }
}
