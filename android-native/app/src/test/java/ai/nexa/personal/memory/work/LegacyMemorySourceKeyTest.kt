package ai.nexa.personal.memory.work

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class LegacyMemorySourceKeyTest {
    @Test fun turnKeysAreStableAndNamespaced() {
        assertEquals(LegacyMemorySourceKey.turn(42), LegacyMemorySourceKey.turn(42))
        assertNotEquals(LegacyMemorySourceKey.turn(42), LegacyMemorySourceKey.fact("42"))
    }

    @Test fun userNamesCannotCollideThroughSeparators() {
        assertNotEquals(
            LegacyMemorySourceKey.fact("a:b"),
            LegacyMemorySourceKey.fact("a/b")
        )
        assertNotEquals(
            LegacyMemorySourceKey.fact("same"),
            LegacyMemorySourceKey.alias("same")
        )
    }

    @Test fun unicodeNamesProduceStableKeys() {
        val first = LegacyMemorySourceKey.fact("মোৰ নাম")
        val second = LegacyMemorySourceKey.fact("মোৰ নাম")
        assertEquals(first, second)
        assertEquals(true, first.startsWith("legacy-fact:"))
    }

    @Test fun emptyAndNonEmptyNamesRemainDistinct() {
        assertNotEquals(LegacyMemorySourceKey.fact(""), LegacyMemorySourceKey.fact(" "))
    }
}
