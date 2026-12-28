package ai.nexa.personal.memory.room

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MemorySearchQueryTest {
    @Test fun buildsQuotedEnglishTerms() {
        assertEquals("\"remember\" AND \"my\" AND \"project\"", MemorySearchQuery.toFts5Expression("remember my project"))
    }

    @Test fun preservesAssameseAndCombiningMarks() {
        assertEquals("\"মোৰ\" AND \"নাম\"", MemorySearchQuery.toFts5Expression("মোৰ নাম"))
    }

    @Test fun preservesHindiTerms() {
        assertEquals("\"मेरा\" AND \"नाम\"", MemorySearchQuery.toFts5Expression("मेरा नाम"))
    }

    @Test fun ignoresFtsOperatorsAndPunctuation() {
        assertEquals("\"hello\" AND \"world\"", MemorySearchQuery.toFts5Expression("hello OR world; NOT *"))
    }

    @Test fun returnsNullForPunctuationOnlyInput() {
        assertNull(MemorySearchQuery.toFts5Expression("!!! *** ---"))
    }

    @Test fun capsAndDeduplicatesTerms() {
        assertEquals("\"a\" AND \"b\" AND \"c\"", MemorySearchQuery.toFts5Expression("a b a c"))
    }
}
