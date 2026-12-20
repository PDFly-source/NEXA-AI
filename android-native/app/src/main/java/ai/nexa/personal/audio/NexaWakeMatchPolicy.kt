package ai.nexa.personal.audio

/**
 * Pure wake phrase matcher shared by the Vosk stream and JVM tests.
 * Normal mode requires the complete phrase; High mode accepts the short assistant name.
 */
internal object NexaWakeMatchPolicy {
    fun matches(partial: String, final: String, sensitivity: String): Boolean {
        val partialText = partial.lowercase().replace(Regex("\\s+"), " ").trim()
        val finalText = final.lowercase().replace(Regex("\\s+"), " ").trim()
        return if (sensitivity == "high") {
            partialText.contains("nexa") || finalText.contains("nexa")
        } else {
            partialText.contains("hey nexa") || finalText.contains("hey nexa")
        }
    }
}
