package ai.nexa.personal.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HybridMemoryRankingTest {
    @Test fun fusesLexicalAndSemanticRanks() {
        val ranked = HybridMemoryRanking.merge(
            lexicalKeys = listOf("lexical-only", "shared", "lexical-last"),
            semanticKeys = listOf("semantic-only", "shared", "semantic-last")
        )
        assertEquals("shared", ranked.first().sourceKey)
        assertEquals(2, ranked.first().lexicalRank)
        assertEquals(2, ranked.first().semanticRank)
    }

    @Test fun deduplicatesRepeatedKeysWithinEachRetriever() {
        val ranked = HybridMemoryRanking.merge(
            lexicalKeys = listOf("a", "a", "b"),
            semanticKeys = listOf("b", "b", "c")
        )
        assertEquals(3, ranked.size)
        assertEquals(1, ranked.first().lexicalRank)
        assertEquals(1, ranked.first().semanticRank)
    }

    @Test fun lexicalOnlyFallbackReturnsStableRanking() {
        val ranked = HybridMemoryRanking.merge(listOf("a", "b"), emptyList())
        assertEquals(listOf("a", "b"), ranked.map { it.sourceKey })
        assertTrue(ranked.all { it.semanticRank == null })
    }
}
