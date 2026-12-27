package ai.nexa.personal.plugins

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import ai.nexa.personal.ai.NexaAiClient
import ai.nexa.personal.ai.NexaDns
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.service.NexaAlarmEngine
import ai.nexa.personal.service.NexaRecurrence
import ai.nexa.personal.service.NexaReminderStyle
import ai.nexa.personal.service.NexaReminderTimeCalculator
import ai.nexa.personal.service.NexaScheduleKind
import ai.nexa.personal.service.NexaScheduledItem
import ai.nexa.personal.service.ScheduleResult
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Calendar
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Free, zero-mandatory-key HTTPS providers and pure-JVM parsers for NEXA ONE v1.1.5 plugins.
 *
 * Security & honesty invariants:
 * - Zero hardcoded API secrets, zero paid fallbacks, zero fabricated live data.
 * - Offline / HTTP / DNS / parse errors always return truthful failure results.
 * - External webpage/RSS/ICS/JSON strings are treated strictly as untrusted display data.
 * - Pure parser functions are separated so JVM unit tests verify them deterministically offline.
 */
object NexaLiveProviders {

    private const val USER_AGENT = "NEXA-ONE/1.1.5 (Android; native)"

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .callTimeout(18, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .dns(NexaDns.ipv4First)
            .build()
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    fun isNetworkAvailable(context: Context): Boolean = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(false)

    private fun getText(url: String): Pair<Int, String> {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json, application/xml, text/calendar, text/plain, */*")
            .get()
            .build()
        return httpClient.newCall(req).execute().use { resp ->
            resp.code to (resp.body?.string().orEmpty())
        }
    }

    private fun checkOnlineOrFail(context: Context, providerName: String): NexaPluginResult? {
        if (!isNetworkAvailable(context)) {
            return NexaPluginResult(
                success = false,
                errorCode = "OFFLINE",
                message = "No internet connection. Connect to Wi-Fi or mobile data to query $providerName."
            )
        }
        return null
    }

    // ------------------------------------------------------------------ 1. Weather (Open-Meteo)

    fun wmoWeatherLabel(code: Int): String = when (code) {
        0 -> "Clear sky"
        1 -> "Mainly clear"
        2 -> "Partly cloudy"
        3 -> "Overcast"
        45, 48 -> "Fog"
        51, 53, 55 -> "Drizzle"
        56, 57 -> "Freezing drizzle"
        61, 63, 65 -> "Rain"
        66, 67 -> "Freezing rain"
        71, 73, 75, 77 -> "Snow"
        80, 81, 82 -> "Rain showers"
        85, 86 -> "Snow showers"
        95 -> "Thunderstorm"
        96, 99 -> "Thunderstorm with hail"
        else -> "Condition code $code"
    }

    fun parseOpenMeteoForecast(city: String, country: String, json: String): NexaPluginResult {
        val root = runCatching { JSONObject(json) }.getOrNull()
            ?: return NexaPluginResult(false, errorCode = "PARSE_ERROR", message = "Invalid weather response JSON.")
        val current = root.optJSONObject("current")
            ?: return NexaPluginResult(false, errorCode = "MISSING_DATA", message = "Weather response missing current conditions.")
        val temp = current.optDouble("temperature_2m", Double.NaN)
        val feels = current.optDouble("apparent_temperature", Double.NaN)
        val humidity = current.optInt("relative_humidity_2m", -1)
        val wind = current.optDouble("wind_speed_10m", Double.NaN)
        val code = current.optInt("weather_code", -1)
        val condition = wmoWeatherLabel(code)

        val daily = root.optJSONObject("daily")
        val dates = daily?.optJSONArray("time")
        val highs = daily?.optJSONArray("temperature_2m_max")
        val lows = daily?.optJSONArray("temperature_2m_min")
        val precip = daily?.optJSONArray("precipitation_probability_max")
        val forecastLine = buildString {
            if (dates != null && highs != null && lows != null) {
                val n = minOf(3, dates.length(), highs.length(), lows.length())
                for (i in 0 until n) {
                    if (isNotEmpty()) append(" | ")
                    append("${dates.optString(i)}: ${lows.optDouble(i)}–${highs.optDouble(i)}°C")
                    val p = precip?.optInt(i, -1) ?: -1
                    if (p >= 0) append(" (${p}% rain)")
                }
            }
        }
        val placeLabel = listOf(city, country).filter { it.isNotBlank() }.joinToString(", ")
        val summary = buildString {
            append("$placeLabel: ${if (temp.isFinite()) "$temp°C" else "N/A"} ($condition)")
            if (feels.isFinite()) append(", feels ${feels}°C")
            if (humidity >= 0) append(", humidity ${humidity}%")
            if (wind.isFinite()) append(", wind ${wind} km/h")
            if (forecastLine.isNotBlank()) append("\nForecast: $forecastLine")
            append("\nSource: Open-Meteo")
        }
        return NexaPluginResult(
            success = true,
            data = mapOf(
                "place" to placeLabel,
                "temperatureC" to "$temp",
                "condition" to condition,
                "humidity" to "$humidity",
                "provider" to "Open-Meteo"
            ),
            message = summary
        )
    }

    fun fetchWeather(context: Context, input: String): NexaPluginResult {
        val city = input.trim().ifBlank { "Guwahati" }
        checkOnlineOrFail(context, "Open-Meteo Weather")?.let { return it }
        return runCatching {
            val (geoCode, geoBody) = getText("https://geocoding-api.open-meteo.com/v1/search?name=${enc(city)}&count=1&format=json")
            if (geoCode !in 200..299) {
                return@runCatching NexaPluginResult(false, errorCode = "HTTP_$geoCode", message = "Open-Meteo geocoding failed (HTTP $geoCode).")
            }
            val results = JSONObject(geoBody).optJSONArray("results")
            if (results == null || results.length() == 0) {
                return@runCatching NexaPluginResult(false, errorCode = "PLACE_NOT_FOUND", message = "Location '$city' was not found.")
            }
            val place = results.getJSONObject(0)
            val lat = place.getDouble("latitude")
            val lon = place.getDouble("longitude")
            val name = place.optString("name", city)
            val country = place.optString("country_code", "")
            val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                "&current=temperature_2m,relative_humidity_2m,apparent_temperature,wind_speed_10m,weather_code" +
                "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max&timezone=auto&forecast_days=3"
            val (wxCode, wxBody) = getText(url)
            if (wxCode !in 200..299) {
                return@runCatching NexaPluginResult(false, errorCode = "HTTP_$wxCode", message = "Open-Meteo forecast failed (HTTP $wxCode).")
            }
            parseOpenMeteoForecast(name, country, wxBody)
        }.getOrElse { err ->
            NexaPluginResult(false, errorCode = "NETWORK_ERROR", message = "Weather lookup failed: ${err.localizedMessage ?: "network error"}")
        }
    }

    // ------------------------------------------------------------------ 2. Currency (Frankfurter ECB + open.er-api fallback)

    fun parseCurrencyQuery(input: String): Triple<Double, String, String>? {
        val parts = input.trim().uppercase(Locale.US).split(Regex("\\s+")).filter { it.isNotBlank() }
        if (parts.size < 3) return null
        val amount = parts[0].toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: return null
        val from = parts[1].takeIf { it.matches(Regex("^[A-Z]{3}$")) } ?: return null
        val to = if (parts.size >= 4 && parts[2] == "TO") parts[3] else parts[2]
        if (!to.matches(Regex("^[A-Z]{3}$"))) return null
        return Triple(amount, from, to)
    }

    fun parseFrankfurterJson(amount: Double, from: String, to: String, json: String): NexaPluginResult? {
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val rates = obj.optJSONObject("rates") ?: return null
        if (!rates.has(to)) return null
        val converted = rates.optDouble(to, Double.NaN)
        if (!converted.isFinite()) return null
        val date = obj.optString("date", "")
        val unitRate = converted / amount
        return NexaPluginResult(
            success = true,
            data = mapOf(
                "amount" to "$amount",
                "from" to from,
                "to" to to,
                "converted" to String.format(Locale.US, "%.4f", converted),
                "rate" to String.format(Locale.US, "%.6f", unitRate),
                "date" to date,
                "provider" to "Frankfurter (ECB)"
            ),
            message = String.format(
                Locale.US,
                "%.2f %s = %.2f %s (1 %s = %.4f %s, %s · ECB/Frankfurter)",
                amount, from, converted, to, from, unitRate, to, date
            )
        )
    }

    fun parseErApiJson(amount: Double, from: String, to: String, json: String): NexaPluginResult? {
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return null
        if (obj.optString("result") != "success") return null
        val rates = obj.optJSONObject("rates") ?: return null
        if (!rates.has(to)) return null
        val unitRate = rates.optDouble(to, Double.NaN)
        if (!unitRate.isFinite()) return null
        val converted = amount * unitRate
        val updated = obj.optString("time_last_update_utc", "").take(16)
        return NexaPluginResult(
            success = true,
            data = mapOf(
                "amount" to "$amount",
                "from" to from,
                "to" to to,
                "converted" to String.format(Locale.US, "%.4f", converted),
                "rate" to String.format(Locale.US, "%.6f", unitRate),
                "date" to updated,
                "provider" to "open.er-api.com"
            ),
            message = String.format(
                Locale.US,
                "%.2f %s = %.2f %s (1 %s = %.4f %s, %s · open.er-api.com)",
                amount, from, converted, to, from, unitRate, to, updated
            )
        )
    }

    fun fetchCurrency(context: Context, input: String): NexaPluginResult {
        val parsed = parseCurrencyQuery(input)
            ?: return NexaPluginResult(false, errorCode = "INVALID_FORMAT", message = "Format: <amount> <FROM> <TO> (e.g. 100 USD INR)")
        val (amount, from, to) = parsed
        if (from == to) {
            return NexaPluginResult(true, mapOf("converted" to "$amount", "rate" to "1.0"), message = "$amount $from = $amount $to (same currency)")
        }
        checkOnlineOrFail(context, "exchange-rate API")?.let { return it }
        return runCatching {
            val (code, body) = getText("https://api.frankfurter.dev/v1/latest?amount=$amount&from=$from&to=$to")
            if (code in 200..299) {
                parseFrankfurterJson(amount, from, to, body)?.let { return@runCatching it }
            }
            val (fbCode, fbBody) = getText("https://open.er-api.com/v6/latest/$from")
            if (fbCode in 200..299) {
                parseErApiJson(amount, from, to, fbBody)?.let { return@runCatching it }
            }
            NexaPluginResult(false, errorCode = "RATE_UNAVAILABLE", message = "Live exchange rate unavailable for $from → $to (HTTP $code / $fbCode).")
        }.getOrElse { err ->
            NexaPluginResult(false, errorCode = "NETWORK_ERROR", message = "Currency lookup failed: ${err.localizedMessage ?: "network error"}")
        }
    }

    // ------------------------------------------------------------------ 3. News (Google News RSS)

    private fun decodeXmlEntities(raw: String): String = raw
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")

    fun parseGoogleNewsRss(xml: String, maxItems: Int = 5): NexaPluginResult {
        val itemRegex = Regex("<item>(.*?)</item>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val titleRegex = Regex("<title>(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?</title>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val linkRegex = Regex("<link>(.*?)</link>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val pubRegex = Regex("<pubDate>(.*?)</pubDate>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))

        val items = itemRegex.findAll(xml).take(maxItems.coerceIn(1, 10)).mapNotNull { m ->
            val block = m.groupValues[1]
            val title = decodeXmlEntities(titleRegex.find(block)?.groupValues?.get(1).orEmpty()).trim()
            val link = decodeXmlEntities(linkRegex.find(block)?.groupValues?.get(1).orEmpty()).trim()
            val pub = pubRegex.find(block)?.groupValues?.get(1).orEmpty().trim().take(22)
            if (title.isBlank()) null else Triple(title, pub, link)
        }.toList()

        if (items.isEmpty()) {
            return NexaPluginResult(false, errorCode = "NO_NEWS", message = "No live news headlines returned.")
        }
        val msg = buildString {
            items.forEachIndexed { idx, (title, pub, _) ->
                if (idx > 0) append("\n")
                append("${idx + 1}. $title")
                if (pub.isNotBlank()) append(" ($pub)")
            }
            append("\nSource: Google News RSS")
        }
        return NexaPluginResult(
            success = true,
            data = mapOf("count" to "${items.size}", "topTitle" to items.first().first, "topUrl" to items.first().third, "provider" to "Google News RSS"),
            message = msg
        )
    }

    fun fetchNews(context: Context, input: String): NexaPluginResult {
        val topic = input.trim().ifBlank { "India" }
        checkOnlineOrFail(context, "Google News RSS")?.let { return it }
        return runCatching {
            val url = "https://news.google.com/rss/search?q=${enc(topic)}&hl=en-IN&gl=IN&ceid=IN:en"
            val (code, body) = getText(url)
            if (code !in 200..299) {
                return@runCatching NexaPluginResult(false, errorCode = "HTTP_$code", message = "News feed failed (HTTP $code).")
            }
            parseGoogleNewsRss(body, 5)
        }.getOrElse { err ->
            NexaPluginResult(false, errorCode = "NETWORK_ERROR", message = "News lookup failed: ${err.localizedMessage ?: "network error"}")
        }
    }

    // ------------------------------------------------------------------ 4. Live Information (Wikipedia REST + optional Gemini grounding)

    fun parseWikipediaSummary(json: String): NexaPluginResult? {
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val title = obj.optString("title").trim()
        val extract = obj.optString("extract").trim()
        val pageUrl = obj.optJSONObject("content_urls")?.optJSONObject("desktop")?.optString("page").orEmpty()
        if (title.isBlank() || extract.isBlank()) return null
        return NexaPluginResult(
            success = true,
            data = mapOf("title" to title, "url" to pageUrl, "provider" to "Wikipedia"),
            message = "$title: ${extract.take(360)}${if (pageUrl.isNotBlank()) "\nSource: $pageUrl" else ""}"
        )
    }

    fun fetchLiveInfo(context: Context, input: String): NexaPluginResult {
        val raw = input.trim()
        if (raw.isBlank()) {
            return NexaPluginResult(false, errorCode = "EMPTY_QUERY", message = "Enter a search query (e.g. Guwahati or google:latest Android release).")
        }
        checkOnlineOrFail(context, "Live Information")?.let { return it }
        if (raw.startsWith("google:", ignoreCase = true)) {
            val q = raw.substringAfter(":").trim()
            if (NexaPrefs.geminiKey.isBlank()) {
                return NexaPluginResult(false, errorCode = "API_KEY_REQUIRED", message = "Configure a Gemini API key in Profile & Settings for google: grounded search, or omit 'google:' for free Wikipedia search.")
            }
            val text = NexaAiClient.researchWithGoogle(context, q)
            val failed = text.startsWith("Google Search research failed") || text.startsWith("Google AI Studio API key")
            return NexaPluginResult(!failed, mapOf("provider" to "Gemini Google Search"), if (failed) "SEARCH_FAILED" else "", text.take(900))
        }
        return runCatching {
            val slug = raw.replace(" ", "_")
            val (directCode, directBody) = getText("https://en.wikipedia.org/api/rest_v1/page/summary/${enc(slug)}")
            if (directCode in 200..299) {
                parseWikipediaSummary(directBody)?.let { return@runCatching it }
            }
            val (searchCode, searchBody) = getText("https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch=${enc(raw)}&format=json&srlimit=3")
            if (searchCode !in 200..299) {
                return@runCatching NexaPluginResult(false, errorCode = "HTTP_$searchCode", message = "Live info search failed (HTTP $searchCode).")
            }
            val hits = JSONObject(searchBody).optJSONObject("query")?.optJSONArray("search")
            if (hits == null || hits.length() == 0) {
                return@runCatching NexaPluginResult(false, errorCode = "NO_RESULTS", message = "No Wikipedia results found for '$raw'.")
            }
            val topTitle = hits.getJSONObject(0).optString("title")
            val (sumCode, sumBody) = getText("https://en.wikipedia.org/api/rest_v1/page/summary/${enc(topTitle.replace(" ", "_"))}")
            if (sumCode in 200..299) {
                parseWikipediaSummary(sumBody)?.let { return@runCatching it }
            }
            val snippet = hits.getJSONObject(0).optString("snippet").replace(Regex("<[^>]+>"), "")
            NexaPluginResult(true, mapOf("title" to topTitle, "provider" to "Wikipedia"), message = "$topTitle: $snippet")
        }.getOrElse { err ->
            NexaPluginResult(false, errorCode = "NETWORK_ERROR", message = "Live search failed: ${err.localizedMessage ?: "network error"}")
        }
    }

    // ------------------------------------------------------------------ 5. Translator (MyMemory free API + optional ai: Gemini)

    private val langMap = mapOf(
        "english" to "en", "en" to "en",
        "hindi" to "hi", "hi" to "hi",
        "assamese" to "as", "as" to "as",
        "bengali" to "bn", "bangla" to "bn", "bn" to "bn",
        "tamil" to "ta", "ta" to "ta",
        "telugu" to "te", "te" to "te",
        "marathi" to "mr", "mr" to "mr",
        "spanish" to "es", "es" to "es",
        "french" to "fr", "fr" to "fr",
        "german" to "de", "de" to "de",
        "japanese" to "ja", "ja" to "ja",
        "arabic" to "ar", "ar" to "ar"
    )

    fun parseTranslateInput(input: String): Triple<String, String, String>? {
        val raw = input.trim()
        if (raw.isBlank()) return null
        if (!raw.contains("|")) return null
        val text = raw.substringBeforeLast("|").trim()
        val langPart = raw.substringAfterLast("|").trim().lowercase(Locale.US)
        if (text.isBlank() || langPart.isBlank()) return null
        val (src, tgt) = if (langPart.contains("->")) {
            val s = langPart.substringBefore("->").trim()
            val t = langPart.substringAfter("->").trim()
            (langMap[s] ?: s) to (langMap[t] ?: t)
        } else {
            "en" to (langMap[langPart] ?: langPart)
        }
        if (src.length !in 2..5 || tgt.length !in 2..5) return null
        return Triple(text, src, tgt)
    }

    fun parseMyMemoryResponse(json: String, targetLang: String): NexaPluginResult {
        val root = runCatching { JSONObject(json) }.getOrNull()
            ?: return NexaPluginResult(false, errorCode = "PARSE_ERROR", message = "Invalid translation response.")
        val status = root.optInt("responseStatus", 0)
        if (status != 200) {
            return NexaPluginResult(false, errorCode = "TRANSLATE_HTTP_$status", message = root.optString("responseDetails", "Translation unavailable."))
        }
        val matches = root.optJSONArray("matches")
        // Prefer machine-translation segments ("MT!") over crowdsourced entries that may be noisy.
        var mtTranslation = ""
        if (matches != null) {
            for (i in 0 until matches.length()) {
                val m = matches.optJSONObject(i) ?: continue
                if (m.optString("created-by").equals("MT!", ignoreCase = true) || m.optString("id") == "0") {
                    val candidate = m.optString("translation").trim()
                    if (candidate.isNotBlank()) { mtTranslation = candidate; break }
                }
            }
        }
        val primary = mtTranslation.ifBlank {
            root.optJSONObject("responseData")?.optString("translatedText").orEmpty().trim()
        }
        if (primary.isBlank()) {
            return NexaPluginResult(false, errorCode = "EMPTY_TRANSLATION", message = "Translator returned empty output.")
        }
        return NexaPluginResult(
            success = true,
            data = mapOf("translation" to primary, "target" to targetLang, "provider" to "MyMemory"),
            message = "[$targetLang] $primary\nSource: MyMemory free API"
        )
    }

    fun fetchTranslation(context: Context, input: String): NexaPluginResult {
        val raw = input.trim()
        if (raw.startsWith("ai:", ignoreCase = true)) {
            val cleaned = raw.substringAfter(":").trim()
            val parsed = parseTranslateInput(cleaned)
                ?: return NexaPluginResult(false, errorCode = "INVALID_FORMAT", message = "Format: ai:<text> | <targetLang> (e.g. ai:Good morning | as)")
            if (NexaPrefs.geminiKey.isBlank()) {
                return NexaPluginResult(false, errorCode = "API_KEY_REQUIRED", message = "Gemini API key not configured. Omit 'ai:' to use free MyMemory translation.")
            }
            checkOnlineOrFail(context, "Gemini Translation")?.let { return it }
            val ans = NexaAiClient.ask(context, "Translate strictly to ${parsed.third} (return only the translation): ${parsed.first}", NexaPrefs.language)
            return if (!ans.isNullOrBlank()) NexaPluginResult(true, mapOf("translation" to ans, "target" to parsed.third), message = "[${parsed.third}] $ans")
            else NexaPluginResult(false, errorCode = "AI_ERROR", message = NexaAiClient.lastError ?: "Translation failed.")
        }
        val parsed = parseTranslateInput(raw)
            ?: return NexaPluginResult(false, errorCode = "INVALID_FORMAT", message = "Format: <text> | <targetLang> (e.g. Good morning | hi or Hello | en->as)")
        checkOnlineOrFail(context, "MyMemory Translator")?.let { return it }
        return runCatching {
            val url = "https://api.mymemory.translated.net/get?q=${enc(parsed.first)}&langpair=${enc("${parsed.second}|${parsed.third}")}"
            val (code, body) = getText(url)
            if (code !in 200..299) {
                return@runCatching NexaPluginResult(false, errorCode = "HTTP_$code", message = "Translation API failed (HTTP $code).")
            }
            parseMyMemoryResponse(body, parsed.third)
        }.getOrElse { err ->
            NexaPluginResult(false, errorCode = "NETWORK_ERROR", message = "Translation failed: ${err.localizedMessage ?: "network error"}")
        }
    }

    // ------------------------------------------------------------------ 6. Recipe (TheMealDB free API)

    fun parseMealDbRecipe(json: String): NexaPluginResult {
        val root = runCatching { JSONObject(json) }.getOrNull()
            ?: return NexaPluginResult(false, errorCode = "PARSE_ERROR", message = "Invalid recipe response JSON.")
        val meals = root.optJSONArray("meals")
        if (meals == null || meals.length() == 0) {
            return NexaPluginResult(false, errorCode = "NOT_FOUND", message = "No matching recipe found on TheMealDB.")
        }
        val meal = meals.getJSONObject(0)
        val name = meal.optString("strMeal")
        val area = meal.optString("strArea")
        val cat = meal.optString("strCategory")
        val ingredients = buildList {
            for (i in 1..20) {
                val ing = meal.optString("strIngredient$i").trim()
                val meas = meal.optString("strMeasure$i").trim()
                if (ing.isNotBlank() && !ing.equals("null", true)) {
                    add(if (meas.isNotBlank() && !meas.equals("null", true)) "$meas $ing" else ing)
                }
            }
        }
        val steps = meal.optString("strInstructions").replace(Regex("\\s+"), " ").trim().take(360)
        val source = meal.optString("strSource").ifBlank { meal.optString("strYoutube") }
        val msg = buildString {
            append("$name ($cat · $area)")
            if (ingredients.isNotEmpty()) append("\nIngredients: ${ingredients.take(10).joinToString(", ")}")
            if (steps.isNotBlank()) append("\nSteps: $steps")
            if (source.isNotBlank()) append("\nSource: $source")
        }
        return NexaPluginResult(
            success = true,
            data = mapOf("meal" to name, "area" to area, "category" to cat, "provider" to "TheMealDB"),
            message = msg
        )
    }

    fun fetchRecipe(context: Context, input: String): NexaPluginResult {
        val dish = input.trim().ifBlank { "biryani" }
        checkOnlineOrFail(context, "TheMealDB Recipes")?.let { return it }
        return runCatching {
            val (code, body) = getText("https://www.themealdb.com/api/json/v1/1/search.php?s=${enc(dish)}")
            if (code !in 200..299) {
                return@runCatching NexaPluginResult(false, errorCode = "HTTP_$code", message = "Recipe API failed (HTTP $code).")
            }
            parseMealDbRecipe(body)
        }.getOrElse { err ->
            NexaPluginResult(false, errorCode = "NETWORK_ERROR", message = "Recipe lookup failed: ${err.localizedMessage ?: "network error"}")
        }
    }

    // ------------------------------------------------------------------ 7. Festivals (Google Calendar India Holidays ICS + Nager.Date)

    fun parseIcsHolidays(ics: String, year: Int, limit: Int = 6, todayCompact: String = ""): List<Pair<String, String>> {
        val events = mutableListOf<Pair<String, String>>()
        val blocks = ics.split("BEGIN:VEVENT").drop(1)
        val yearPrefix = year.toString()
        for (block in blocks) {
            val dateLine = block.lineSequence().firstOrNull { it.startsWith("DTSTART") } ?: continue
            val rawDate = dateLine.substringAfter(":").trim().take(8)
            if (!rawDate.startsWith(yearPrefix) || rawDate.length != 8) continue
            if (todayCompact.isNotBlank() && rawDate < todayCompact) continue
            val summary = block.lineSequence().firstOrNull { it.startsWith("SUMMARY:") }?.substringAfter("SUMMARY:")?.trim().orEmpty()
            if (summary.isNotBlank()) {
                val formatted = "${rawDate.substring(0, 4)}-${rawDate.substring(4, 6)}-${rawDate.substring(6, 8)}"
                events += formatted to summary
            }
        }
        return events.distinct().sortedBy { it.first }.take(limit)
    }

    fun parseNagerHolidays(json: String, limit: Int = 6, todayIso: String = ""): List<Pair<String, String>> {
        val arr = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        val out = mutableListOf<Pair<String, String>>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val d = o.optString("date").trim()
            val n = o.optString("name").trim()
            if (d.isBlank() || n.isBlank()) continue
            if (todayIso.isNotBlank() && d < todayIso) continue
            out += d to n
        }
        return out.sortedBy { it.first }.take(limit)
    }

    fun fetchFestivals(context: Context, input: String): NexaPluginResult {
        val raw = input.trim()
        // Optional action: remind:<name>|<yyyy-mm-dd>
        if (raw.startsWith("remind:", ignoreCase = true)) {
            val body = raw.substringAfter(":").trim()
            val name = body.substringBefore("|").trim()
            val dateStr = body.substringAfter("|", "").trim()
            val dm = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$").find(dateStr)
                ?: return NexaPluginResult(false, errorCode = "INVALID_DATE", message = "Format: remind:<Festival Name>|<yyyy-mm-dd>")
            val y = dm.groupValues[1].toInt()
            val m = dm.groupValues[2].toInt()
            val d = dm.groupValues[3].toInt()
            val trigger = NexaReminderTimeCalculator.toEpochMillis(y, m, d, 9, 0, "Asia/Kolkata")
            if (trigger <= System.currentTimeMillis()) {
                return NexaPluginResult(false, errorCode = "PAST_DATE", message = "Date $dateStr is in the past.")
            }
            val item = NexaScheduledItem(
                id = UUID.randomUUID().toString(),
                kind = NexaScheduleKind.REMINDER,
                title = name.ifBlank { "Festival Reminder" },
                hour = 9,
                minute = 0,
                triggerAtMillis = trigger,
                recurrence = NexaRecurrence.NONE,
                style = NexaReminderStyle.BANNER,
                timezoneId = "Asia/Kolkata"
            )
            val res = NexaAlarmEngine.schedule(context, item)
            return NexaPluginResult(res is ScheduleResult.Scheduled, message = when (res) {
                is ScheduleResult.Scheduled -> "Festival reminder scheduled: ${res.message}"
                is ScheduleResult.PermissionRequired -> res.message
                is ScheduleResult.Failed -> res.message
            })
        }

        checkOnlineOrFail(context, "Festival Calendar")?.let { return it }
        val cal = Calendar.getInstance(NexaReminderTimeCalculator.safeTimeZone("Asia/Kolkata"))
        val year = Regex("\\b(20\\d{2})\\b").find(raw)?.groupValues?.get(1)?.toIntOrNull() ?: cal.get(Calendar.YEAR)
        val country = Regex("\\b([A-Za-z]{2})\\b").find(raw)?.groupValues?.get(1)?.uppercase(Locale.US) ?: "IN"
        val todayCompact = String.format(Locale.US, "%04d%02d%02d", cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))
        val todayIso = String.format(Locale.US, "%04d-%02d-%02d", cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))

        return runCatching {
            val list = if (country == "IN") {
                val (code, body) = getText("https://calendar.google.com/calendar/ical/en.indian%23holiday%40group.v.calendar.google.com/public/basic.ics")
                if (code !in 200..299) {
                    return@runCatching NexaPluginResult(false, errorCode = "HTTP_$code", message = "India holiday calendar fetch failed (HTTP $code).")
                }
                parseIcsHolidays(body, year, 6, if (year == cal.get(Calendar.YEAR)) todayCompact else "")
            } else {
                val (code, body) = getText("https://date.nager.at/api/v3/PublicHolidays/$year/$country")
                if (code !in 200..299 || body.isBlank()) {
                    return@runCatching NexaPluginResult(false, errorCode = "HTTP_$code", message = "No public holiday feed for country '$country' ($year).")
                }
                parseNagerHolidays(body, 6, if (year == cal.get(Calendar.YEAR)) todayIso else "")
            }
            if (list.isEmpty()) {
                return@runCatching NexaPluginResult(false, errorCode = "NO_HOLIDAYS", message = "No upcoming holidays found for $country in $year.")
            }
            val text = list.joinToString("\n") { (d, n) -> "$d — $n" } +
                "\nSource: ${if (country == "IN") "Google Calendar Public India Holidays ICS" else "Nager.Date"}"
            NexaPluginResult(true, mapOf("country" to country, "year" to "$year", "count" to "${list.size}"), message = text)
        }.getOrElse { err ->
            NexaPluginResult(false, errorCode = "NETWORK_ERROR", message = "Festival lookup failed: ${err.localizedMessage ?: "network error"}")
        }
    }

    // ------------------------------------------------------------------ 8. Local Information (OpenStreetMap Nominatim)

    fun parseNominatimPlaces(json: String): NexaPluginResult {
        val arr = runCatching { JSONArray(json) }.getOrNull()
            ?: return NexaPluginResult(false, errorCode = "PARSE_ERROR", message = "Invalid place search response.")
        if (arr.length() == 0) {
            return NexaPluginResult(false, errorCode = "NO_PLACES", message = "No matching public places found.")
        }
        val lines = buildList {
            for (i in 0 until minOf(4, arr.length())) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("display_name").take(90)
                val type = o.optString("type").replace('_', ' ')
                add("${i + 1}. $name ($type)")
            }
        }
        val first = arr.getJSONObject(0)
        return NexaPluginResult(
            success = true,
            data = mapOf(
                "count" to "${lines.size}",
                "lat" to first.optString("lat"),
                "lon" to first.optString("lon"),
                "provider" to "OpenStreetMap Nominatim"
            ),
            message = lines.joinToString("\n") + "\nSource: OpenStreetMap Nominatim"
        )
    }

    fun fetchLocalInfo(context: Context, input: String): NexaPluginResult {
        val query = input.trim().ifBlank { "Guwahati railway station" }
        checkOnlineOrFail(context, "OpenStreetMap Nominatim")?.let { return it }
        return runCatching {
            val (code, body) = getText("https://nominatim.openstreetmap.org/search?q=${enc(query)}&format=jsonv2&limit=4")
            if (code !in 200..299) {
                return@runCatching NexaPluginResult(false, errorCode = "HTTP_$code", message = "Local place lookup failed (HTTP $code).")
            }
            parseNominatimPlaces(body)
        }.getOrElse { err ->
            NexaPluginResult(false, errorCode = "NETWORK_ERROR", message = "Local info lookup failed: ${err.localizedMessage ?: "network error"}")
        }
    }

    // ------------------------------------------------------------------ 9. Shopping Helper (Local list + Open Food Facts + honest price search link)

    fun parseOpenFoodFacts(json: String): NexaPluginResult {
        val root = runCatching { JSONObject(json) }.getOrNull()
            ?: return NexaPluginResult(false, errorCode = "PARSE_ERROR", message = "Invalid product lookup response.")
        val products = root.optJSONArray("products")
        if (products == null || products.length() == 0) {
            return NexaPluginResult(false, errorCode = "NO_PRODUCTS", message = "No matching products found on Open Food Facts.")
        }
        val lines = buildList {
            for (i in 0 until minOf(4, products.length())) {
                val p = products.optJSONObject(i) ?: continue
                val name = p.optString("product_name").trim()
                if (name.isNotBlank()) {
                    val brand = p.optString("brands").trim()
                    val nutri = p.optString("nutriscore_grade").trim().uppercase(Locale.US)
                    val info = buildString {
                        append("${i + 1}. $name")
                        if (brand.isNotBlank()) append(" — $brand")
                        if (nutri.isNotBlank()) append(" [Nutri-Score $nutri]")
                    }
                    add(info)
                }
            }
        }
        if (lines.isEmpty()) {
            return NexaPluginResult(false, errorCode = "NO_PRODUCTS", message = "No named products returned.")
        }
        return NexaPluginResult(
            success = true,
            data = mapOf("count" to "${lines.size}", "provider" to "Open Food Facts"),
            message = lines.joinToString("\n") + "\nNote: Retail store prices are not fabricated; use 'price:<item>' to open live store search."
        )
    }

    fun handleShopping(context: Context, input: String): NexaPluginResult {
        val raw = input.trim()
        val arr = runCatching { JSONArray(NexaPrefs.localShoppingJson.ifBlank { "[]" }) }.getOrDefault(JSONArray())
        return when {
            raw.isBlank() || raw.equals("list", ignoreCase = true) -> {
                if (arr.length() == 0) {
                    NexaPluginResult(true, mapOf("count" to "0"), message = "Shopping list is empty. Use 'add:<item>', 'search:<product>', or 'price:<item>'.")
                } else {
                    val items = buildList {
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            add("${if (o.optBoolean("done")) "✓" else "○"} ${o.optString("item")}")
                        }
                    }
                    NexaPluginResult(true, mapOf("count" to "${items.size}"), message = "Shopping list (${items.size}):\n${items.joinToString("\n")}")
                }
            }
            raw.startsWith("add:", ignoreCase = true) -> {
                val item = raw.substringAfter(":").trim()
                if (item.isBlank()) return NexaPluginResult(false, errorCode = "EMPTY_ITEM", message = "Use add:<item name>.")
                arr.put(JSONObject().put("item", item.take(120)).put("done", false).put("ts", System.currentTimeMillis()))
                NexaPrefs.localShoppingJson = arr.toString()
                ai.nexa.personal.auth.NexaCloudAccountSync.markDirtyAndSaveVault(context, ai.nexa.personal.auth.SyncCategory.SHOPPING)
                NexaPluginResult(true, mapOf("count" to "${arr.length()}", "item" to item), message = "Added '$item' to shopping list (${arr.length()} total).")
            }
            raw.startsWith("done:", ignoreCase = true) -> {
                val q = raw.substringAfter(":").trim().lowercase(Locale.US)
                var updated = 0
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    if (o.optString("item").lowercase(Locale.US).contains(q)) { o.put("done", true); updated++ }
                }
                NexaPrefs.localShoppingJson = arr.toString()
                if (updated > 0) {
                    ai.nexa.personal.auth.NexaCloudAccountSync.markDirtyAndSaveVault(context, ai.nexa.personal.auth.SyncCategory.SHOPPING)
                    NexaPluginResult(true, mapOf("updated" to "$updated"), message = "Marked $updated shopping item(s) done.")
                } else NexaPluginResult(false, errorCode = "ITEM_NOT_FOUND", message = "No shopping item matched '$q'.")
            }
            raw.startsWith("remove:", ignoreCase = true) -> {
                val q = raw.substringAfter(":").trim().lowercase(Locale.US)
                val kept = JSONArray()
                var removed = 0
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    if (o.optString("item").lowercase(Locale.US).contains(q)) removed++ else kept.put(o)
                }
                NexaPrefs.localShoppingJson = kept.toString()
                if (removed > 0) {
                    ai.nexa.personal.auth.NexaCloudAccountSync.markDirtyAndSaveVault(context, ai.nexa.personal.auth.SyncCategory.SHOPPING)
                    NexaPluginResult(true, mapOf("removed" to "$removed"), message = "Removed $removed item(s) from shopping list.")
                } else NexaPluginResult(false, errorCode = "ITEM_NOT_FOUND", message = "No shopping item matched '$q'.")
            }
            raw.startsWith("price:", ignoreCase = true) -> {
                val q = raw.substringAfter(":").trim()
                if (q.isBlank()) return NexaPluginResult(false, errorCode = "EMPTY_QUERY", message = "Use price:<product>.")
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?tbm=shop&q=${enc(q)}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val ok = runCatching { context.startActivity(intent); true }.getOrDefault(false)
                NexaPluginResult(ok, errorCode = if (ok) "" else "NO_BROWSER", message = if (ok) "Opened live shopping price search for '$q'." else "No browser available to open shopping search.")
            }
            else -> {
                val q = raw.removePrefix("search:").removePrefix("SEARCH:").trim()
                checkOnlineOrFail(context, "Open Food Facts")?.let { return it }
                runCatching {
                    val (code, body) = getText("https://world.openfoodfacts.org/cgi/search.pl?search_terms=${enc(q)}&search_simple=1&action=process&json=1&page_size=5")
                    if (code !in 200..299) {
                        return@runCatching NexaPluginResult(false, errorCode = "HTTP_$code", message = "Product lookup failed (HTTP $code).")
                    }
                    parseOpenFoodFacts(body)
                }.getOrElse { err ->
                    NexaPluginResult(false, errorCode = "NETWORK_ERROR", message = "Product search failed: ${err.localizedMessage ?: "network error"}")
                }
            }
        }
    }
}
