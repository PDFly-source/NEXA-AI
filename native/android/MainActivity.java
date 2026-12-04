package __PACKAGE__;

import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;

import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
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
}
