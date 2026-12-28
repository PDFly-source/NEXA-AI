package ai.nexa.personal.memory.work

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class MemoryDatabaseEncryptionGateTest {
    @Test fun legacySourceKeysAreStableForRetry() {
        assertEquals(LegacyMemorySourceKey.turn(42), LegacyMemorySourceKey.turn(42))
        assertEquals(LegacyMemorySourceKey.fact("owner"), LegacyMemorySourceKey.fact("owner"))
    }

    @Test fun legacySourceKeysAreNamespacedAndCollisionResistant() {
        assertNotEquals(LegacyMemorySourceKey.fact("same"), LegacyMemorySourceKey.alias("same"))
        assertNotEquals(LegacyMemorySourceKey.fact("a:b"), LegacyMemorySourceKey.fact("a"))
        assertNotEquals(LegacyMemorySourceKey.turn(1), LegacyMemorySourceKey.turn(2))
    }
}
