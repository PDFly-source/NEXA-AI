package __PACKAGE__;

import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The floating NEXA bubble: a dark disc with the live orb colour on its ring and five bars
 * that move with the microphone, a drag that snaps to the nearest edge, and a tap that opens
 * the Mute / Stop / Open NEXA card beside it.
 *
 * It is a plain overlay view on purpose: no Activity, no Compose, no third-party view, so it
 * keeps working while another app is in front.
 */
public final class NexaBubble {

    public interface Actions {
        void onMuteToggle();
        boolean isMuted();
        void onStop();
        void onOpen();
    }

    private static final int SIZE_DP = 56;
    private static final long MENU_TIMEOUT_MS = 6000L;

    private static WindowManager windowManager;
    private static BubbleView bubble;
    private static LinearLayout menu;
    private static Actions actions;
    private static final Handler handler = new Handler(Looper.getMainLooper());
    private static volatile float level = 0f;
    private static volatile int accent = 0xFFA855F7;
    private static volatile int lastX = 0;
    private static volatile int lastY = 0;

    private NexaBubble() {}

    public static boolean isShown() {
        return bubble != null;
    }

    /** Live microphone/TTS amplitude, 0..1, so the bars move with the voice. */
    public static void setLevel(float value) {
        level = Math.max(0f, Math.min(1f, value));
        BubbleView view = bubble;
        if (view != null) view.invalidate();
    }

    /** Keeps the bubble ring on the orb colour the shell is using right now. */
    public static void setAccent(int color) {
        accent = color;
        BubbleView view = bubble;
        if (view != null) view.invalidate();
    }

    public static void show(Context ctx, Actions a) {
        actions = a;
        if (bubble != null) return;
        try {
            windowManager = (WindowManager) ctx.getApplicationContext().getSystemService(Context.WINDOW_SERVICE);
            if (windowManager == null) return;
            final Context app = ctx.getApplicationContext();
            BubbleView view = new BubbleView(app);
            int size = dp(app, SIZE_DP);
            int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
            final WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                size, size, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            );
            params.gravity = Gravity.TOP | Gravity.START;
            params.x = Math.max(0, screenWidth(app) - size - dp(app, 8));
            params.y = (int) (screenHeight(app) * 0.62f);
            lastX = params.x;
            lastY = params.y;

            view.setOnTouchListener(new View.OnTouchListener() {
                private int startX, startY, touchX, touchY;
                private boolean moved;

                @Override public boolean onTouch(View v, MotionEvent e) {
                    switch (e.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            startX = params.x; startY = params.y;
                            touchX = (int) e.getRawX(); touchY = (int) e.getRawY();
                            moved = false;
                            return true;
                        case MotionEvent.ACTION_MOVE:
                            int dx = (int) e.getRawX() - touchX;
                            int dy = (int) e.getRawY() - touchY;
                            if (Math.abs(dx) > dp(app, 4) || Math.abs(dy) > dp(app, 4)) moved = true;
                            params.x = startX + dx;
                            params.y = startY + dy;
                            lastX = params.x;
                            lastY = params.y;
                            try { windowManager.updateViewLayout(v, params); } catch (Exception ignored) {}
                            return true;
                        case MotionEvent.ACTION_UP:
                            if (moved) {
                                // Snap to whichever edge is closer, keeping it fully on screen.
                                int size = dp(app, SIZE_DP);
                                int width = screenWidth(app);
                                params.x = params.x + size / 2 < width / 2 ? 0 : Math.max(0, width - size);
                                params.y = Math.max(0, Math.min(params.y, screenHeight(app) - size - dp(app, 48)));
                                lastX = params.x;
                                lastY = params.y;
                                try { windowManager.updateViewLayout(v, params); } catch (Exception ignored) {}
                            } else {
                                toggleMenu(app);
                            }
                            return true;
                    }
                    return false;
                }
            });

            windowManager.addView(view, params);
            bubble = view;
        } catch (Exception e) {
            bubble = null;
        }
    }

    public static void hide(Context ctx) {
        hideMenu();
        BubbleView view = bubble;
        bubble = null;
        if (view != null && windowManager != null) {
            try { windowManager.removeView(view); } catch (Exception ignored) {}
        }
    }

    // ------------------------------------------------------------------ quick menu

    private static void toggleMenu(Context app) {
        if (menu != null) { hideMenu(); return; }
        Actions a = actions;
        if (a == null || windowManager == null || bubble == null) return;
        try {
            LinearLayout card = new LinearLayout(app);
            card.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xF0121218);
            bg.setCornerRadius(dp(app, 18));
            bg.setStroke(dp(app, 1), 0x33FFFFFF);
            card.setBackground(bg);
            int pad = dp(app, 6);
            card.setPadding(pad, pad, pad, pad);

            card.addView(item(app, a.isMuted() ? "Unmute" : "Mute", 0xFFF3F3F8, new Runnable() {
                @Override public void run() {
                    Actions act = actions;
                    if (act != null) act.onMuteToggle();
                    hideMenu();
                    if (act != null) showMenuAgain(app);
                }
            }));
            card.addView(item(app, "Stop", 0xFFFF6B6B, new Runnable() {
                @Override public void run() {
                    Actions act = actions;
                    hideMenu();
                    if (act != null) act.onStop();
                }
            }));
            card.addView(item(app, "Open NEXA", accent, new Runnable() {
                @Override public void run() {
                    Actions act = actions;
                    hideMenu();
                    if (act != null) act.onOpen();
                }
            }));

            int width = dp(app, 148);
            int height = WindowManager.LayoutParams.WRAP_CONTENT;
            int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                width, height, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            );
            lp.gravity = Gravity.TOP | Gravity.START;
            int size = dp(app, SIZE_DP);
            int screenW = screenWidth(app);
            // Beside the bubble, on whichever side has room.
            boolean leftSide = lastX + size / 2 < screenW / 2;
            lp.x = leftSide
                ? Math.min(screenW - width - dp(app, 8), lastX + size + dp(app, 8))
                : Math.max(dp(app, 8), lastX - width - dp(app, 8));
            lp.y = Math.max(dp(app, 8), Math.min(lastY, screenHeight(app) - dp(app, 180)));

            windowManager.addView(card, lp);
            menu = card;
            handler.removeCallbacksAndMessages(null);
            handler.postDelayed(new Runnable() {
                @Override public void run() { hideMenu(); }
            }, MENU_TIMEOUT_MS);
        } catch (Exception ignored) {}
    }

    private static void showMenuAgain(Context app) {
        handler.postDelayed(new Runnable() {
            @Override public void run() { toggleMenu(app); }
        }, 120L);
    }

    private static void hideMenu() {
        LinearLayout card = menu;
        menu = null;
        handler.removeCallbacksAndMessages(null);
        if (card != null && windowManager != null) {
            try { windowManager.removeView(card); } catch (Exception ignored) {}
        }
    }

    private static TextView item(Context ctx, String label, int color, final Runnable run) {
        TextView row = new TextView(ctx);
        row.setText(label);
        row.setTextColor(color);
        row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        row.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        int padH = dp(ctx, 14), padV = dp(ctx, 12);
        row.setPadding(padH, padV, padH, padV);
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { run.run(); }
        });
        return row;
    }

    // ------------------------------------------------------------------ helpers

    private static int screenWidth(Context ctx) {
        WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
        if (wm == null) return 1080;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return wm.getCurrentWindowMetrics().getBounds().width();
        }
        return ctx.getResources().getDisplayMetrics().widthPixels;
    }

    private static int screenHeight(Context ctx) {
        WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
        if (wm == null) return 1920;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return wm.getCurrentWindowMetrics().getBounds().height();
        }
        return ctx.getResources().getDisplayMetrics().heightPixels;
    }

    private static int dp(Context ctx, int value) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics());
    }

    /** The disc itself: dark fill, theme ring, five bars that follow the voice. */
    private static final class BubbleView extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bounds = new RectF();

        BubbleView(Context ctx) {
            super(ctx);
            fill.setColor(0xF00B0B12);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(dp(getContext(), 2));
            bar.setStyle(Paint.Style.FILL);
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f;
            float r = Math.min(w, h) / 2f - dp(getContext(), 2);
            bounds.set(cx - r, cy - r, cx + r, cy + r);

            canvas.drawCircle(cx, cy, r, fill);
            ring.setColor(accent);
            ring.setShadowLayer(dp(getContext(), 6), 0, 0, accent);
            canvas.drawCircle(cx, cy, r, ring);
            ring.clearShadowLayer();

            int bars = 5;
            float barW = Math.max(1f, dp(getContext(), 2) * 1.2f);
            float gap = dp(getContext(), 3);
            float total = bars * barW + (bars - 1) * gap;
            float startX = cx - total / 2f + barW / 2f;
            float maxH = r * 0.92f;
            long now = System.currentTimeMillis();
            bar.setColor(Color.WHITE);
            for (int i = 0; i < bars; i++) {
                double phase = now / 170.0 + i * 0.9;
                float wave = (float) (0.5 + 0.5 * Math.sin(phase));
                float amp = 0.22f + 0.78f * level;
                float bh = Math.max(barW, maxH * amp * (0.35f + 0.65f * wave));
                float x = startX + i * (barW + gap);
                canvas.drawRoundRect(x - barW / 2f, cy - bh / 2f, x + barW / 2f, cy + bh / 2f, barW, barW, bar);
            }
            postInvalidateOnAnimation();
        }
    }

    /** Convenience for a "open the app" intent, kept here so the service stays small. */
    static Intent openApp(Context ctx) {
        Intent open = new Intent(ctx, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return open;
    }
}
