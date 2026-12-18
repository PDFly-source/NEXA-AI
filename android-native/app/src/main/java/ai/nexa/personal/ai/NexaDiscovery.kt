package ai.nexa.personal.ai

import android.net.Uri
import android.text.Html
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Provider-independent online discovery.
 *
 * Combines public web search and Wikimedia's public search endpoint. These are
 * discovery sources, not a guarantee of exhaustive coverage or verified truth.
 * No Google API, SDK, search URL or brand identity is used here.
 */
object NexaDiscovery {
    private val client = OkHttpClient.Builder()
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(9, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    // Do not follow redirects while extracting arbitrary public pages.
    private val pageClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(7, TimeUnit.SECONDS)
        .callTimeout(9, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    data class Hit(val title: String, val url: String, val snippet: String, val source: String)

    fun search(query: String, limit: Int = 8): List<Hit> {
        val q = query.trim().take(240)
        if (q.isBlank()) return emptyList()
        val max = limit.coerceIn(1, 12)
        val hits = ArrayList<Hit>()
        hits.addAll(searchDuckDuckGo(q, max))
        if (hits.size < max) hits.addAll(searchWikimedia(q, max - hits.size))
        return hits.distinctBy { canonical(it.url) }.take(max)
    }

    private fun searchDuckDuckGo(q: String, limit: Int): List<Hit> {
        val url = "https://html.duckduckgo.com/html/?q=" + URLEncoder.encode(q, "UTF-8")
        val request = Request.Builder().url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36")
            .header("Accept", "text/html,application/xhtml+xml")
            .build()
        val html = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            response.body?.string()?.take(1_500_000) ?: return emptyList()
        }
        if (html.contains("anomaly-modal", true)) return emptyList()

        val anchors = Regex("""<a\b[^>]*class=["'][^"']*result__a[^"']*["'][^>]*href=["']([^"']+)["'][^>]*>([\s\S]*?)</a>""", RegexOption.IGNORE_CASE)
        val snippets = Regex("""<(?:a|div|td)[^>]*class=["'][^"']*result__snippet[^"']*["'][^>]*>([\s\S]*?)</(?:a|div|td)>""", RegexOption.IGNORE_CASE)
        val snippetList = snippets.findAll(html).map { clean(it.groupValues[1]) }.toList()
        val output = ArrayList<Hit>()
        for ((index, match) in anchors.findAll(html).withIndex()) {
            if (output.size >= limit) break
            val raw = clean(match.groupValues[1])
            val href = try {
                Uri.parse(raw).getQueryParameter("uddg") ?: raw
            } catch (_: Exception) { raw }
            if (!href.startsWith("https://") && !href.startsWith("http://")) continue
            val title = clean(match.groupValues[2])
            if (title.isNotBlank()) output.add(Hit(title.take(180), href.take(1000), snippetList.getOrNull(index).orEmpty().take(420), "Web"))
        }
        return output
    }

    private fun searchWikimedia(q: String, limit: Int): List<Hit> {
        val url = "https://en.wikipedia.org/w/api.php?action=query&list=search&format=json&utf8=1&srlimit=${limit.coerceIn(1, 10)}&srsearch=" + URLEncoder.encode(q, "UTF-8")
        val request = Request.Builder().url(url)
            .header("User-Agent", "NEXA-PersonalAssistant/1.0 (Android; contact: owner)")
            .build()
        val payload = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            response.body?.string()?.take(700_000) ?: return emptyList()
        }
        val results = JSONObject(payload).optJSONObject("query")?.optJSONArray("search") ?: return emptyList()
        val output = ArrayList<Hit>()
        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            val title = item.optString("title").trim()
            if (title.isBlank()) continue
            val snippet = clean(item.optString("snippet"))
            val page = "https://en.wikipedia.org/wiki/" + Uri.encode(title.replace(' ', '_'))
            output.add(Hit(title.take(180), page, snippet.take(420), "Wikimedia"))
        }
        return output
    }

    /** Fetches a public HTTPS page and extracts readable text for source-grounded research. */
    fun openPage(rawUrl: String, maxChars: Int = 7000): String {
        val parsed = try { Uri.parse(rawUrl.trim()) } catch (_: Exception) { return "Invalid page URL." }
        val host = parsed.host?.lowercase().orEmpty()
        val ipLiteral = host.contains(":") || host.matches(Regex("^[0-9.]+$"))
        if (parsed.scheme != "https" || host.isBlank() || ipLiteral ||
            host == "localhost" || host.endsWith(".local") || host.endsWith(".internal") || host.endsWith(".localhost") ||
            host == "127.0.0.1" || host == "::1" ||
            host.startsWith("10.") || host.startsWith("192.168.") ||
            host.startsWith("169.254.") || host.startsWith("172.16.") ||
            host.startsWith("172.17.") || host.startsWith("172.18.") ||
            host.startsWith("172.19.") || host.startsWith("172.2") ||
            host.startsWith("172.30.") || host.startsWith("172.31.")
        ) return "Only public HTTPS pages can be opened."
        return try {
            val request = Request.Builder().url(rawUrl).header("User-Agent", "NEXA-PersonalAssistant/1.0")
                .header("Accept", "text/html,text/plain,application/xhtml+xml").build()
            pageClient.newCall(request).execute().use { response ->
                if (response.isRedirect) return "This page redirected; open the destination shown by the source instead."
                if (!response.isSuccessful) return "Page request failed with HTTP ${response.code}."
                val type = response.header("Content-Type").orEmpty()
                if (!type.contains("text/html") && !type.contains("text/plain") && !type.contains("xml"))
                    return "This page is not readable text."
                val body = response.body?.string()?.take(1_500_000).orEmpty()
                val title = Regex("""<title[^>]*>([\\s\\S]*?)</title>""", RegexOption.IGNORE_CASE)
                    .find(body)?.groupValues?.get(1)?.let { clean(it) }.orEmpty()
                val readable = body
                    .replace(Regex("""<(script|style|noscript|svg)[^>]*>[\\s\\S]*?</\\1>""", RegexOption.IGNORE_CASE), " ")
                    .replace(Regex("""</(p|div|article|section|h[1-6]|li|br|tr)>""", RegexOption.IGNORE_CASE), "\\n")
                    .replace(Regex("""<[^>]+>"""), " ")
                    .let { clean(it) }
                buildString {
                    append("Source: ").append(rawUrl).append("\\n")
                    if (title.isNotBlank()) append("Title: ").append(title).append("\\n")
                    append("Extracted page text (not independently verified):\\n")
                    append(readable.take(maxChars.coerceIn(500, 9000)))
                }
            }
        } catch (e: Exception) {
            "Could not read this page: ${e.javaClass.simpleName}."
        }
    }

    private fun canonical(url: String): String = url.substringBefore('#').trimEnd('/')

    private fun clean(value: String): String = Html.fromHtml(
        value.replace(Regex("""<script[\s\S]*?</script>""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""<[^>]+>"""), " "),
        Html.FROM_HTML_MODE_LEGACY
    ).toString().replace(Regex("""\s+"""), " ").trim()
}
