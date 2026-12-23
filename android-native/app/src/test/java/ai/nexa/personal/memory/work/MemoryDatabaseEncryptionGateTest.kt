package ai.nexa.personal.memory.work

import org.junit.Assert.assertFalse
import org.junit.Test

class MemoryDatabaseEncryptionGateTest {
    @Test fun legacyMigrationRemainsBlockedUntilDatabaseEncryptionIsVerified() {
        assertFalse(MemoryDatabaseEncryption.isVerified)
    }
}
