package ai.nexa.personal.power

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.LocationManager
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

data class NexaHourlyForecast(
    val timeLabel: String,
    val temperatureC: Double,
    val weatherCode: Int,
    val rainProbPct: Int
)

data class NexaDailyForecast(
    val dayLabel: String,
    val minTempC: Double,
    val maxTempC: Double,
    val weatherCode: Int,
    val rainProbPct: Int
)

data class NexaWeatherSnapshot(
    val city: String,
    val temperatureC: Double,
    val condition: String,
    val windKmh: Double,
    val humidityPct: Int,
    val tomorrowRainProbPct: Int,
    val updatedAtMillis: Long,
    val isCached: Boolean = false,
    val feelsLikeC: Double = temperatureC,
    val weatherCode: Int = 0,
    val todayRainProbPct: Int = 0,
    val sunrise: String = "",
    val sunset: String = "",
    val hourly: List<NexaHourlyForecast> = emptyList(),
    val daily: List<NexaDailyForecast> = emptyList(),
    val alertText: String? = null
)

data class NexaWeatherResult(
    val ok: Boolean,
    val snapshot: NexaWeatherSnapshot? = null,
    val message: String,
    val missingLocationPermission: Boolean = false,
    val locationDisabled: Boolean = false
)

/**
 * Free Open-Meteo Weather Engine (no API key, no billing).
 * Supports battery-efficient coarse/fine location + meaningful area-change detection,
 * manual city fallback, 15-min caching with honest offline/cached labeling,
 * full hourly/daily/sunrise/sunset/feels-like details, and Assamese/Hindi/English voice queries.
 */
object NexaWeatherEngine {

    private const val PREFS = "nexa_weather_cache"
    private const val CACHE_TTL_MS = 15 * 60_000L
    private const val AREA_CHANGE_KM = 5.0

    fun hasLocationPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    fun isLocationProviderEnabled(context: Context): Boolean {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        return runCatching {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) || lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }.getOrDefault(false)
    }

    fun getSavedCity(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("manual_city", "").orEmpty()

    fun saveManualCity(context: Context, city: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString("manual_city", city.trim())
            .apply()
    }

    private fun saveLastCoords(context: Context, lat: Double, lon: Double, city: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putFloat("last_lat", lat.toFloat())
            .putFloat("last_lon", lon.toFloat())
            .putString("last_area_city", city)
            .apply()
    }

    fun hasMeaningfulAreaChanged(context: Context, newLat: Double, newLon: Double, newCity: String): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.contains("last_lat") || !prefs.contains("last_lon")) return true
        val oldLat = prefs.getFloat("last_lat", 0f).toDouble()
        val oldLon = prefs.getFloat("last_lon", 0f).toDouble()
        val oldCity = prefs.getString("last_area_city", "").orEmpty()
        if (oldCity.isNotBlank() && newCity.isNotBlank() && !oldCity.equals(newCity, ignoreCase = true)) {
            return true
        }
        return haversineKm(oldLat, oldLon, newLat, newLon) >= AREA_CHANGE_KM
    }

    internal fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return r * 2 * atan2(sqrt(a), sqrt(1 - a))
    }

    fun getCachedSnapshot(context: Context): NexaWeatherSnapshot? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString("last_json", null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            val hourlyArr = o.optJSONArray("hourly")
            val hourlyList = buildList {
                if (hourlyArr != null) {
                    for (i in 0 until hourlyArr.length()) {
                        val h = hourlyArr.getJSONObject(i)
                        add(NexaHourlyForecast(h.getString("t"), h.getDouble("temp"), h.optInt("code", 0), h.optInt("rain", 0)))
                    }
                }
            }
            val dailyArr = o.optJSONArray("daily")
            val dailyList = buildList {
                if (dailyArr != null) {
                    for (i in 0 until dailyArr.length()) {
                        val d = dailyArr.getJSONObject(i)
                        add(NexaDailyForecast(d.getString("d"), d.getDouble("min"), d.getDouble("max"), d.optInt("code", 0), d.optInt("rain", 0)))
                    }
                }
            }
            NexaWeatherSnapshot(
                city = o.getString("city"),
                temperatureC = o.getDouble("temp"),
                feelsLikeC = o.optDouble("feels", o.getDouble("temp")),
                condition = o.getString("cond"),
                weatherCode = o.optInt("code", 0),
                windKmh = o.optDouble("wind", 0.0),
                humidityPct = o.optInt("hum", 0),
                todayRainProbPct = o.optInt("todayRain", o.optInt("rain", 0)),
                tomorrowRainProbPct = o.optInt("rain", 0),
                sunrise = o.optString("sunrise", ""),
                sunset = o.optString("sunset", ""),
                hourly = hourlyList,
                daily = dailyList,
                alertText = o.optString("alert", "").ifBlank { null },
                updatedAtMillis = o.getLong("ts"),
                isCached = true
            )
        }.getOrNull()
    }

    private fun saveCache(context: Context, snap: NexaWeatherSnapshot) {
        val o = JSONObject().apply {
            put("city", snap.city)
            put("temp", snap.temperatureC)
            put("feels", snap.feelsLikeC)
            put("cond", snap.condition)
            put("code", snap.weatherCode)
            put("wind", snap.windKmh)
            put("hum", snap.humidityPct)
            put("todayRain", snap.todayRainProbPct)
            put("rain", snap.tomorrowRainProbPct)
            put("sunrise", snap.sunrise)
            put("sunset", snap.sunset)
            put("alert", snap.alertText.orEmpty())
            put("ts", snap.updatedAtMillis)
            put("hourly", JSONArray().apply {
                snap.hourly.forEach { h ->
                    put(JSONObject().apply {
                        put("t", h.timeLabel); put("temp", h.temperatureC); put("code", h.weatherCode); put("rain", h.rainProbPct)
                    })
                }
            })
            put("daily", JSONArray().apply {
                snap.daily.forEach { d ->
                    put(JSONObject().apply {
                        put("d", d.dayLabel); put("min", d.minTempC); put("max", d.maxTempC); put("code", d.weatherCode); put("rain", d.rainProbPct)
                    })
                }
            })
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
            "मौसम", "बारिश", "বতৰ", "বৰষুণ", "botor", "boroxun",
            "kiman", "kenekuwa", "kaisa hai"
        ).any { lower.contains(it) }
    }

    fun isTomorrowRainQuery(rawText: String): Boolean {
        val lower = rawText.trim().lowercase(Locale.US)
        val hasRain = listOf("rain", "barish", "बारिश", "বৰষুণ", "boroxun").any { lower.contains(it) }
        val hasTomorrow = listOf("tomorrow", "kal", "kalir", "kalile", "कल", "কাইলৈ").any { lower.contains(it) }
        return hasRain && hasTomorrow
    }

    fun isTomorrowWeatherQuery(rawText: String): Boolean {
        val lower = rawText.trim().lowercase(Locale.US)
        return listOf("kalir", "kalile", "tomorrow", "कल", "কাইলৈ").any { lower.contains(it) }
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

    fun weatherCodeToEmoji(
        code: Int,
        hour24: Int = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    ): String {
        val isEvening = hour24 in 17..18
        val isNight = hour24 >= 19 || hour24 < 6
        return when (code) {
            0 -> when {
                isEvening -> "🌆"
                isNight -> "🌙"
                else -> "☀️"
            }
            1, 2 -> if (isNight) "☁️" else "⛅"
            3 -> "☁️"
            45, 48 -> "🌫️"
            51, 53, 55, 61, 63, 65, 80, 81, 82 -> "🌧️"
            71, 73, 75 -> "❄️"
            95, 96, 99 -> "⛈️"
            else -> if (isNight) "🌙" else "🌤️"
        }
    }

    private fun deriveAlert(code: Int, tempC: Double, windKmh: Double, rainPct: Int): String? = when {
        code in listOf(95, 96, 99) -> "Thunderstorm advisory in your area"
        rainPct >= 80 -> "High chance of heavy rain ($rainPct%)"
        tempC >= 40.0 -> "Extreme heat advisory (${tempC.toInt()}°C)"
        windKmh >= 45.0 -> "Strong wind advisory (${windKmh.toInt()} km/h)"
        else -> null
    }

    fun fetchWeather(context: Context, explicitCity: String? = null, forceRefresh: Boolean = false): NexaWeatherResult {
        val cached = getCachedSnapshot(context)
        val now = System.currentTimeMillis()
        val manualCity = explicitCity?.trim().orEmpty().ifBlank { getSavedCity(context) }

        var coords: Triple<Double, Double, String>? = null
        var areaChanged = false
        if (manualCity.isNotBlank()) {
            coords = geocodeCity(manualCity)
        } else if (hasLocationPermission(context)) {
            coords = resolveLocationCoords(context)
            if (coords != null) {
                areaChanged = hasMeaningfulAreaChanged(context, coords.first, coords.second, coords.third)
            }
        }

        if (!forceRefresh && explicitCity.isNullOrBlank() && !areaChanged && cached != null && (now - cached.updatedAtMillis) < CACHE_TTL_MS) {
            return NexaWeatherResult(ok = true, snapshot = cached, message = formatWeatherReply(cached, false))
        }

        if (coords == null) {
            val locDisabled = hasLocationPermission(context) && !isLocationProviderEnabled(context) && manualCity.isBlank()
            if (!hasLocationPermission(context) && manualCity.isBlank()) {
                return NexaWeatherResult(
                    ok = false,
                    snapshot = cached,
                    missingLocationPermission = true,
                    message = "Location permission denied. Please grant Location permission or set your city manually."
                )
            }
            if (locDisabled) {
                return NexaWeatherResult(
                    ok = cached != null,
                    snapshot = cached,
                    locationDisabled = true,
                    message = if (cached != null) formatWeatherReply(cached, false) + " (Location/GPS is off — showing cached weather)"
                    else "Device Location (GPS) is disabled. Enable Location or set your city manually."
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

        // Round coordinates to 2 decimal places (~1.1 km) so exact coordinates are not sent externally.
        val coarseLat = round(coords.first * 100.0) / 100.0
        val coarseLon = round(coords.second * 100.0) / 100.0

        return runCatching {
            val url = "https://api.open-meteo.com/v1/forecast?latitude=$coarseLat&longitude=$coarseLon" +
                "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m" +
                "&hourly=temperature_2m,weather_code,precipitation_probability&forecast_hours=12" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,precipitation_probability_max" +
                "&timezone=auto&forecast_days=5"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5500
                readTimeout = 5500
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val cur = json.getJSONObject("current")
            val daily = json.optJSONObject("daily")
            val hourly = json.optJSONObject("hourly")

            val rainArr = daily?.optJSONArray("precipitation_probability_max")
            val todayRain = if (rainArr != null && rainArr.length() >= 1) rainArr.optInt(0, 0) else 0
            val tomorrowRain = if (rainArr != null && rainArr.length() >= 2) rainArr.optInt(1, 0) else 0

            val sunriseRaw = daily?.optJSONArray("sunrise")?.optString(0, "").orEmpty()
            val sunsetRaw = daily?.optJSONArray("sunset")?.optString(0, "").orEmpty()
            val sunriseLabel = sunriseRaw.substringAfter("T", sunriseRaw).take(5)
            val sunsetLabel = sunsetRaw.substringAfter("T", sunsetRaw).take(5)

            val hourlyList = buildList {
                val times = hourly?.optJSONArray("time")
                val temps = hourly?.optJSONArray("temperature_2m")
                val codes = hourly?.optJSONArray("weather_code")
                val probs = hourly?.optJSONArray("precipitation_probability")
                val n = minOf(times?.length() ?: 0, 8)
                for (i in 0 until n) {
                    val t = times?.optString(i, "")?.substringAfter("T", "")?.take(5).orEmpty()
                    add(
                        NexaHourlyForecast(
                            timeLabel = t,
                            temperatureC = temps?.optDouble(i, 0.0) ?: 0.0,
                            weatherCode = codes?.optInt(i, 0) ?: 0,
                            rainProbPct = probs?.optInt(i, 0) ?: 0
                        )
                    )
                }
            }

            val dailyList = buildList {
                val times = daily?.optJSONArray("time")
                val mins = daily?.optJSONArray("temperature_2m_min")
                val maxs = daily?.optJSONArray("temperature_2m_max")
                val codes = daily?.optJSONArray("weather_code")
                val n = minOf(times?.length() ?: 0, 5)
                for (i in 0 until n) {
                    val label = when (i) {
                        0 -> "Today"
                        1 -> "Tomorrow"
                        else -> times?.optString(i, "").orEmpty().takeLast(5)
                    }
                    add(
                        NexaDailyForecast(
                            dayLabel = label,
                            minTempC = mins?.optDouble(i, 0.0) ?: 0.0,
                            maxTempC = maxs?.optDouble(i, 0.0) ?: 0.0,
                            weatherCode = codes?.optInt(i, 0) ?: 0,
                            rainProbPct = rainArr?.optInt(i, 0) ?: 0
                        )
                    )
                }
            }

            val tempC = cur.getDouble("temperature_2m")
            val feelsC = cur.optDouble("apparent_temperature", tempC)
            val code = cur.optInt("weather_code", 0)
            val wind = cur.optDouble("wind_speed_10m", 0.0)
            val hum = cur.optInt("relative_humidity_2m", 0)

            val snap = NexaWeatherSnapshot(
                city = coords.third,
                temperatureC = tempC,
                feelsLikeC = feelsC,
                condition = weatherCodeToCondition(code),
                weatherCode = code,
                windKmh = wind,
                humidityPct = hum,
                todayRainProbPct = todayRain,
                tomorrowRainProbPct = tomorrowRain,
                sunrise = sunriseLabel,
                sunset = sunsetLabel,
                hourly = hourlyList,
                daily = dailyList,
                alertText = deriveAlert(code, tempC, wind, todayRain),
                updatedAtMillis = System.currentTimeMillis(),
                isCached = false
            )
            saveLastCoords(context, coarseLat, coarseLon, coords.third)
            saveCache(context, snap)
            NexaWeatherResult(ok = true, snapshot = snap, message = formatWeatherReply(snap, false))
        }.getOrElse {
            if (cached != null) {
                NexaWeatherResult(
                    ok = true,
                    snapshot = cached.copy(isCached = true),
                    message = formatWeatherReply(cached.copy(isCached = true), false)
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
        val tomorrowRain = isTomorrowRainQuery(rawText) || isTomorrowWeatherQuery(rawText)
        return res.copy(message = formatWeatherReply(snap, tomorrowRain, rawText))
    }

    fun formatWeatherReply(snap: NexaWeatherSnapshot, tomorrowRain: Boolean, rawText: String = ""): String {
        val lower = rawText.lowercase(Locale.US)
        val ts = formatUpdatedTime(snap.updatedAtMillis)
        val cacheNote = if (snap.isCached) " (offline cached $ts)" else ""
        val isHi = listOf("मौसम", "बारिश", "mausam", "barish", "kaisa", "aj ", "aaj ", "kal ").any { lower.contains(it) }
        val isAs = listOf("বতৰ", "বৰষুণ", "botor", "boroxun", "aaji", "kenekuwa", "mor ", "kowa", "kalir", "kiman").any { lower.contains(it) }
        return when {
            tomorrowRain && isHi -> "${snap.city} में कल बारिश की संभावना ${snap.tomorrowRainProbPct}% है$cacheNote।"
            tomorrowRain && isAs -> "${snap.city}-ত কাইলৈ বৰষুণ হোৱাৰ সম্ভাৱনা ${snap.tomorrowRainProbPct}%$cacheNote।"
            tomorrowRain -> "Tomorrow's rain probability in ${snap.city} is ${snap.tomorrowRainProbPct}%$cacheNote."
            isHi -> "${snap.city} में अभी तापमान ${snap.temperatureC.toInt()}°C है (महसूस ${snap.feelsLikeC.toInt()}°C, ${snap.condition}), बारिश ${snap.todayRainProbPct}%, नमी ${snap.humidityPct}%$cacheNote।"
            isAs -> "${snap.city}-ত এতিয়া তাপমাত্ৰা ${snap.temperatureC.toInt()}°C (${snap.condition}), বৰষুণৰ সম্ভাৱনা ${snap.todayRainProbPct}%, আৰ্দ্ৰতা ${snap.humidityPct}%$cacheNote।"
            else -> "${snap.city}: ${snap.temperatureC.toInt()}°C (feels like ${snap.feelsLikeC.toInt()}°C), ${snap.condition}, Rain ${snap.todayRainProbPct}%, Humidity ${snap.humidityPct}%, Wind ${snap.windKmh.toInt()} km/h$cacheNote."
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
                ?.firstOrNull()?.let { it.locality ?: it.subAdminArea ?: it.adminArea } ?: "Your Area"
        }.getOrDefault("Your Area")
        return Triple(loc.latitude, loc.longitude, city)
    }
}
