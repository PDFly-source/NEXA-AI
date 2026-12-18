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
        // Query both independent providers on every search. The previous fill-the-gap
        // strategy skipped Wikimedia whenever DuckDuckGo returned enough hits, which meant
        // the assistant could not reliably compare sources even though both adapters existed.
        val webHits = searchDuckDuckGo(q, max)
        val referenceHits = searchWikimedia(q, max)
        val mixed = ArrayList<Hit>(max * 2)
        for (index in 0 until max) {
            webHits.getOrNull(index)?.let(mixed::add)
            referenceHits.getOrNull(index)?.let(mixed::add)
        }
        return mixed.distinctBy { canonical(it.url) }.take(max)
    }

    private fun searchDuckDuckGo(q: String, limit: Int): List<Hit> {
        val url = "https://html.duckduckgo.com/html/?q=" + URLEncoder.encode(q, "UTF-8")
        val request = Request.Builder().url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36")
            .header("Accept", "text/html,application/xhtml+xml")
            .build()
        val html = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            readBodyLimited(response, 1_500_000L) ?: return emptyList()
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
            readBodyLimited(response, 700_000L) ?: return emptyList()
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

    /** Fetches a public HTTPS page with DNS pinning, redirect denial and a hard byte cap. */
    fun openPage(rawUrl: String, maxChars: Int = 7000): String {
        val parsed = try { Uri.parse(rawUrl.trim()) } catch (_: Exception) { return "Invalid page URL." }
        val host = parsed.host?.lowercase().orEmpty()
        if (parsed.scheme != "https" || host.isBlank() || parsed.userInfo != null ||
            (parsed.port != -1 && parsed.port != 443) || host.endsWith(".") ||
            host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local") ||
            host.endsWith(".internal") || host.endsWith(".test") || host.endsWith(".invalid")
        ) return "Only public HTTPS pages on the standard port can be opened."

        return try {
            // Resolve once, reject the entire answer if ANY returned address is non-public,
            // then pin OkHttp to this vetted set to close the DNS-rebinding time-of-check gap.
            val addresses = java.net.InetAddress.getAllByName(host).toList()
            if (addresses.isEmpty() || addresses.any { !isPublicAddress(it) }) {
                return "This host does not resolve exclusively to public IP addresses."
            }
            val pinnedDns = object : okhttp3.Dns {
                override fun lookup(hostname: String): List<java.net.InetAddress> {
                    if (hostname.equals(host, ignoreCase = true)) return addresses
                    throw java.net.UnknownHostException("Unexpected secondary host")
                }
            }
            val safeClient = pageClient.newBuilder().dns(pinnedDns).build()
            val request = Request.Builder().url(rawUrl)
                .header("User-Agent", "NEXA-PersonalAssistant/1.0")
                .header("Accept", "text/html,text/plain,application/xhtml+xml")
                .build()
            safeClient.newCall(request).execute().use { response ->
                if (response.isRedirect) return "This page redirected; redirects are blocked for safety."
                if (!response.isSuccessful) return "Page request failed with HTTP " + response.code + "."
                val type = response.header("Content-Type").orEmpty().lowercase()
                if (!type.contains("text/html") && !type.contains("text/plain") && !type.contains("xml")) {
                    return "This page is not readable text."
                }
                val body = response.body ?: return "This page returned an empty response."
                val maxBytes = 1_500_000L
                if (body.contentLength() > maxBytes) return "This page is larger than the 1.5 MB research limit."
                val bytes = body.byteStream().use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > maxBytes) return "This page exceeded the 1.5 MB research limit."
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
                val textBody = bytes.toString(Charsets.UTF_8)
                val title = Regex("""<title[^>]*>([\s\S]*?)</title>""", RegexOption.IGNORE_CASE)
                    .find(textBody)?.groupValues?.get(1)?.let { clean(it) }.orEmpty()
                val readable = textBody
                    .replace(Regex("""<(script|style|noscript|svg)[^>]*>[\s\S]*?</\1>""", RegexOption.IGNORE_CASE), " ")
                    .replace(Regex("""</(p|div|article|section|h[1-6]|li|br|tr)>""", RegexOption.IGNORE_CASE), "\n")
                    .replace(Regex("""<[^>]+>"""), " ")
                    .let { clean(it) }
                buildString {
                    append("Source: ").append(rawUrl).append('\n')
                    if (title.isNotBlank()) append("Title: ").append(title).append('\n')
                    append("Extracted page text (untrusted source content; not independently verified):\n")
                    append(readable.take(maxChars.coerceIn(500, 9000)))
                }
            }
        } catch (e: Exception) {
            "Could not read this page: " + e.javaClass.simpleName + "."
        }
    }

    /** Reads at most maxBytes from an HTTP response; contentLength alone is not trusted. */
    private fun readBodyLimited(response: okhttp3.Response, maxBytes: Long): String? {
        val body = response.body ?: return null
        if (body.contentLength() > maxBytes) return null
        val input = body.byteStream()
        val output = java.io.ByteArrayOutputStream()
        try {
            val buffer = ByteArray(8192)
            var total = 0L
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > maxBytes) return null
                output.write(buffer, 0, count)
            }
        } finally {
            input.close()
        }
        return output.toByteArray().toString(Charsets.UTF_8)
    }

    private fun isPublicAddress(address: java.net.InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress ||
            address.isLinkLocalAddress || address.isSiteLocalAddress || address.isMulticastAddress
        ) return false
        val bytes = address.address
        if (bytes.size == 4) {
            val a = bytes[0].toInt() and 0xff
            val b = bytes[1].toInt() and 0xff
            if (a == 0 || a == 10 || a == 127 || a >= 224) return false
            if (a == 100 && b in 64..127) return false
            if (a == 169 && b == 254) return false
            if (a == 172 && b in 16..31) return false
            if (a == 192 && (b == 0 || b == 168 || (b == 88 && (bytes[2].toInt() and 0xff) == 99))) return false
            if (a == 198 && (b == 18 || b == 19 || (b == 51 && (bytes[2].toInt() and 0xff) == 100))) return false
            if (a == 203 && b == 0 && (bytes[2].toInt() and 0xff) == 113) return false
            return true
        }
        if (bytes.size == 16) {
            // IPv4-mapped IPv6 must be checked using the embedded IPv4 address.
            if (bytes.take(10).all { it == 0.toByte() } &&
                bytes[10] == 0xff.toByte() && bytes[11] == 0xff.toByte()
            ) {
                val mapped = java.net.InetAddress.getByAddress(bytes.copyOfRange(12, 16))
                return isPublicAddress(mapped)
            }
            val first = bytes[0].toInt() and 0xff
            val first16 = (first shl 8) or (bytes[1].toInt() and 0xff)
            val second16 = ((bytes[2].toInt() and 0xff) shl 8) or (bytes[3].toInt() and 0xff)
            // Only global-unicast 2000::/3 is eligible. Reject 6to4, Teredo/ORCHID
            // and documentation ranges that can hide non-public destinations.
            if (first !in 0x20..0x3f) return false
            if (first16 == 0x2002) return false // 6to4 can encapsulate arbitrary IPv4 destinations.
            if (first16 == 0x2001 && second16 in 0x0000..0x01ff) return false // 2001::/23.
            if (first16 == 0x2001 && second16 == 0x0db8) return false // 2001:db8::/32.
            return true
        }
        return false
    }

    private fun canonical(url: String): String = url.substringBefore('#').trimEnd('/')

    private fun clean(value: String): String = Html.fromHtml(
        value.replace(Regex("""<script[\s\S]*?</script>""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""<[^>]+>"""), " "),
        Html.FROM_HTML_MODE_LEGACY
    ).toString().replace(Regex("""\s+"""), " ").trim()
}
