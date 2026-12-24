package ai.nexa.personal.auth

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class NexaAuthManagerTest {
    @Test
    fun passwordValidationEnforcesLengthAndAlphanumericRules() {
        assertNotNull(NexaAuthManager.validatePassword("short1"))
        assertNotNull(NexaAuthManager.validatePassword("onlyletters"))
        assertNotNull(NexaAuthManager.validatePassword("12345678"))
        assertNull(NexaAuthManager.validatePassword("NexaPass2026"))
    }
}
