package ai.nexa.personal.power

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.LocationManager
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class NexaWeatherSnapshot(
    val city: String,
    val temperatureC: Double,
    val condition: String,
    val windKmh: Double,
    val humidityPct: Int,
    val tomorrowRainProbPct: Int,
    val updatedAtMillis: Long,
    val isCached: Boolean = false
)

data class NexaWeatherResult(
    val ok: Boolean,
    val snapshot: NexaWeatherSnapshot? = null,
    val message: String,
    val missingLocationPermission: Boolean = false
)

/**
 * Free Open-Meteo Weather Engine (no API key, no billing).
 * Supports Android coarse/fine location, manual city fallback, 15-min caching,
 * and Hindi/Assamese/English weather & rain forecast voice queries.
 */
object NexaWeatherEngine {

    private const val PREFS = "nexa_weather_cache"
    private const val CACHE_TTL_MS = 15 * 60_000L

    fun hasLocationPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    fun getSavedCity(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("manual_city", "").orEmpty()

    fun saveManualCity(context: Context, city: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString("manual_city", city.trim())
            .apply()
    }

    fun getCachedSnapshot(context: Context): NexaWeatherSnapshot? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString("last_json", null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            NexaWeatherSnapshot(
                city = o.getString("city"),
                temperatureC = o.getDouble("temp"),
                condition = o.getString("cond"),
                windKmh = o.optDouble("wind", 0.0),
                humidityPct = o.optInt("hum", 0),
                tomorrowRainProbPct = o.optInt("rain", 0),
                updatedAtMillis = o.getLong("ts"),
                isCached = true
            )
        }.getOrNull()
    }

    private fun saveCache(context: Context, snap: NexaWeatherSnapshot) {
        val o = JSONObject().apply {
            put("city", snap.city)
            put("temp", snap.temperatureC)
            put("cond", snap.condition)
            put("wind", snap.windKmh)
            put("hum", snap.humidityPct)
            put("rain", snap.tomorrowRainProbPct)
            put("ts", snap.updatedAtMillis)
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString("last_json", o.toString())
            .apply()
    }

    fun isWeatherQuery(rawText: String): Boolean {
        val lower = rawText.trim().lowercase(Locale.US)
        return listOf(
            "weather", "forecast", "temperature", "rain", "mausam", "barish",
            "मौसम", "बारिश", "বতৰ", "বৰষুণ", "botor", "boroxun"
        ).any { lower.contains(it) }
    }

    fun isTomorrowRainQuery(rawText: String): Boolean {
        val lower = rawText.trim().lowercase(Locale.US)
        val hasRain = listOf("rain", "barish", "बारिश", "বৰষুণ", "boroxun").any { lower.contains(it) }
        val hasTomorrow = listOf("tomorrow", "kal", "kalile", "कल", "কাইলৈ").any { lower.contains(it) }
        return hasRain && hasTomorrow
    }

    fun weatherCodeToCondition(code: Int): String = when (code) {
        0 -> "Clear sky"
        1, 2 -> "Partly cloudy"
        3 -> "Cloudy"
        45, 48 -> "Foggy"
        51, 53, 55, 61, 63, 65 -> "Rain"
        71, 73, 75 -> "Snow"
        80, 81, 82 -> "Rain showers"
        95, 96, 99 -> "Thunderstorm"
        else -> "Clear"
    }

    fun fetchWeather(context: Context, explicitCity: String? = null): NexaWeatherResult {
        val cached = getCachedSnapshot(context)
        val now = System.currentTimeMillis()
        if (explicitCity.isNullOrBlank() && cached != null && (now - cached.updatedAtMillis) < CACHE_TTL_MS) {
            return NexaWeatherResult(ok = true, snapshot = cached, message = formatWeatherReply(cached, false))
        }

        val manualCity = explicitCity?.trim().orEmpty().ifBlank { getSavedCity(context) }
        val coords: Triple<Double, Double, String>? = if (manualCity.isNotBlank()) {
            geocodeCity(manualCity)
        } else if (hasLocationPermission(context)) {
            resolveLocationCoords(context)
        } else {
            null
        }

        if (coords == null) {
            if (!hasLocationPermission(context) && manualCity.isBlank()) {
                return NexaWeatherResult(
                    ok = false,
                    snapshot = cached,
                    missingLocationPermission = true,
                    message = "Location permission denied. Please grant Location permission or tell me your city name (e.g. \"Weather in Guwahati\")."
                )
            }
            if (cached != null) {
                return NexaWeatherResult(
                    ok = true,
                    snapshot = cached,
                    message = formatWeatherReply(cached, false) + " (cached)"
                )
            }
            return NexaWeatherResult(
                ok = false,
                message = "Could not determine location or fetch live weather right now."
            )
        }

        return runCatching {
            val url = "https://api.open-meteo.com/v1/forecast?latitude=${coords.first}&longitude=${coords.second}&current=temperature_2m,relative_humidity_2m,weather_code,wind_speed_10m&daily=precipitation_probability_max&timezone=auto&forecast_days=2"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val cur = json.getJSONObject("current")
            val daily = json.optJSONObject("daily")
            val rainArr = daily?.optJSONArray("precipitation_probability_max")
            val tomorrowRain = if (rainArr != null && rainArr.length() >= 2) rainArr.optInt(1, 0) else 0
            val snap = NexaWeatherSnapshot(
                city = coords.third,
                temperatureC = cur.getDouble("temperature_2m"),
                condition = weatherCodeToCondition(cur.optInt("weather_code", 0)),
                windKmh = cur.optDouble("wind_speed_10m", 0.0),
                humidityPct = cur.optInt("relative_humidity_2m", 0),
                tomorrowRainProbPct = tomorrowRain,
                updatedAtMillis = System.currentTimeMillis(),
                isCached = false
            )
            saveCache(context, snap)
            NexaWeatherResult(ok = true, snapshot = snap, message = formatWeatherReply(snap, false))
        }.getOrElse {
            if (cached != null) {
                NexaWeatherResult(
                    ok = true,
                    snapshot = cached,
                    message = formatWeatherReply(cached, false) + " (offline cached)"
                )
            } else {
                NexaWeatherResult(
                    ok = false,
                    message = "Weather unavailable offline. Connect to internet and try again."
                )
            }
        }
    }

    fun handleVoiceWeather(context: Context, rawText: String): NexaWeatherResult {
        val cityMatch = Regex("""(?:in|at|of|for)\s+([a-zA-Z\s]{2,28})$""", RegexOption.IGNORE_CASE).find(rawText.trim())
        val explicitCity = cityMatch?.groupValues?.get(1)?.trim()
        if (!explicitCity.isNullOrBlank()) saveManualCity(context, explicitCity)
        val res = fetchWeather(context, explicitCity)
        val snap = res.snapshot ?: return res
        val tomorrowRain = isTomorrowRainQuery(rawText)
        return res.copy(message = formatWeatherReply(snap, tomorrowRain, rawText))
    }

    fun formatWeatherReply(snap: NexaWeatherSnapshot, tomorrowRain: Boolean, rawText: String = ""): String {
        val lower = rawText.lowercase(Locale.US)
        val cacheNote = if (snap.isCached) " (cached)" else ""
        val isHi = lower.contains("मौसम") || lower.contains("बारिश") || lower.contains("mausam") || lower.contains("barish")
        val isAs = lower.contains("বতৰ") || lower.contains("বৰষুণ") || lower.contains("botor") || lower.contains("boroxun")
        return when {
            tomorrowRain && isHi -> "${snap.city} में कल बारिश की संभावना ${snap.tomorrowRainProbPct}% है$cacheNote।"
            tomorrowRain && isAs -> "${snap.city}-ত কাইলৈ বৰষুণ হোৱাৰ সম্ভাৱনা ${snap.tomorrowRainProbPct}%$cacheNote।"
            tomorrowRain -> "Tomorrow's rain probability in ${snap.city} is ${snap.tomorrowRainProbPct}%$cacheNote."
            isHi -> "${snap.city} में अभी तापमान ${snap.temperatureC.toInt()}°C है (${snap.condition}), नमी ${snap.humidityPct}% और हवा ${snap.windKmh.toInt()} km/h$cacheNote।"
            isAs -> "${snap.city}-ত এতিয়া তাপমাত্ৰা ${snap.temperatureC.toInt()}°C (${snap.condition}), আৰ্দ্ৰতা ${snap.humidityPct}%$cacheNote।"
            else -> "${snap.city}: ${snap.temperatureC.toInt()}°C, ${snap.condition}, Humidity ${snap.humidityPct}%, Wind ${snap.windKmh.toInt()} km/h$cacheNote."
        }
    }

    fun formatUpdatedTime(millis: Long): String =
        SimpleDateFormat("hh:mm a", Locale.ENGLISH).format(Date(millis))

    private fun geocodeCity(city: String): Triple<Double, Double, String>? = runCatching {
        val q = URLEncoder.encode(city, "UTF-8")
        val url = "https://geocoding-api.open-meteo.com/v1/search?name=$q&count=1&language=en&format=json"
        val body = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 4000; readTimeout = 4000
        }.inputStream.bufferedReader().use { it.readText() }
        val arr = JSONObject(body).optJSONArray("results") ?: return null
        if (arr.length() == 0) return null
        val first = arr.getJSONObject(0)
        Triple(first.getDouble("latitude"), first.getDouble("longitude"), first.optString("name", city))
    }.getOrNull()

    @Suppress("MissingPermission")
    private fun resolveLocationCoords(context: Context): Triple<Double, Double, String>? {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val loc = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER, LocationManager.GPS_PROVIDER)
            .firstNotNullOfOrNull { provider -> runCatching { lm.getLastKnownLocation(provider) }.getOrNull() }
            ?: return null
        val city = runCatching {
            @Suppress("DEPRECATION")
            Geocoder(context, Locale.ENGLISH).getFromLocation(loc.latitude, loc.longitude, 1)
                ?.firstOrNull()?.locality ?: "Your Location"
        }.getOrDefault("Your Location")
        return Triple(loc.latitude, loc.longitude, city)
    }
}
