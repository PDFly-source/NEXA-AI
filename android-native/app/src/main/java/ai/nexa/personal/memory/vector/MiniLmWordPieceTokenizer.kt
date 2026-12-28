package ai.nexa.personal.memory.vector

import java.text.Normalizer
import java.util.Locale

/**
 * BERT uncased BasicTokenizer + greedy WordPiece for the pinned MiniLM tokenizer.json vocab.
 * The tokenizer intentionally has no network or platform dependencies.
 */
internal class MiniLmWordPieceTokenizer(
    private val vocabulary: Map<String, Int>,
    private val maxLength: Int = 128
) {
    private val unknownId = vocabulary["[UNK]"] ?: error("Tokenizer vocab has no [UNK]")
    private val clsId = vocabulary["[CLS]"] ?: error("Tokenizer vocab has no [CLS]")
    private val sepId = vocabulary["[SEP]"] ?: error("Tokenizer vocab has no [SEP]")
    private val padId = vocabulary["[PAD]"] ?: error("Tokenizer vocab has no [PAD]")

    data class Encoded(val inputIds: LongArray, val attentionMask: LongArray)

    init {
        require(maxLength >= 3)
    }

    fun encode(text: String): Encoded {
        val pieces = basicTokens(text).flatMap(::wordPieces).take(maxLength - 2)
        val ids = LongArray(maxLength) { padId.toLong() }
        val mask = LongArray(maxLength)
        var cursor = 0
        ids[cursor] = clsId.toLong()
        mask[cursor++] = 1
        for (piece in pieces) {
            ids[cursor] = (vocabulary[piece] ?: unknownId).toLong()
            mask[cursor++] = 1
        }
        ids[cursor] = sepId.toLong()
        mask[cursor] = 1
        return Encoded(ids, mask)
    }

    private fun basicTokens(input: String): List<String> {
        val normalized = Normalizer.normalize(input.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .filterNot { Character.getType(it) == Character.NON_SPACING_MARK.toInt() }
        val result = ArrayList<String>()
        val current = StringBuilder()
        fun flush() {
            if (current.isNotEmpty()) {
                result += current.toString()
                current.setLength(0)
            }
        }
        var offset = 0
        while (offset < normalized.length) {
            val cp = normalized.codePointAt(offset)
            offset += Character.charCount(cp)
            when {
                Character.isWhitespace(cp) || Character.isSpaceChar(cp) || isControl(cp) -> flush()
                isPunctuation(cp) || isCjk(cp) -> {
                    flush()
                    result += String(Character.toChars(cp))
                }
                else -> current.appendCodePoint(cp)
            }
        }
        flush()
        return result
    }

    private fun wordPieces(token: String): List<String> {
        val chars = token.codePoints().toArray()
        if (chars.size > 100) return listOf("[UNK]")
        val output = ArrayList<String>()
        var start = 0
        while (start < chars.size) {
            var end = chars.size
            var found: String? = null
            while (start < end) {
                val raw = buildString {
                    for (i in start until end) appendCodePoint(chars[i])
                }
                val candidate = if (start == 0) raw else "##$raw"
                if (vocabulary.containsKey(candidate)) {
                    found = candidate
                    break
                }
                end--
            }
            if (found == null) return listOf("[UNK]")
            output += found
            start = end
        }
        return output
    }

    private fun isControl(cp: Int): Boolean {
        if (cp == '\t'.code || cp == '\n'.code || cp == '\r'.code) return false
        val type = Character.getType(cp)
        return type == Character.CONTROL.toInt() || type == Character.FORMAT.toInt()
    }

    private fun isPunctuation(cp: Int): Boolean {
        val type = Character.getType(cp)
        return type in setOf(
            Character.CONNECTOR_PUNCTUATION.toInt(),
            Character.DASH_PUNCTUATION.toInt(),
            Character.START_PUNCTUATION.toInt(),
            Character.END_PUNCTUATION.toInt(),
            Character.INITIAL_QUOTE_PUNCTUATION.toInt(),
            Character.FINAL_QUOTE_PUNCTUATION.toInt(),
            Character.OTHER_PUNCTUATION.toInt()
        ) || cp in 33..47 || cp in 58..64 || cp in 91..96 || cp in 123..126
    }

    private fun isCjk(cp: Int): Boolean =
        cp in 0x4E00..0x9FFF || cp in 0x3400..0x4DBF ||
            cp in 0x20000..0x2A6DF || cp in 0x2A700..0x2B73F ||
            cp in 0x2B740..0x2B81F || cp in 0x2B820..0x2CEAF ||
            cp in 0xF900..0xFAFF || cp in 0x2F800..0x2FA1F
}
