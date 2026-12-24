package ai.nexa.personal.memory.vector

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class MiniLmWordPieceTokenizerTest {
    private val vocab = listOf(
        "[PAD]", "[UNK]", "[CLS]", "[SEP]", "hello", "world", "!", "cafe",
        "play", "##ing", "nexa", ","
    ).withIndex().associate { it.value to it.index }

    @Test
    fun emitsBertSpecialTokensAndFixedLengthAttentionMask() {
        val encoded = MiniLmWordPieceTokenizer(vocab, 8).encode("hello world")
        assertArrayEquals(longArrayOf(2, 4, 5, 3, 0, 0, 0, 0), encoded.inputIds)
        assertArrayEquals(longArrayOf(1, 1, 1, 1, 0, 0, 0, 0), encoded.attentionMask)
    }

    @Test
    fun splitsPunctuationAndGreedyWordPieces() {
        val encoded = MiniLmWordPieceTokenizer(vocab, 8).encode("playing, hello!")
        assertArrayEquals(longArrayOf(2, 8, 9, 11, 4, 6, 3, 0), encoded.inputIds)
        assertEquals(7L, encoded.attentionMask.sum())
    }

    @Test
    fun lowercasesAndStripsCombiningAccents() {
        val encoded = MiniLmWordPieceTokenizer(vocab, 8).encode("CAFÉ")
        assertArrayEquals(longArrayOf(2, 7, 3, 0, 0, 0, 0, 0), encoded.inputIds)
    }

    @Test
    fun unknownWordUsesUnknownTokenAndSequenceIsTruncated() {
        val encoded = MiniLmWordPieceTokenizer(vocab, 5).encode("unknown hello world nexa")
        assertArrayEquals(longArrayOf(2, 1, 4, 5, 3), encoded.inputIds)
        assertArrayEquals(longArrayOf(1, 1, 1, 1, 1), encoded.attentionMask)
    }
}
