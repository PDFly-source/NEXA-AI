package ai.nexa.personal.core

/**
 * Conservative phrase extractor for durable owner preferences.
 * Returns a stable key and short preference value, or null when intent is unclear.
 */
internal object NexaPreferenceExtractor {
    private val sensitive = listOf(
        "password", "passcode", "pin number", "otp", "one time password",
        "credit card", "debit card", "cvv", "bank account", "account number",
        "aadhaar", "pan number", "pan card", "passport number", "license number",
        "medical", "diagnosis", "medicine", "medication", "disease", "disability",
        "diabetes", "asthma", "cancer", "hiv", "blood pressure", "heart condition",
        "depression", "anxiety disorder", "bipolar", "schizophrenia", "epilepsy",
        "pregnant", "pregnancy", "mental health", "religion", "caste", "ethnicity",
        "political party", "political opinion", "sexual orientation", "my address",
        "home address", "email address", "email is", "phone number", "mobile number",
        "whatsapp number", "upi id", "date of birth", "dob", "my location"
    )

    fun extract(raw: String): Pair<String, String>? {
        val text = raw.trim().replace(Regex("\\s+"), " ").take(1200)
        if (text.length < 8 || text.length > 1200) return null
        val lower = text.lowercase()
        if (sensitive.any { lower.contains(it) }) return null
        // Do not retain likely personal identifiers even when the owner phrases them as a preference.
        if (Regex("""[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}""", RegexOption.IGNORE_CASE).containsMatchIn(text)) return null
        if (Regex("""(?<!\d)(?:\+?\d[\s().-]*){9,15}(?!\d)""").containsMatchIn(text)) return null
        if (Regex("""\b[A-Z]{5}\d{4}[A-Z]\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) return null

        val patterns = listOf(
            Regex("(?i)^(?:from now on|going forward|always|please always|remember that|please remember|remember this|don't forget|do not forget|i prefer|i like|i love|i don't like|i do not like|my preference is)\\s+(.{4,220})$"),
            Regex("(?i)^(?:moi|মই)\\s+(.{4,180})\\s+(?:bhal pau|ভাল পাওঁ|bisaru|বিচাৰোঁ|prefer koru)$"),
            Regex("(?i)^(?:মনত ৰাখিবা|মনত ৰাখিব|এইটো মনত ৰাখিবা)\\s*[:,-]?\\s*(.{4,220})$"),
            Regex("(?i)^(?:याद रखना|इसे याद रखना|हमेशा याद रखना)\\s*[:,-]?\\s*(.{4,220})$"),
            Regex("(?i)^(?:mujhe pasand hai|mujhe pasand nahi hai|hamesha)\\s+(.{4,180})$")
        )
        val match = patterns.firstNotNullOfOrNull { it.find(text) } ?: return null
        var value = match.groupValues.getOrNull(1)?.trim()?.trimEnd('.', '!', '?').orEmpty()
        if (value.isBlank()) return null

        val keySource = when {
            lower.startsWith("i prefer ") -> value.substringBefore(" to ").substringBefore(" over ")
            else -> value
        }
        val key = keySource.lowercase()
            .replace(Regex("[^a-z0-9\\u0900-\\u097F\\u0980-\\u09FF]+"), "_")
            .trim('_').take(64)
        if (key.length < 4) return null
        if (value.startsWith("don't ", ignoreCase = true)) value = value.removePrefix("don't ").trim()
        return key to value.take(220)
    }
}
