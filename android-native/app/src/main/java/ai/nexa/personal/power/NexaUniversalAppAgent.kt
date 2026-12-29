package ai.nexa.personal.power

import android.content.Context
import android.content.Intent
import android.net.Uri
import ai.nexa.personal.a11y.NexaAccessibilityService
import ai.nexa.personal.core.NexaBus
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

data class AppAdapterSpec(
    val id: String,
    val displayName: String,
    val packageName: String,
    val supportsSearchDeepLink: Boolean,
    val requiresPaymentStopGate: Boolean = false
)

data class AppAgentActionResult(
    val ok: Boolean,
    val adapterId: String,
    val message: String,
    val stoppedForUserConfirmation: Boolean = false,
    val planSteps: List<String> = emptyList(),
    val verifiedOnScreen: Boolean = false
)

data class AppCommerceOption(
    val title: String,
    val seller: String,
    val priceInr: Double,
    val deliveryFeeInr: Double,
    val rating: Double,
    val isRentalOrSubscription: Boolean = false
) {
    val deliveredTotal: Double get() = priceInr + deliveryFeeInr
}

/**
 * Universal App Agent with per-app adapters (Intent/Deep-Link first, Accessibility screen
 * read/tap/type/scroll/verify second) and generic screen agent support for unknown apps.
 * Safety invariant: NEVER automates payment, OTP, UPI PIN, password entry, or unconfirmed orders.
 */
object NexaUniversalAppAgent {

    private val paused = AtomicBoolean(false)
    private val stopped = AtomicBoolean(false)

    fun pauseAgent() { paused.set(true) }
    fun resumeAgent() { paused.set(false) }
    fun stopAgent() { stopped.set(true); paused.set(false) }
    fun resetControlState() { stopped.set(false); paused.set(false) }
    fun isPausedOrStopped(): Boolean = paused.get() || stopped.get()

    val adapters: List<AppAdapterSpec> = listOf(
        AppAdapterSpec("youtube", "YouTube", "com.google.android.youtube", supportsSearchDeepLink = true),
        AppAdapterSpec("flipkart", "Flipkart", "com.flipkart.android", supportsSearchDeepLink = true, requiresPaymentStopGate = true),
        AppAdapterSpec("amazon", "Amazon", "in.amazon.mShop.android.shopping", supportsSearchDeepLink = true, requiresPaymentStopGate = true),
        AppAdapterSpec("zomato", "Zomato", "com.application.zomato", supportsSearchDeepLink = true, requiresPaymentStopGate = true),
        AppAdapterSpec("jiohotstar", "JioHotstar", "in.startv.hotstar", supportsSearchDeepLink = true),
        AppAdapterSpec("spotify", "Spotify", "com.spotify.music", supportsSearchDeepLink = true),
        AppAdapterSpec("whatsapp", "WhatsApp", "com.whatsapp", supportsSearchDeepLink = false),
        AppAdapterSpec("google_search", "Google Search", "com.google.android.googlequicksearchbox", supportsSearchDeepLink = true),
        AppAdapterSpec("maps", "Google Maps", "com.google.android.apps.maps", supportsSearchDeepLink = true)
    )

    fun findAdapter(appQuery: String): AppAdapterSpec? {
        val q = appQuery.trim().lowercase(Locale.US)
        return adapters.firstOrNull {
            q.contains(it.id) ||
                q.contains(it.displayName.lowercase(Locale.US)) ||
                (it.id == "jiohotstar" && q.contains("hotstar")) ||
                (it.id == "google_search" && q.contains("google"))
        }
    }

    /** Stops immediately if login, captcha, OTP, payment, or rental/subscription gate appears on screen. */
    fun detectSensitiveGate(screenText: String): String? {
        val lower = screenText.lowercase(Locale.US)
        return when {
            listOf("enter otp", "verification code", "upi pin", "cvv", "card number").any { lower.contains(it) } ->
                "Stopped: OTP / PIN / payment credentials detected on screen. Please complete this yourself."
            listOf("proceed to pay", "pay now", "place order", "complete payment", "checkout").any { lower.contains(it) } ->
                "Stopped at checkout/payment screen so you can review the final total and pay yourself."
            listOf("captcha", "verify you are human", "i'm not a robot").any { lower.contains(it) } ->
                "Stopped: CAPTCHA / human verification detected. Please complete it yourself."
            listOf("sign in to continue", "login to continue", "enter password").any { lower.contains(it) } ->
                "Stopped: login/password required. Please sign in yourself."
            else -> null
        }
    }

    /** Extracts visible commerce options (title, ₹ price, rating) from Accessibility screen text. */
    fun parseCommerceOptionsFromScreen(screenText: String): List<AppCommerceOption> {
        if (screenText.isBlank()) return emptyList()
        val priceRegex = Regex("""(?:₹|Rs\.?\s*)(\d{2,5}(?:\.\d{1,2})?)""")
        val ratingRegex = Regex("""\b([3-5]\.\d)\s*(?:★|stars?|rating)?\b""", RegexOption.IGNORE_CASE)
        val lines = screenText.lines().map { it.trim() }.filter { it.isNotBlank() }
        val results = mutableListOf<AppCommerceOption>()
        for (i in lines.indices) {
            val line = lines[i]
            if (line.startsWith("₹") || line.startsWith("Rs", ignoreCase = true) || priceRegex.matches(line) || ratingRegex.matches(line)) {
                continue
            }
            val window = lines.subList(i, (i + 3).coerceAtMost(lines.size)).joinToString(" ")
            val priceMatch = priceRegex.find(window) ?: continue
            val price = priceMatch.groupValues[1].toDoubleOrNull() ?: continue
            val rating = ratingRegex.find(window)?.groupValues?.get(1)?.toDoubleOrNull() ?: 4.0
            val title = line.take(60)
            if (results.none { it.title == title && it.priceInr == price }) {
                results.add(
                    AppCommerceOption(
                        title = title,
                        seller = "Visible Option",
                        priceInr = price,
                        deliveryFeeInr = 0.0,
                        rating = rating
                    )
                )
            }
        }
        return results.take(8)
    }

    /** Best-value ranking for Zomato / Flipkart / Amazon options: higher rating & lower delivered total win. */
    fun rankBestValue(options: List<AppCommerceOption>): List<AppCommerceOption> {
        if (options.isEmpty()) return emptyList()
        return options.sortedByDescending { opt ->
            val pricePenalty = opt.deliveredTotal / 100.0
            (opt.rating * 2.5) - pricePenalty
        }
    }

    /** Prevents wrong-movie / wrong-product selection when 2+ close matches exist. */
    fun clarifyAmbiguousMatch(query: String, candidates: List<String>): String? {
        if (candidates.size <= 1) return null
        val topTwo = candidates.take(2).joinToString(" or ")
        return "I found multiple matches for \"$query\": $topTwo. Which one should I select?"
    }

    fun buildAppWorkflowPlan(adapterId: String, query: String, quantity: Int = 1): List<String> = when (adapterId) {
        "zomato" -> listOf(
            "Open Zomato and search \"$query\"",
            "Compare restaurant rating and delivered price",
            "Select best-value option (qty $quantity) and add to cart",
            "Report final total and STOP at payment screen for user review"
        )
        "flipkart", "amazon" -> listOf(
            "Open ${adapterId.replaceFirstChar { it.uppercase() }} and search \"$query\"",
            "Compare price, rating, and delivery ETA",
            "Confirm variant/size/color if needed and add to cart",
            "Report cart total and STOP at payment screen for user review"
        )
        "youtube", "spotify", "jiohotstar" -> listOf(
            "Open ${adapterId.replaceFirstChar { it.uppercase() }} and search \"$query\"",
            "Verify best match (ask if 2+ close matches; stop if rental/subscription)",
            "Start playback and enable Pause/Next voice & gesture controls"
        )
        "google_search" -> listOf(
            "Open Google Search for \"$query\"",
            "Read top search results and open top verified result on request"
        )
        "maps" -> listOf(
            "Open Google Maps for \"$query\"",
            "Preview route/ETA before starting navigation"
        )
        "whatsapp" -> listOf(
            "Open WhatsApp for \"$query\"",
            "Draft message and require explicit confirmation before sending"
        )
        else -> listOf(
            "Read current app screen via Accessibility",
            "Locate search input, enter \"$query\", select match, and verify",
            "Keep Pause/Stop controls active and stop before any sensitive step"
        )
    }

    fun launchSearch(context: Context, adapterId: String, query: String, quantity: Int = 1): AppAgentActionResult {
        resetControlState()
        val adapter = findAdapter(adapterId)
            ?: return launchGenericScreenAgent(context, adapterId, query)
        val encoded = runCatching { URLEncoder.encode(query.trim(), "UTF-8") }.getOrDefault(query.trim())
        val deepUri = when (adapter.id) {
            "youtube" -> "https://www.youtube.com/results?search_query=$encoded"
            "flipkart" -> "https://www.flipkart.com/search?q=$encoded"
            "amazon" -> "https://www.amazon.in/s?k=$encoded"
            "zomato" -> "https://www.zomato.com/search?q=$encoded"
            "jiohotstar" -> "https://www.hotstar.com/in/explore?search_query=$encoded"
            "spotify" -> "spotify:search:$encoded"
            "maps" -> "geo:0,0?q=$encoded"
            "whatsapp" -> "https://wa.me/"
            else -> "https://www.google.com/search?q=$encoded"
        }
        val plan = buildAppWorkflowPlan(adapter.id, query, quantity)
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(deepUri)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (adapter.id != "google_search" && isInstalled(context, adapter.packageName)) {
                    setPackage(adapter.packageName)
                }
            }
            context.startActivity(intent)
            val a11yNote = executeVisibleScreenStepIfConnected(adapter.id, query)
            val gateNote = if (adapter.requiresPaymentStopGate) {
                " NEXA will stop before checkout/payment so you can review the total and pay yourself."
            } else ""
            val verified = a11yNote != null
            NexaBus.reportTaskOutcome(true)
            AppAgentActionResult(
                ok = true,
                adapterId = adapter.id,
                message = a11yNote ?: "Opened ${adapter.displayName} for \"$query\".$gateNote",
                stoppedForUserConfirmation = adapter.requiresPaymentStopGate,
                planSteps = plan,
                verifiedOnScreen = verified
            )
        } catch (_: Exception) {
            NexaBus.reportTaskOutcome(false)
            AppAgentActionResult(false, adapter.id, "Could not launch ${adapter.displayName} for \"$query\".", planSteps = plan)
        }
    }

    /**
     * Executes on-screen Accessibility actions (read -> sensitive gate check -> tap/select -> verify)
     * when NexaAccessibilityService is connected.
     */
    fun executeVisibleScreenStepIfConnected(adapterId: String, query: String): String? {
        if (isPausedOrStopped()) return "App Agent paused/stopped by user."
        val a11y = NexaAccessibilityService.instance ?: return null
        val screenText = a11y.readScreenText()
        if (screenText.isBlank()) return null

        detectSensitiveGate(screenText)?.let { return it }

        return when (adapterId) {
            "youtube", "spotify", "jiohotstar" -> {
                if (adapterId == "jiohotstar" && (screenText.contains("Rent", true) || screenText.contains("Subscribe", true))) {
                    return "JioHotstar requires rental/subscription for \"$query\". Stopped for your confirmation."
                }
                val tapped = a11y.clickText(query) || (adapterId == "youtube" && a11y.clickFirstVideoResult())
                if (tapped) "Selected \"$query\" on screen in $adapterId." else null
            }
            "zomato", "flipkart", "amazon" -> {
                val options = parseCommerceOptionsFromScreen(screenText)
                if (options.isEmpty()) return null
                val best = rankBestValue(options).firstOrNull() ?: return null
                val clicked = a11y.clickText(best.title)
                val added = if (clicked) (a11y.clickText("Add to cart") || a11y.clickText("Add")) else false
                val cartNote = if (added) "Added to cart." else "Opened best-value option."
                "$cartNote Best match: ${best.title} (₹${best.deliveredTotal.toInt()}, ${best.rating}★). Stopped before checkout/payment."
            }
            "google_search" -> {
                val topLines = screenText.lines().map { it.trim() }.filter { it.length > 18 }.take(3)
                if (topLines.isNotEmpty()) "Google results visible: ${topLines.joinToString(" | ")}" else null
            }
            else -> null
        }
    }

    fun launchGenericScreenAgent(context: Context, appName: String, query: String): AppAgentActionResult {
        val plan = buildAppWorkflowPlan("generic", "$appName: $query")
        val launchIntent = context.packageManager.getLaunchIntentForPackage(appName)
        return if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(launchIntent) }
            val a11y = NexaAccessibilityService.instance
            val typed = if (a11y != null && !isPausedOrStopped()) a11y.typeText(query) else false
            AppAgentActionResult(
                ok = true,
                adapterId = "generic_screen_agent",
                message = "Opened $appName with Generic Screen Agent for \"$query\"." +
                    if (typed) " Entered query via Accessibility." else " Pause/Stop controls are active.",
                stoppedForUserConfirmation = true,
                planSteps = plan,
                verifiedOnScreen = typed
            )
        } else {
            AppAgentActionResult(
                ok = false,
                adapterId = "generic_screen_agent",
                message = "Could not find installed app \"$appName\" for Generic Screen Agent.",
                planSteps = plan
            )
        }
    }

    private fun isInstalled(context: Context, packageName: String): Boolean {
        return runCatching {
            context.packageManager.getPackageInfo(packageName, 0)
            true
        }.getOrDefault(false)
    }
}
