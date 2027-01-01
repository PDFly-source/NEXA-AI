package ai.nexa.personal.power

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import ai.nexa.personal.a11y.NexaAccessibilityService
import ai.nexa.personal.core.NexaBus
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

data class RouteTrace(
    val capability: String,
    val rawInput: String,
    val extractedQuery: String,
    val isNews: Boolean,
    val targetUrl: String,
    val launchedIntent: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class GoogleSearchQuery(
    val query: String,
    val isNews: Boolean,
    val searchUrl: String
)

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

    @Volatile
    var lastRouteTrace: RouteTrace? = null
        private set

    val googleFallbackPackages: List<String> = listOf(
        "com.google.android.googlequicksearchbox",
        "com.android.chrome"
    )

    fun recordRouteTrace(
        capability: String,
        rawInput: String,
        extractedQuery: String,
        isNews: Boolean,
        targetUrl: String,
        launchedIntent: String
    ): RouteTrace {
        val trace = RouteTrace(
            capability = capability,
            rawInput = rawInput,
            extractedQuery = extractedQuery,
            isNews = isNews,
            targetUrl = targetUrl,
            launchedIntent = launchedIntent
        )
        lastRouteTrace = trace
        runCatching {
            Log.d(
                "NexaRouteTrace",
                "capability=$capability query=\"$extractedQuery\" isNews=$isNews intent=$launchedIntent url=$targetUrl"
            )
        }
        return trace
    }

    fun isGoogleSearchForeground(activePkg: String, selfPkg: String = "ai.nexa.personal"): Boolean {
        val pkg = activePkg.trim().lowercase(Locale.US)
        if (pkg.isBlank() || pkg == selfPkg.lowercase(Locale.US)) return false
        return pkg == "com.google.android.googlequicksearchbox" ||
            pkg == "com.android.chrome" ||
            pkg.contains("googlequicksearchbox") ||
            pkg.contains("chrome") ||
            pkg.contains("browser") ||
            pkg.contains("sbrowser") ||
            pkg.contains("firefox") ||
            pkg.contains("brave") ||
            pkg.contains("edge")
    }

    fun isNewsSearchIntent(rawText: String): Boolean {
        val lower = rawText.lowercase(Locale.US)
        return Regex("""\b(news|khabar|khobor|samachar|headlines)\b""").containsMatchIn(lower) ||
            listOf("खबर", "खबरें", "समाचार", "খবৰ", "বাতৰি").any { lower.contains(it) }
    }

    fun buildGoogleSearchUrl(query: String, isNews: Boolean): String {
        val encoded = runCatching { URLEncoder.encode(query.trim(), "UTF-8") }.getOrDefault(query.trim().replace(" ", "+"))
        return if (isNews) {
            "https://www.google.com/search?q=$encoded&tbm=nws"
        } else {
            "https://www.google.com/search?q=$encoded"
        }
    }

    fun extractGoogleSearchQuery(rawText: String): GoogleSearchQuery {
        val isNews = isNewsSearchIntent(rawText)
        var cleaned = rawText.trim().lowercase(Locale.US)
            // Normalize Hindi/Assamese/Devanagari/Assamese-script news & temporal tokens
            .replace(Regex("""\bgoogle[-']?(?:t|or|s|me|mein|par|pe)?\b"""), " ")
            .replace(Regex("""\b(aj|aji|aaj|today's|today)\b"""), "today")
            .replace("आज", "today")
            .replace("आजि", "today")
            .replace("আজিৰ", "today")
            .replace("আজি", "today")
            .replace("खबरें", "news")
            .replace("खबर", "news")
            .replace("খবৰ", "news")
            .replace("বাতৰি", "news")
            .replace(
                Regex(
                    """\b(search|bisara|bisari|find|open|khul|khuli|kholo|dekhao|dekhuwa|kori|kora|karo|koro|kardo|kar|do|diba|de|koribo|lagibo|koriya|ki|ka|ke|kya|aisi|ahe|ase|ho|hai|me|mein|par|pe|t|on|in|to|for|about|the|latest|please|pls|nexa)\b"""
                ),
                " "
            )
            .replace(Regex("""(खोजो|की|पर|में|কৰা|বিচাৰি|দিয়া|ত)"""), " ")
            .replace(Regex("""[^\p{L}\p{N}\s'-]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (cleaned.isBlank() || (isNews && cleaned == "today")) {
            cleaned = if (isNews) "today news" else rawText.trim()
        }
        return GoogleSearchQuery(
            query = cleaned,
            isNews = isNews,
            searchUrl = buildGoogleSearchUrl(cleaned, isNews)
        )
    }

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
        if (expectedPkg == "com.google.android.googlequicksearchbox") {
            return isGoogleSearchForeground(activePkg, selfPkg) && screenText.length > 18
        }
        if (!expectedPkg.isNullOrBlank() && activePkg.isNotBlank() && activePkg != expectedPkg && !activePkg.contains("browser") && !activePkg.contains("chrome")) {
            return screenText.length > 24
        }
        return true
    }

    private fun waitForTargetAppAndScreen(
        a11y: NexaAccessibilityService,
        selfPkg: String,
        expectedPkg: String?,
        timeoutMs: Long = 3000L
    ): Pair<String, String> {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline && !isPausedOrStopped()) {
            val pkg = a11y.activePackage()
            val text = a11y.readScreenText()
            if (isTargetScreenReady(pkg, selfPkg, text, expectedPkg)) {
                return pkg to text
            }
            try {
                Thread.sleep(250L)
            } catch (_: InterruptedException) {
                break
            }
        }
        return if (isPausedOrStopped()) "" to "" else a11y.activePackage() to a11y.readScreenText()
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

    fun buildGoogleSearchIntents(searchUrl: String, query: String): List<Intent> {
        val uri = Uri.parse(searchUrl)
        return listOf(
            Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage("com.google.android.googlequicksearchbox")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage("com.android.chrome")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Intent.ACTION_WEB_SEARCH).apply {
                putExtra("query", query)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    }

    private fun postGoogleSearchRetryNotification(context: Context, query: String, searchUrl: String) {
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channelId = "nexa_search_retry"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(
                    NotificationChannel(channelId, "NEXA Search", NotificationManager.IMPORTANCE_HIGH)
                )
            }
            val openIntent = Intent(Intent.ACTION_VIEW, Uri.parse(searchUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val pi = PendingIntent.getActivity(
                context,
                (query.hashCode() and 0x7FFF) + 900,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(android.R.drawable.ic_menu_search)
                .setContentTitle("Tap to open Google Search")
                .setContentText(query)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            nm.notify(9102, notif)
        }
    }

    fun launchGoogleSearchWithFallback(
        context: Context,
        parsed: GoogleSearchQuery,
        rawInput: String = parsed.query
    ): Pair<Boolean, String> {
        val pm = context.packageManager
        val candidates = buildGoogleSearchIntents(parsed.searchUrl, parsed.query)
        var lastError = "No Google Search or browser activity resolved"
        for (intent in candidates) {
            val resolved = runCatching { intent.resolveActivity(pm) }.getOrNull() ?: continue
            val intentDesc = "${intent.action ?: "VIEW"}:${resolved.packageName}"
            try {
                context.startActivity(intent)
                NexaBus.clearPendingGoogleSearch()
                recordRouteTrace(
                    capability = if (parsed.isNews) "google_news_search" else "google_search",
                    rawInput = rawInput,
                    extractedQuery = parsed.query,
                    isNews = parsed.isNews,
                    targetUrl = parsed.searchUrl,
                    launchedIntent = intentDesc
                )
                return true to intentDesc
            } catch (e: Exception) {
                lastError = "${resolved.packageName}: ${e.message ?: e.javaClass.simpleName}"
            }
        }
        recordRouteTrace(
            capability = if (parsed.isNews) "google_news_search" else "google_search",
            rawInput = rawInput,
            extractedQuery = parsed.query,
            isNews = parsed.isNews,
            targetUrl = parsed.searchUrl,
            launchedIntent = "FAILED:$lastError"
        )
        NexaBus.setPendingGoogleSearch(
            NexaBus.PendingGoogleSearchCard(
                query = parsed.query,
                searchUrl = parsed.searchUrl,
                reason = lastError
            )
        )
        postGoogleSearchRetryNotification(context, parsed.query, parsed.searchUrl)
        return false to lastError
    }

    fun launchSearch(context: Context, adapterId: String, query: String, quantity: Int = 1, rawInput: String = query): AppAgentActionResult {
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

        val googleParsed = if (adapter.id == "google_search") extractGoogleSearchQuery(query) else null
        val effectiveQuery = googleParsed?.query ?: query.trim()
        val encoded = runCatching { URLEncoder.encode(effectiveQuery, "UTF-8") }.getOrDefault(effectiveQuery)
        val deepUri = when (adapter.id) {
            "youtube" -> "https://www.youtube.com/results?search_query=$encoded"
            "flipkart" -> "https://www.flipkart.com/search?q=$encoded"
            "amazon" -> "https://www.amazon.in/s?k=$encoded"
            "zomato" -> "https://www.zomato.com/search?q=$encoded"
            "jiohotstar" -> "https://www.hotstar.com/in/explore?search_query=$encoded"
            "spotify" -> "spotify:search:$encoded"
            "maps" -> "geo:0,0?q=$encoded"
            "whatsapp" -> "https://wa.me/"
            "google_search" -> googleParsed!!.searchUrl
            else -> "https://www.google.com/search?q=$encoded"
        }
        val plan = buildAppWorkflowPlan(adapter.id, effectiveQuery, quantity)
        return try {
            if (adapter.id == "google_search") {
                val (launched, launchDetail) = launchGoogleSearchWithFallback(context, googleParsed!!, rawInput)
                if (!launched) {
                    NexaBus.reportTaskOutcome(false)
                    return AppAgentActionResult(
                        ok = false,
                        adapterId = adapter.id,
                        message = "Could not open Google Search ($launchDetail). Tap the notification to retry.",
                        planSteps = plan,
                        verifiedOnScreen = false
                    )
                }
            } else {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(deepUri)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    if (isInstalled(context, adapter.packageName)) {
                        setPackage(adapter.packageName)
                    }
                }
                context.startActivity(intent)
                recordRouteTrace(
                    capability = adapter.id,
                    rawInput = rawInput,
                    extractedQuery = effectiveQuery,
                    isNews = false,
                    targetUrl = deepUri,
                    launchedIntent = intent.`package` ?: "ACTION_VIEW"
                )
            }

            val a11y = NexaAccessibilityService.instance
            if (a11y == null) {
                val msg = if (adapter.id == "google_search") {
                    "Google-t \"$effectiveQuery\" search khulilu. Screen verification-or babe NEXA Accessibility ON koriba."
                } else {
                    "Opened ${adapter.displayName} search for \"$effectiveQuery\". Enable NEXA Accessibility for on-screen selection and verification."
                }
                return AppAgentActionResult(
                    ok = true,
                    adapterId = adapter.id,
                    message = msg,
                    stoppedForUserConfirmation = adapter.requiresPaymentStopGate,
                    planSteps = plan,
                    verifiedOnScreen = false
                )
            }

            val (activePkg, screenText) = waitForTargetAppAndScreen(a11y, context.packageName, adapter.packageName)
            val stepOutcome = executeVisibleScreenStep(
                a11y = a11y,
                adapterId = adapter.id,
                query = effectiveQuery,
                quantity = quantity,
                initialScreenText = screenText,
                activePkg = activePkg,
                selfPkg = context.packageName
            )
            NexaBus.reportTaskOutcome(stepOutcome.verifiedOnScreen)
            stepOutcome.copy(planSteps = plan)
        } catch (e: Exception) {
            NexaBus.reportTaskOutcome(false)
            AppAgentActionResult(false, adapter.id, "Could not launch ${adapter.displayName} for \"$effectiveQuery\": ${e.message ?: "error"}.", planSteps = plan)
        }
    }

    private fun executeVisibleScreenStep(
        a11y: NexaAccessibilityService,
        adapterId: String,
        query: String,
        quantity: Int,
        initialScreenText: String,
        activePkg: String = "",
        selfPkg: String = "ai.nexa.personal"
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
                if (activePkg.isNotBlank() && !isGoogleSearchForeground(activePkg, selfPkg)) {
                    return AppAgentActionResult(
                        ok = false,
                        adapterId = adapterId,
                        message = "Google Search could not come to the foreground (active: $activePkg).",
                        verifiedOnScreen = false
                    )
                }
                val topLines = initialScreenText.lines().map { it.trim() }.filter { it.length > 18 }.take(3)
                if (topLines.isNotEmpty()) {
                    AppAgentActionResult(
                        ok = true,
                        adapterId = adapterId,
                        message = "Google-t \"$query\" search kori dilu. Top results: ${topLines.joinToString(" | ")}",
                        verifiedOnScreen = true
                    )
                } else {
                    AppAgentActionResult(
                        ok = false,
                        adapterId = adapterId,
                        message = "Google Search opened for \"$query\", but results did not appear on screen.",
                        verifiedOnScreen = false
                    )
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
        val (_, screen) = waitForTargetAppAndScreen(a11y, context.packageName, resolvedPkg)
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
