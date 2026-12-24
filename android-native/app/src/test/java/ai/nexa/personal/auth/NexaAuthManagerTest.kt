package ai.nexa.personal.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaAuthManagerTest {
    @Test
    fun emailValidationRejectsBlankAndMalformedAddresses() {
        assertNotNull(NexaAuthManager.validateEmail(""))
        assertNotNull(NexaAuthManager.validateEmail("   "))
        assertNotNull(NexaAuthManager.validateEmail("not-an-email"))
        assertNotNull(NexaAuthManager.validateEmail("user@domain"))
        assertNull(NexaAuthManager.validateEmail("owner@nexa.ai"))
    }

    @Test
    fun passwordValidationEnforcesLengthAndAlphanumericRules() {
        assertNotNull(NexaAuthManager.validatePassword("short1"))
        assertNotNull(NexaAuthManager.validatePassword("onlyletters"))
        assertNotNull(NexaAuthManager.validatePassword("12345678"))
        assertNull(NexaAuthManager.validatePassword("NexaPass2026"))
    }

    @Test
    fun firebaseErrorMappingPreservesMessageAndFallback() {
        assertEquals(
            "Network unavailable",
            NexaAuthManager.mapFirebaseError(IllegalStateException("Network unavailable"), "fallback")
        )
        assertEquals(
            "fallback",
            NexaAuthManager.mapFirebaseError(RuntimeException(), "fallback")
        )
    }

    @Test
    fun missingFirebaseMessageMentionsGoogleServicesJson() {
        assertTrue(NexaAuthManager.MISSING_FIREBASE_MSG.contains("google-services.json"))
    }
}
