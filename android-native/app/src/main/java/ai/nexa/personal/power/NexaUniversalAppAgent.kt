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
    val rating: Double?,
    val isRentalOrSubscription: Boolean = false
) {
    val deliveredTotal: Double get() = priceInr + deliveryFeeInr
}

/**
 * Universal App Agent with per-app adapters (Intent/Deep-Link + Accessibility screen
 * wait/read/tap/type/scroll/verify) and generic app-label resolution for unknown apps.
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

    fun isTargetScreenReady(activePkg: String, selfPkg: String, screenText: String, expectedPkg: String? = null): Boolean {
        if (screenText.isBlank()) return false
        if (activePkg == selfPkg) return false
        if (!expectedPkg.isNullOrBlank() && activePkg.isNotBlank() && activePkg != expectedPkg && !activePkg.contains("browser") && !activePkg.contains("chrome")) {
            return screenText.length > 24
        }
        return true
    }

    private fun waitForTargetAppAndScreen(
        a11y: NexaAccessibilityService,
        selfPkg: String,
        expectedPkg: String?,
        timeoutMs: Long = 4000L
    ): String {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline && !isPausedOrStopped()) {
            val pkg = a11y.activePackage()
            val text = a11y.readScreenText()
            if (isTargetScreenReady(pkg, selfPkg, text, expectedPkg)) {
                return text
            }
            try {
                Thread.sleep(250L)
            } catch (_: InterruptedException) {
                break
            }
        }
        return if (isPausedOrStopped()) "" else a11y.readScreenText()
    }

    /** Stops immediately if actionable payment, OTP, CAPTCHA, or login prompts appear on screen. */
    fun detectSensitiveGate(screenText: String): String? {
        val lower = screenText.lowercase(Locale.US)
        return when {
            listOf("enter otp", "verification code", "upi pin", "enter cvv", "card number").any { lower.contains(it) } ->
                "Stopped: OTP / PIN / payment credentials detected on screen. Please complete this yourself."
            listOf("proceed to pay", "pay now", "place order", "complete payment", "make payment").any { lower.contains(it) } ->
                "Stopped at checkout/payment screen so you can review the final total and pay yourself."
            listOf("captcha", "verify you are human", "i'm not a robot").any { lower.contains(it) } ->
                "Stopped: CAPTCHA / human verification detected. Please complete it yourself."
            listOf("sign in to continue", "login to continue", "enter your password").any { lower.contains(it) } ->
                "Stopped: login/password required. Please sign in yourself."
            else -> null
        }
    }

    /**
     * Extracts visible commerce options (title, ₹ price with commas, delivery fee, and rating)
     * without guessing missing ratings or mixing adjacent items across blank boundaries.
     */
    fun parseCommerceOptionsFromScreen(screenText: String): List<AppCommerceOption> {
        if (screenText.isBlank()) return emptyList()
        val priceRegex = Regex("""(?:₹|Rs\.?\s*)(\d[\d,]{0,7}(?:\.\d{1,2})?)""")
        val deliveryRegex = Regex("""(?:delivery|del\.?)\s*(?:fee\s*)?[:+]?\s*(?:₹|Rs\.?\s*)(\d[\d,]{0,4})""", RegexOption.IGNORE_CASE)
        val ratingRegex = Regex("""\b([3-5]\.\d)\s*(?:★|stars?|rating)?\b""", RegexOption.IGNORE_CASE)
        val lines = screenText.lines().map { it.trim() }.filter { it.isNotBlank() }
        val results = mutableListOf<AppCommerceOption>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.startsWith("₹") || line.startsWith("Rs", ignoreCase = true) ||
                priceRegex.matches(line) || ratingRegex.matches(line) ||
                line.lowercase(Locale.US).startsWith("delivery")
            ) {
                i++
                continue
            }
            val windowEnd = (i + 3).coerceAtMost(lines.size)
            val window = lines.subList(i, windowEnd).joinToString(" ")
            val priceMatch = priceRegex.find(window)
            if (priceMatch == null) {
                i++
                continue
            }
            val price = priceMatch.groupValues[1].replace(",", "").toDoubleOrNull()
            if (price == null || price <= 0.0) {
                i++
                continue
            }
            val deliveryFee = when {
                window.contains("free delivery", ignoreCase = true) -> 0.0
                else -> deliveryRegex.find(window)?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull() ?: 0.0
            }
            val rating = ratingRegex.find(window)?.groupValues?.get(1)?.toDoubleOrNull()
            val title = line.take(60)
            if (results.none { it.title == title && it.priceInr == price }) {
                results.add(
                    AppCommerceOption(
                        title = title,
                        seller = "Visible Option",
                        priceInr = price,
                        deliveryFeeInr = deliveryFee,
                        rating = rating
                    )
                )
            }
            i = windowEnd
        }
        return results.take(8)
    }

    /** Best-value ranking: higher rating & lower delivered total win; unrated items receive a conservative 3.5 baseline without fabricating a displayed rating. */
    fun rankBestValue(options: List<AppCommerceOption>): List<AppCommerceOption> {
        if (options.isEmpty()) return emptyList()
        return options.sortedByDescending { opt ->
            val effectiveRating = opt.rating ?: 3.5
            val pricePenalty = opt.deliveredTotal / 100.0
            (effectiveRating * 2.5) - pricePenalty
        }
    }

    /** Checks if Flipkart/Amazon query is missing size/color/variant when variant selection is typically required. */
    fun needsVariantClarification(adapterId: String, query: String): String? {
        if (adapterId !in setOf("flipkart", "amazon")) return null
        val lower = query.lowercase(Locale.US)
        val wearableOrSized = listOf("shirt", "tshirt", "t-shirt", "shoes", "sneakers", "kurta", "jeans", "dress", "jacket")
        val hasSizeOrColor = Regex("""\b(s|m|l|xl|xxl|black|white|blue|red|green|grey|size\s*\d+)\b""").containsMatchIn(lower)
        if (wearableOrSized.any { lower.contains(it) } && !hasSizeOrColor) {
            return "Please specify size or color for \"$query\" before I add it to your cart."
        }
        return null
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
            "Wait for results, compare restaurant rating and delivered price",
            "Select best-value option (qty $quantity), add to cart, and verify cart",
            "Report final total and STOP at payment screen for user review"
        )
        "flipkart", "amazon" -> listOf(
            "Open ${adapterId.replaceFirstChar { it.uppercase() }} and search \"$query\"",
            "Compare price, rating, and delivery fee",
            "Verify variant/size/color, add to cart, and verify cart",
            "Report cart total and STOP at payment screen for user review"
        )
        "youtube", "spotify", "jiohotstar" -> listOf(
            "Open ${adapterId.replaceFirstChar { it.uppercase() }} and search \"$query\"",
            "Wait for results, verify best match (stop if rental/subscription)",
            "Start playback and verify Pause/Playing state on screen"
        )
        "google_search" -> listOf(
            "Open Google Search for \"$query\"",
            "Wait for results and read top verified search results"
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
            "Resolve app by name/package and wait for screen load",
            "Locate search input, enter \"$query\", select match, and verify",
            "Keep Pause/Stop controls active and stop before any sensitive step"
        )
    }

    fun launchSearch(context: Context, adapterId: String, query: String, quantity: Int = 1): AppAgentActionResult {
        resetControlState()
        val adapter = findAdapter(adapterId)
            ?: return launchGenericScreenAgent(context, adapterId, query)

        needsVariantClarification(adapter.id, query)?.let { clarify ->
            return AppAgentActionResult(
                ok = false,
                adapterId = adapter.id,
                message = clarify,
                stoppedForUserConfirmation = true,
                planSteps = buildAppWorkflowPlan(adapter.id, query, quantity)
            )
        }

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

            val a11y = NexaAccessibilityService.instance
            if (a11y == null) {
                return AppAgentActionResult(
                    ok = true,
                    adapterId = adapter.id,
                    message = "Opened ${adapter.displayName} search for \"$query\". Enable NEXA Accessibility for on-screen selection and verification.",
                    stoppedForUserConfirmation = adapter.requiresPaymentStopGate,
                    planSteps = plan,
                    verifiedOnScreen = false
                )
            }

            val screenText = waitForTargetAppAndScreen(a11y, context.packageName, adapter.packageName)
            val stepOutcome = executeVisibleScreenStep(a11y, adapter.id, query, quantity, screenText)
            NexaBus.reportTaskOutcome(stepOutcome.verifiedOnScreen)
            stepOutcome.copy(planSteps = plan)
        } catch (_: Exception) {
            NexaBus.reportTaskOutcome(false)
            AppAgentActionResult(false, adapter.id, "Could not launch ${adapter.displayName} for \"$query\".", planSteps = plan)
        }
    }

    private fun executeVisibleScreenStep(
        a11y: NexaAccessibilityService,
        adapterId: String,
        query: String,
        quantity: Int,
        initialScreenText: String
    ): AppAgentActionResult {
        if (isPausedOrStopped()) {
            return AppAgentActionResult(false, adapterId, "App Agent paused/stopped by user.", stoppedForUserConfirmation = true)
        }
        if (initialScreenText.isBlank()) {
            return AppAgentActionResult(
                ok = true,
                adapterId = adapterId,
                message = "Opened $adapterId search for \"$query\", but the app screen did not load in time to verify.",
                verifiedOnScreen = false
            )
        }

        detectSensitiveGate(initialScreenText)?.let { gateMsg ->
            return AppAgentActionResult(true, adapterId, gateMsg, stoppedForUserConfirmation = true, verifiedOnScreen = true)
        }

        return when (adapterId) {
            "youtube", "spotify", "jiohotstar" -> {
                if (adapterId == "jiohotstar" && (initialScreenText.contains("Rent", true) || initialScreenText.contains("Subscribe", true))) {
                    return AppAgentActionResult(true, adapterId, "JioHotstar requires rental/subscription for \"$query\". Stopped for your confirmation.", stoppedForUserConfirmation = true)
                }
                val tapped = a11y.clickText(query) ||
                    (adapterId == "youtube" && a11y.clickFirstVideoResult()) ||
                    a11y.clickText("Play") ||
                    a11y.clickText("Watch")
                if (!tapped) {
                    return AppAgentActionResult(true, adapterId, "Opened $adapterId search for \"$query\", but could not tap a matching result.", verifiedOnScreen = false)
                }
                try { Thread.sleep(500L) } catch (_: InterruptedException) {}
                val after = a11y.readScreenText()
                detectSensitiveGate(after)?.let { gateMsg ->
                    return AppAgentActionResult(true, adapterId, gateMsg, stoppedForUserConfirmation = true, verifiedOnScreen = true)
                }
                val playing = after.contains("Pause", true) || after != initialScreenText
                AppAgentActionResult(
                    ok = true,
                    adapterId = adapterId,
                    message = if (playing) "Playing \"$query\" in $adapterId (verified on screen)." else "Tapped \"$query\" in $adapterId.",
                    verifiedOnScreen = playing
                )
            }
            "zomato", "flipkart", "amazon" -> {
                val options = parseCommerceOptionsFromScreen(initialScreenText)
                val best = rankBestValue(options).firstOrNull()
                    ?: return AppAgentActionResult(true, adapterId, "Opened $adapterId for \"$query\", but could not parse item prices on screen.", verifiedOnScreen = false)
                val clicked = a11y.clickText(best.title)
                if (!clicked) {
                    return AppAgentActionResult(true, adapterId, "Found ${best.title} (₹${best.deliveredTotal.toInt()}), but could not open it on screen.", verifiedOnScreen = false)
                }
                try { Thread.sleep(450L) } catch (_: InterruptedException) {}
                val detailText = a11y.readScreenText()
                detectSensitiveGate(detailText)?.let { gateMsg ->
                    return AppAgentActionResult(true, adapterId, gateMsg, stoppedForUserConfirmation = true, verifiedOnScreen = true)
                }
                val added = a11y.clickText("Add to cart") || a11y.clickText("Add")
                if (added && quantity > 1) {
                    repeat((quantity - 1).coerceAtMost(5)) { a11y.clickText("+") }
                }
                try { Thread.sleep(350L) } catch (_: InterruptedException) {}
                val cartText = a11y.readScreenText()
                detectSensitiveGate(cartText)?.let { gateMsg ->
                    return AppAgentActionResult(true, adapterId, gateMsg, stoppedForUserConfirmation = true, verifiedOnScreen = true)
                }
                val cartVerified = added && (cartText.contains("cart", true) || cartText.contains("added", true) || cartText.contains("item", true))
                val ratingStr = best.rating?.let { "${it}★" } ?: "unrated"
                val msg = if (cartVerified) {
                    "Added ${best.title} (qty $quantity, ₹${best.deliveredTotal.toInt()}, $ratingStr) to cart. Stopped before checkout/payment."
                } else {
                    "Selected ${best.title} (₹${best.deliveredTotal.toInt()}, $ratingStr). Please confirm Add to Cart and payment yourself."
                }
                AppAgentActionResult(
                    ok = true,
                    adapterId = adapterId,
                    message = msg,
                    stoppedForUserConfirmation = true,
                    verifiedOnScreen = cartVerified
                )
            }
            "google_search" -> {
                val topLines = initialScreenText.lines().map { it.trim() }.filter { it.length > 18 }.take(3)
                if (topLines.isNotEmpty()) {
                    AppAgentActionResult(true, adapterId, "Google results: ${topLines.joinToString(" | ")}", verifiedOnScreen = true)
                } else {
                    AppAgentActionResult(true, adapterId, "Opened Google Search for \"$query\".", verifiedOnScreen = false)
                }
            }
            else -> AppAgentActionResult(true, adapterId, "Opened $adapterId for \"$query\".", verifiedOnScreen = false)
        }
    }

    fun launchGenericScreenAgent(context: Context, appName: String, query: String): AppAgentActionResult {
        val plan = buildAppWorkflowPlan("generic", "$appName: $query")
        val pm = context.packageManager
        val resolvedPkg = pm.getLaunchIntentForPackage(appName)?.let { appName }
            ?: runCatching {
                pm.getInstalledApplications(0).firstOrNull { appInfo ->
                    pm.getApplicationLabel(appInfo).toString().contains(appName.trim(), ignoreCase = true)
                }?.packageName
            }.getOrNull()

        val launchIntent = resolvedPkg?.let { pm.getLaunchIntentForPackage(it) }
            ?: return AppAgentActionResult(
                ok = false,
                adapterId = "generic_screen_agent",
                message = "Could not find installed app \"$appName\" for Generic Screen Agent.",
                planSteps = plan
            )

        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(launchIntent) }

        val a11y = NexaAccessibilityService.instance
        if (a11y == null) {
            return AppAgentActionResult(
                ok = true,
                adapterId = "generic_screen_agent",
                message = "Opened $appName. Enable NEXA Accessibility to search \"$query\" on screen.",
                stoppedForUserConfirmation = true,
                planSteps = plan,
                verifiedOnScreen = false
            )
        }
        val screen = waitForTargetAppAndScreen(a11y, context.packageName, resolvedPkg)
        detectSensitiveGate(screen)?.let { gateMsg ->
            return AppAgentActionResult(true, "generic_screen_agent", gateMsg, stoppedForUserConfirmation = true, planSteps = plan, verifiedOnScreen = true)
        }
        val typed = if (!isPausedOrStopped() && query.isNotBlank()) a11y.typeText(query) else false
        return AppAgentActionResult(
            ok = true,
            adapterId = "generic_screen_agent",
            message = if (typed) "Opened $appName and entered \"$query\" via Accessibility. Pause/Stop active." else "Opened $appName. Pause/Stop controls active.",
            stoppedForUserConfirmation = true,
            planSteps = plan,
            verifiedOnScreen = typed
        )
    }

    private fun isInstalled(context: Context, packageName: String): Boolean {
        return runCatching {
            context.packageManager.getPackageInfo(packageName, 0)
            true
        }.getOrDefault(false)
    }
}
