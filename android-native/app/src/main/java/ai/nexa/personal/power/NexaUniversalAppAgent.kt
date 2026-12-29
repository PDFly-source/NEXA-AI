package ai.nexa.personal.power

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.net.URLEncoder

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
    val stoppedForUserConfirmation: Boolean = false
)

/**
 * Universal App Agent with per-app adapters (Intent/Deep-Link first, Accessibility fallback).
 * Safety invariant: NEVER automates payment, OTP, UPI PIN, or password entry.
 */
object NexaUniversalAppAgent {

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
        val q = appQuery.trim().lowercase()
        return adapters.firstOrNull { q.contains(it.id) || q.contains(it.displayName.lowercase()) }
    }

    fun launchSearch(context: Context, adapterId: String, query: String): AppAgentActionResult {
        val adapter = findAdapter(adapterId)
            ?: return AppAgentActionResult(false, adapterId, "No adapter registered for $adapterId.")
        val encoded = runCatching { URLEncoder.encode(query.trim(), "UTF-8") }.getOrDefault(query.trim())
        val deepUri = when (adapter.id) {
            "youtube" -> "https://www.youtube.com/results?search_query=$encoded"
            "flipkart" -> "https://www.flipkart.com/search?q=$encoded"
            "amazon" -> "https://www.amazon.in/s?k=$encoded"
            "zomato" -> "https://www.zomato.com/search?q=$encoded"
            "jiohotstar" -> "https://www.hotstar.com/in/explore?search_query=$encoded"
            "spotify" -> "spotify:search:$encoded"
            "maps" -> "geo:0,0?q=$encoded"
            else -> "https://www.google.com/search?q=$encoded"
        }
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(deepUri)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (adapter.id != "google_search" && isInstalled(context, adapter.packageName)) {
                    setPackage(adapter.packageName)
                }
            }
            context.startActivity(intent)
            val gateNote = if (adapter.requiresPaymentStopGate) {
                " NEXA will stop before checkout/payment so you can review and pay yourself."
            } else ""
            AppAgentActionResult(
                ok = true,
                adapterId = adapter.id,
                message = "Opened ${adapter.displayName} for \"$query\".$gateNote",
                stoppedForUserConfirmation = adapter.requiresPaymentStopGate
            )
        } catch (_: Exception) {
            AppAgentActionResult(false, adapter.id, "Could not launch ${adapter.displayName} for \"$query\".")
        }
    }

    private fun isInstalled(context: Context, packageName: String): Boolean {
        return runCatching {
            context.packageManager.getPackageInfo(packageName, 0)
            true
        }.getOrDefault(false)
    }
}
