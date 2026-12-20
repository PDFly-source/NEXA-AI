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
    const val MODEL_REVISION = "0b364b566045a405be7225ee1e415a073e04da77"
    const val DOWNLOAD_URL =
        "https://huggingface.co/ggerganov/whisper.cpp/resolve/$MODEL_REVISION/$MODEL_FILE_NAME"
    const val SHA256 = "60ed5bc3dd14eea856493d334349b405782ddcaf0028d4b5df4088345fba2efe"
    const val EXPECTED_BYTES = 155_189_000L
    const val MAX_DOWNLOAD_BYTES = 180L * 1024L * 1024L

    val LANGUAGE_CODES: Set<String> = setOf("en", "hi", "as")

    fun supportsLanguage(languageTag: String): Boolean {
        val primary = languageTag.trim().lowercase().substringBefore('-').substringBefore('_')
        return primary in LANGUAGE_CODES
    }
}
