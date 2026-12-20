package ai.nexa.personal.a11y

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.graphics.Path
import java.util.Locale
import ai.nexa.personal.core.NexaPrefs

/**
 * Screen reading and screen control, on request only.
 *
 * Never reads a password field, never touches a money, credential or keyboard package, strips
 * OTP-like values from everything it returns, and caps the tree walk so a heavy screen cannot
 * hang the phone.
 */
class NexaAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.i(TAG, "accessibility connected")
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Nothing is collected in the background: the assistant asks explicitly.
    }

    override fun onInterrupt() {}

    fun activePackage(): String {
        val root = rootInActiveWindow ?: return ""
        return root.packageName?.toString().orEmpty()
    }

    fun readScreenText(): String {
        if (!NexaPrefs.screenReading) return ""
        val root = activeRoot() ?: return ""
        val builder = StringBuilder()
        val counter = intArrayOf(0)
        walk(root, builder, 0, counter)
        var text = stripSecrets(builder.toString()).trim()
        if (text.length > MAX_CHARS) text = text.take(MAX_CHARS) + "\n…"
        return text
    }

    private fun walk(node: AccessibilityNodeInfo?, out: StringBuilder, depth: Int, counter: IntArray) {
        if (node == null || depth > MAX_DEPTH || counter[0] > MAX_NODES) return
        counter[0]++
        try {
            if (!node.isPassword) {
                append(out, node.text)
                append(out, node.contentDescription)
            }
            for (i in 0 until node.childCount) {
                walk(node.getChild(i), out, depth + 1, counter)
                if (counter[0] > MAX_NODES) break
            }
        } catch (_: Exception) {
        }
    }

    private fun append(out: StringBuilder, value: CharSequence?) {
        val text = value?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return
        if (out.isNotEmpty()) out.append('\n')
        out.append(text)
    }

    // ------------------------------------------------------------------ control

    fun clickText(query: String?): Boolean {
        if (!NexaPrefs.screenControl) return false
        if (query.isNullOrBlank()) return false
        val root = activeRoot() ?: return false
        val match = find(root, query.trim(), 0, intArrayOf(0)) ?: return false
        return clickNode(match)
    }

    fun typeText(text: String?): Boolean {
        if (!NexaPrefs.screenControl) return false
        if (text == null) return false
        val root = activeRoot() ?: return false
        var target = try {
            root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        } catch (_: Exception) {
            null
        }
        if (target == null) target = findEditable(root, 0, intArrayOf(0))
        if (target == null) return false
        return try {
            val args = Bundle()
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        } catch (_: Exception) {
            false
        }
    }

    fun scroll(forward: Boolean): Boolean {
        if (!NexaPrefs.screenControl) return false
        val root = activeRoot() ?: return false
        val target = findScrollable(root, 0, intArrayOf(0)) ?: return false
        return try {
            target.performAction(
                if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            )
        } catch (_: Exception) {
            false
        }
    }

    /** Coordinate tap is intentionally explicit: caller must supply screen coordinates. */
    fun tapAt(x: Float, y: Float): Boolean {
        if (!NexaPrefs.screenControl || x < 0f || y < 0f) return false
        return dispatchGesture(Path().apply { moveTo(x, y) }, 90L)
    }

    /** Swipe between explicit screen coordinates, useful for app lists and pages. */
    fun swipe(fromX: Float, fromY: Float, toX: Float, toY: Float, durationMs: Long = 360L): Boolean {
        val path = Path().apply { moveTo(fromX, fromY); lineTo(toX, toY) }
        return dispatchGesture(path, durationMs.coerceIn(120L, 1200L))
    }

    private fun dispatchGesture(path: Path, durationMs: Long): Boolean {
        if (!NexaPrefs.screenControl) return false
        if (android.os.Build.VERSION.SDK_INT < 24) return false
        return try {
            dispatchGesture(
                android.accessibilityservice.GestureDescription.Builder()
                    .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path, 0L, durationMs))
                    .build(),
                null,
                null
            )
        } catch (_: Exception) { false }
    }

    fun doubleTap(x: Float, y: Float): Boolean = dispatchMultiTap(x, y, 2)
    fun longPress(x: Float, y: Float, durationMs: Long = 750L): Boolean {
        if (!NexaPrefs.screenControl || x < 0f || y < 0f) return false
        if (android.os.Build.VERSION.SDK_INT < 24) return false
        val path = Path().apply { moveTo(x, y) }
        return try {
            dispatchGesture(android.accessibilityservice.GestureDescription.Builder()
                .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(500L, 1800L)))
                .build(), null, null)
        } catch (_: Exception) { false }
    }

    private fun dispatchMultiTap(x: Float, y: Float, count: Int): Boolean {
        if (!NexaPrefs.screenControl) return false
        if (android.os.Build.VERSION.SDK_INT < 24) return false
        val builder = android.accessibilityservice.GestureDescription.Builder()
        repeat(count) { index ->
            val path = Path().apply { moveTo(x, y) }
            builder.addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path, index * 120L, 70L))
        }
        return try { dispatchGesture(builder.build(), null, null) } catch (_: Exception) { false }
    }

    fun back(): Boolean = global(GLOBAL_ACTION_BACK)
    fun home(): Boolean = global(GLOBAL_ACTION_HOME)
    fun recents(): Boolean = global(GLOBAL_ACTION_RECENTS)
    fun notifications(): Boolean = global(GLOBAL_ACTION_NOTIFICATIONS)

    fun screenshot(): Boolean =
        if (android.os.Build.VERSION.SDK_INT < 28) false else global(GLOBAL_ACTION_TAKE_SCREENSHOT)

    private fun global(action: Int): Boolean = if (!NexaPrefs.screenControl) false else try {
        performGlobalAction(action)
    } catch (_: Exception) {
        false
    }

    /** WhatsApp's send button: the view id first, the content description second. */
    fun clickSendButton(): Boolean {
        if (!NexaPrefs.screenControl) return false
        val root = activeRoot() ?: return false
        val button = findByIdContains(root, "send", 0, intArrayOf(0))
            ?: find(root, "send", 0, intArrayOf(0))
            ?: return false
        return clickNode(button)
    }

    /** The first video card in a YouTube result list. */
    fun clickFirstVideoResult(): Boolean {
        if (!NexaPrefs.screenControl) return false
        val root = activeRoot() ?: return false
        val card = findVideoCard(root, 0, intArrayOf(0)) ?: return false
        return clickNode(card)
    }

    private fun activeRoot(): AccessibilityNodeInfo? = try {
        val root = rootInActiveWindow
        if (root == null) null
        else {
            val pkg = root.packageName?.toString().orEmpty()
            if (blocked(pkg)) null else root
        }
    } catch (_: Exception) {
        null
    }

    private fun find(node: AccessibilityNodeInfo?, query: String, depth: Int, counter: IntArray): AccessibilityNodeInfo? {
        if (node == null || depth > MAX_DEPTH || counter[0] > MAX_NODES) return null
        counter[0]++
        val wanted = query.lowercase(Locale.US)
        try {
            val text = node.text?.toString()?.lowercase(Locale.US).orEmpty()
            val desc = node.contentDescription?.toString()?.lowercase(Locale.US).orEmpty()
            if (text == wanted || desc == wanted || text.contains(wanted) || desc.contains(wanted)) return node
            for (i in 0 until node.childCount) {
                find(node.getChild(i), query, depth + 1, counter)?.let { return it }
            }
        } catch (_: Exception) {
        }
        return null
    }

    private fun findByIdContains(node: AccessibilityNodeInfo?, needle: String, depth: Int, counter: IntArray): AccessibilityNodeInfo? {
        if (node == null || depth > MAX_DEPTH || counter[0] > MAX_NODES) return null
        counter[0]++
        try {
            val id = node.viewIdResourceName?.lowercase(Locale.US)
            if (id != null && id.contains(needle)) return node
            for (i in 0 until node.childCount) {
                findByIdContains(node.getChild(i), needle, depth + 1, counter)?.let { return it }
            }
        } catch (_: Exception) {
        }
        return null
    }

    private fun findVideoCard(node: AccessibilityNodeInfo?, depth: Int, counter: IntArray): AccessibilityNodeInfo? {
        if (node == null || depth > MAX_DEPTH || counter[0] > MAX_NODES) return null
        counter[0]++
        try {
            if (node.isClickable && !node.isEditable) {
                val label = ((node.text?.toString().orEmpty()) + " " + (node.contentDescription?.toString().orEmpty())).trim()
                val lower = label.lowercase(Locale.US)
                if (label.length >= 12 && !lower.contains("search") && !lower.contains("filter")) return node
            }
            for (i in 0 until node.childCount) {
                findVideoCard(node.getChild(i), depth + 1, counter)?.let { return it }
            }
        } catch (_: Exception) {
        }
        return null
    }

    private fun findEditable(node: AccessibilityNodeInfo?, depth: Int, counter: IntArray): AccessibilityNodeInfo? {
        if (node == null || depth > MAX_DEPTH || counter[0] > MAX_NODES) return null
        counter[0]++
        try {
            if ((node.isEditable || node.className == "android.widget.EditText") && !node.isPassword) return node
            for (i in 0 until node.childCount) {
                findEditable(node.getChild(i), depth + 1, counter)?.let { return it }
            }
        } catch (_: Exception) {
        }
        return null
    }

    private fun findScrollable(node: AccessibilityNodeInfo?, depth: Int, counter: IntArray): AccessibilityNodeInfo? {
        if (node == null || depth > MAX_DEPTH || counter[0] > MAX_NODES) return null
        counter[0]++
        try {
            if (node.isScrollable) return node
            for (i in 0 until node.childCount) {
                findScrollable(node.getChild(i), depth + 1, counter)?.let { return it }
            }
        } catch (_: Exception) {
        }
        return null
    }

    private fun clickNode(node: AccessibilityNodeInfo): Boolean {
        var target: AccessibilityNodeInfo? = node
        var guard = 0
        while (target != null && !target.isClickable && guard++ < 12) target = target.parent
        if (target == null) return false
        return try {
            target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        } catch (_: Exception) {
            false
        }
    }

    private fun blocked(pkg: String): Boolean {
        if (pkg.isBlank()) return false
        val lower = pkg.lowercase(Locale.US)
        return BLOCKED.any { lower.contains(it) }
    }

    private fun stripSecrets(text: String): String {
        var out = text
        for (pattern in SECRET_PATTERNS) out = out.replace(pattern, "[hidden]")
        return out
    }

    companion object {
        private const val TAG = "NexaA11y"
        private const val MAX_NODES = 400
        private const val MAX_DEPTH = 28
        private const val MAX_CHARS = 8000

        @Volatile var instance: NexaAccessibilityService? = null
            private set

        private val BLOCKED = listOf(
            "com.android.systemui", "com.google.android.inputmethod", "com.android.inputmethod",
            "com.phonepe", "com.google.android.apps.nbu.paisa", "com.paytm", "com.amazon.mShop",
            "com.google.android.googlequicksearchbox", "com.android.settings"
        )

        private val SECRET_PATTERNS = listOf(
            Regex("\\b\\d{6}\\b"),
            Regex("\\b\\d{4}\\s?\\d{4}\\s?\\d{4}\\b"),
            Regex("(?i)(otp|pin|password|cvv|code)\\s*[:\\-]?\\s*\\S+")
        )
    }
}
