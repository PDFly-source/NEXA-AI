package ai.nexa.personal;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.Locale;

/**
 * The real screen reading and screen control service.
 *
 * Rules that are enforced here, not in the UI:
 *  - never read or act inside a money/credential/keyboard package (NexaBridge.BLOCKED)
 *  - never read a password field
 *  - strip OTP-like values from everything returned
 *  - cap depth and node count so a heavy screen cannot hang the phone
 */
public class NexaAccessibilityService extends AccessibilityService {

    private static final String TAG = "NexaA11y";
    private static final int MAX_NODES = 400;
    private static final int MAX_DEPTH = 28;
    private static final int MAX_CHARS = 8000;

    private static volatile NexaAccessibilityService instance;

    public static NexaAccessibilityService get() {
        return instance;
    }

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        Log.i(TAG, "accessibility service connected");
    }

    @Override
    public boolean onUnbind(Intent intent) {
        instance = null;
        Log.i(TAG, "accessibility service unbound");
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        instance = null;
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // The shell asks for content explicitly; nothing is collected in the background.
    }

    @Override
    public void onInterrupt() {}

    // ------------------------------------------------------------------ reading

    public String activePackage() {
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null || root.getPackageName() == null) return "";
            return root.getPackageName().toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** Returns readable screen text, or "" when the screen is blocked or unavailable. */
    public String readScreenText() {
        AccessibilityNodeInfo root = null;
        try {
            root = getRootInActiveWindow();
        } catch (Exception e) {
            return "";
        }
        if (root == null) return "";
        String pkg = root.getPackageName() == null ? "" : root.getPackageName().toString();
        if (NexaBridge.isBlockedPackage(this, pkg)) return "";
        StringBuilder builder = new StringBuilder();
        int[] counter = new int[] { 0 };
        try {
            walk(root, builder, 0, counter);
        } catch (Exception e) {
            Log.w(TAG, "read failed", e);
        }
        String text = NexaBridge.stripSecrets(builder.toString()).trim();
        if (text.length() > MAX_CHARS) text = text.substring(0, MAX_CHARS) + "\n…";
        return text;
    }

    private void walk(AccessibilityNodeInfo node, StringBuilder out, int depth, int[] counter) {
        if (node == null || depth > MAX_DEPTH || counter[0] > MAX_NODES) return;
        counter[0]++;
        try {
            boolean password = node.isPassword();
            CharSequence text = node.getText();
            CharSequence desc = node.getContentDescription();
            CharSequence hint = android.os.Build.VERSION.SDK_INT >= 26 ? node.getHintText() : null;
            if (!password) {
                append(out, text);
                append(out, desc);
                if (text == null && desc == null) append(out, hint);
            }
            int children = node.getChildCount();
            for (int i = 0; i < children; i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child == null) continue;
                walk(child, out, depth + 1, counter);
                if (counter[0] > MAX_NODES) break;
            }
        } catch (Exception ignored) {}
    }

    private void append(StringBuilder out, CharSequence value) {
        if (value == null) return;
        String text = value.toString().trim();
        if (text.isEmpty()) return;
        if (out.length() > 0 && out.charAt(out.length() - 1) == '\n' && out.lastIndexOf(text) == out.length() - text.length()) return;
        if (out.length() > 0) out.append('\n');
        out.append(text);
    }

    // ------------------------------------------------------------------ control

    public boolean clickText(String query) {
        if (query == null || query.trim().isEmpty()) return false;
        AccessibilityNodeInfo root = activeRoot();
        if (root == null) return false;
        AccessibilityNodeInfo match = find(root, query.trim(), 0, new int[] { 0 });
        if (match == null) return false;
        AccessibilityNodeInfo clickable = match;
        int guard = 0;
        while (clickable != null && !clickable.isClickable() && guard++ < 12) {
            clickable = clickable.getParent();
        }
        if (clickable == null) return false;
        try {
            return clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        } catch (Exception e) {
            return false;
        }
    }

    public boolean typeText(String text) {
        if (text == null) return false;
        AccessibilityNodeInfo root = activeRoot();
        if (root == null) return false;
        AccessibilityNodeInfo target = null;
        try {
            target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        } catch (Exception ignored) {}
        if (target == null) target = findEditable(root, 0, new int[] { 0 });
        if (target == null) return false;
        try {
            Bundle args = new Bundle();
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
            return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        } catch (Exception e) {
            return false;
        }
    }

    public boolean scroll(boolean forward) {
        AccessibilityNodeInfo root = activeRoot();
        if (root == null) return false;
        AccessibilityNodeInfo target = findScrollable(root, 0, new int[] { 0 });
        if (target == null) return false;
        try {
            return target.performAction(
                forward ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            );
        } catch (Exception e) {
            return false;
        }
    }

    public boolean back() {
        try {
            return performGlobalAction(GLOBAL_ACTION_BACK);
        } catch (Exception e) {
            return false;
        }
    }

    public boolean home() {
        try {
            return performGlobalAction(GLOBAL_ACTION_HOME);
        } catch (Exception e) {
            return false;
        }
    }

    public boolean recents() {
        try {
            return performGlobalAction(GLOBAL_ACTION_RECENTS);
        } catch (Exception e) {
            return false;
        }
    }

    /** API 28+ only; older devices simply report false. */
    public boolean screenshot() {
        try {
            if (android.os.Build.VERSION.SDK_INT < 28) return false;
            return performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT);
        } catch (Exception e) {
            return false;
        }
    }

    public boolean notifications() {
        try {
            return performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS);
        } catch (Exception e) {
            return false;
        }
    }

    private AccessibilityNodeInfo activeRoot() {
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null) return null;
            String pkg = root.getPackageName() == null ? "" : root.getPackageName().toString();
            if (NexaBridge.isBlockedPackage(this, pkg)) return null;
            return root;
        } catch (Exception e) {
            return null;
        }
    }

    private AccessibilityNodeInfo find(AccessibilityNodeInfo node, String query, int depth, int[] counter) {
        if (node == null || depth > MAX_DEPTH || counter[0] > MAX_NODES) return null;
        counter[0]++;
        String wanted = query.toLowerCase(Locale.US);
        try {
            String text = node.getText() == null ? "" : node.getText().toString();
            String desc = node.getContentDescription() == null ? "" : node.getContentDescription().toString();
            if (text.toLowerCase(Locale.US).equals(wanted) || desc.toLowerCase(Locale.US).equals(wanted)) return node;
            if (text.toLowerCase(Locale.US).contains(wanted) || desc.toLowerCase(Locale.US).contains(wanted)) return node;
            int children = node.getChildCount();
            for (int i = 0; i < children; i++) {
                AccessibilityNodeInfo found = find(node.getChild(i), query, depth + 1, counter);
                if (found != null) return found;
            }
        } catch (Exception ignored) {}
        return null;
    }

    private AccessibilityNodeInfo findEditable(AccessibilityNodeInfo node, int depth, int[] counter) {
        if (node == null || depth > MAX_DEPTH || counter[0] > MAX_NODES) return null;
        counter[0]++;
        try {
            CharSequence className = node.getClassName();
            boolean editable = node.isEditable()
                || (className != null && TextUtils.equals(className, "android.widget.EditText"));
            if (editable && !node.isPassword()) return node;
            int children = node.getChildCount();
            for (int i = 0; i < children; i++) {
                AccessibilityNodeInfo found = findEditable(node.getChild(i), depth + 1, counter);
                if (found != null) return found;
            }
        } catch (Exception ignored) {}
        return null;
    }

    private AccessibilityNodeInfo findScrollable(AccessibilityNodeInfo node, int depth, int[] counter) {
        if (node == null || depth > MAX_DEPTH || counter[0] > MAX_NODES) return null;
        counter[0]++;
        try {
            if (node.isScrollable()) return node;
            int children = node.getChildCount();
            for (int i = 0; i < children; i++) {
                AccessibilityNodeInfo found = findScrollable(node.getChild(i), depth + 1, counter);
                if (found != null) return found;
            }
        } catch (Exception ignored) {}
        return null;
    }
    // ------------------------------------------------------------------ named automations

    /**
     * WhatsApp's send button, for the hands-free messaging flow. The view id is tried first
     * because the content description is localised; the description is the fallback.
     */
    public boolean clickSendButton() {
        AccessibilityNodeInfo root = activeRoot();
        if (root == null) return false;
        AccessibilityNodeInfo button = findByIdContains(root, "send", 0, new int[] { 0 });
        if (button == null) button = find(root, "send", 0, new int[] { 0 });
        if (button == null) return false;
        return clickNode(button);
    }

    /** The first video card in a YouTube result list, for hands-free playback. */
    public boolean clickFirstVideoResult() {
        AccessibilityNodeInfo root = activeRoot();
        if (root == null) return false;
        AccessibilityNodeInfo card = findVideoCard(root, 0, new int[] { 0 });
        if (card == null) return false;
        return clickNode(card);
    }

    private AccessibilityNodeInfo findVideoCard(AccessibilityNodeInfo node, int depth, int[] counter) {
        if (node == null || depth > MAX_DEPTH || counter[0] > MAX_NODES) return null;
        counter[0]++;
        try {
            if (node.isClickable() && !node.isEditable()) {
                CharSequence text = node.getText();
                CharSequence desc = node.getContentDescription();
                String label = ((text == null ? "" : text.toString()) + " "
                    + (desc == null ? "" : desc.toString())).trim();
                String lower = label.toLowerCase(Locale.US);
                // A result card carries a title; one-word chrome ("Search", "Home") is skipped.
                if (label.length() >= 12 && !lower.contains("search") && !lower.contains("filter")) return node;
            }
            int children = node.getChildCount();
            for (int i = 0; i < children; i++) {
                AccessibilityNodeInfo found = findVideoCard(node.getChild(i), depth + 1, counter);
                if (found != null) return found;
            }
        } catch (Exception ignored) {}
        return null;
    }

    private AccessibilityNodeInfo findByIdContains(AccessibilityNodeInfo node, String needle, int depth, int[] counter) {
        if (node == null || depth > MAX_DEPTH || counter[0] > MAX_NODES) return null;
        counter[0]++;
        try {
            String id = node.getViewIdResourceName();
            if (id != null && id.toLowerCase(Locale.US).contains(needle)) return node;
            int children = node.getChildCount();
            for (int i = 0; i < children; i++) {
                AccessibilityNodeInfo found = findByIdContains(node.getChild(i), needle, depth + 1, counter);
                if (found != null) return found;
            }
        } catch (Exception ignored) {}
        return null;
    }

    private boolean clickNode(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo target = node;
        int guard = 0;
        while (target != null && !target.isClickable() && guard++ < 12) target = target.getParent();
        if (target == null) return false;
        try {
            return target.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        } catch (Exception e) {
            return false;
        }
    }
}
