package ai.nexa.personal.ai

import android.net.Uri
import android.text.Html
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Provider-independent web discovery for NEXA.
 *
 * Uses a public no-JavaScript search endpoint, not Google APIs or Google SDKs.
 * Search availability/rate limits are controlled by the upstream public service.
 */
object NexaDiscovery {
    private val client = OkHttpClient.Builder()
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(9, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    data class Hit(val title: String, val url: String, val snippet: String)

    fun search(query: String, limit: Int = 6): List<Hit> {
        val q = query.trim().take(240)
        if (q.isBlank()) return emptyList()
        val url = "https://html.duckduckgo.com/html/?q=" + URLEncoder.encode(q, "UTF-8")
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36")
            .header("Accept", "text/html,application/xhtml+xml")
            .build()
        val html = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            response.body?.string()?.take(1_500_000) ?: return emptyList()
        }
        if (html.contains("anomaly-modal", true) || html.contains("botnet", true)) return emptyList()

        val anchors = Regex("""<a\\b[^>]*class=["'][^"']*result__a[^"']*["'][^>]*href=["']([^"']+)["'][^>]*>([\\s\\S]*?)</a>""", RegexOption.IGNORE_CASE)
        val snippets = Regex("""<(?:a|div|td)[^>]*class=["'][^"']*result__snippet[^"']*["'][^>]*>([\\s\\S]*?)</(?:a|div|td)>""", RegexOption.IGNORE_CASE)
        val snippetList = snippets.findAll(html).map { clean(it.groupValues[1]) }.toList()
        val output = ArrayList<Hit>()
        for ((index, match) in anchors.findAll(html).withIndex()) {
            if (output.size >= limit.coerceIn(1, 8)) break
            val rawHref = clean(match.groupValues[1])
            val href = try {
                val parsed = Uri.parse(rawHref)
                parsed.getQueryParameter("uddg") ?: rawHref
            } catch (_: Exception) { rawHref }
            if (!href.startsWith("https://") && !href.startsWith("http://")) continue
            val title = clean(match.groupValues[2])
            if (title.isBlank()) continue
            output.add(Hit(title.take(180), href.take(1000), snippetList.getOrNull(index).orEmpty().take(420)))
        }
        return output.distinctBy { it.url }
    }

    private fun clean(value: String): String = Html.fromHtml(
        value.replace(Regex("<script[\\s\\S]*?</script>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("<[^>]+>"), " "),
        Html.FROM_HTML_MODE_LEGACY
    ).toString().replace(Regex("\\s+"), " ").trim()
}
