package ai.nexa.personal.audio

/**
 * Canonical definition for NEXA's single offline multilingual voice pack.
 *
 * English, Hindi and Assamese are language modes of the same model file. Never create
 * language-specific downloads or model copies. Runtime integration is gated separately;
 * this spec alone does not mean the pack is installed or available to the UI yet.
 */
object NexaMultilingualVoicePackSpec {
    const val PACK_ID = "nexa-multilingual-base"
    const val DISPLAY_NAME = "NEXA Multilingual Voice Pack"
    const val FILE_NAME = "nexa-multilingual-base.ggml"
    const val MODEL_FILE_NAME = "ggml-base.bin"
    // Do not enable downloading until the upstream revision and SHA-256 are verified
    // against the exact model artifact. An invented or floating checksum is unsafe.
    const val MODEL_SOURCE = "https://huggingface.co/ggerganov/whisper.cpp"
    const val DOWNLOAD_ENABLED = false
    const val MAX_DOWNLOAD_BYTES = 180L * 1024L * 1024L

    val LANGUAGE_CODES: Set<String> = setOf("en", "hi", "as")

    fun supportsLanguage(languageTag: String): Boolean {
        val primary = languageTag.trim().lowercase().substringBefore('-').substringBefore('_')
        return primary in LANGUAGE_CODES
    }
}
