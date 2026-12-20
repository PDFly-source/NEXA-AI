package ai.nexa.personal.audio

/**
 * Pure wake phrase matcher shared by the Vosk stream and JVM tests.
 * Normal mode requires the complete phrase; High mode accepts the short assistant name.
 */
internal object NexaWakeMatchPolicy {
    fun matches(partial: String, final: String, sensitivity: String): Boolean {
        val partialText = partial.lowercase().replace(Regex("\\s+"), " ").trim()
        val finalText = final.lowercase().replace(Regex("\\s+"), " ").trim()
        // Match whole words only: "annexation" or "hey nexabyte" must never wake NEXA.
        return if (sensitivity == "high") {
            Regex("\\bnexa\\b").containsMatchIn(partialText) ||
                Regex("\\bnexa\\b").containsMatchIn(finalText)
        } else {
            Regex("\\bhey\\s+nexa\\b").containsMatchIn(partialText) ||
                Regex("\\bhey\\s+nexa\\b").containsMatchIn(finalText)
        }
    }
}
