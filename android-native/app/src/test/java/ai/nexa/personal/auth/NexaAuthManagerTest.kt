package ai.nexa.personal.auth

import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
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
    fun firebaseErrorMappingProducesClearUserMessages() {
        assertTrue(
            NexaAuthManager.mapFirebaseError(
                FirebaseAuthUserCollisionException("ERROR_EMAIL_ALREADY_IN_USE", "dup"),
                "fallback"
            ).contains("already exists", ignoreCase = true)
        )
        assertTrue(
            NexaAuthManager.mapFirebaseError(
                FirebaseAuthWeakPasswordException("ERROR_WEAK_PASSWORD", "weak", "too short"),
                "fallback"
            ).contains("weak", ignoreCase = true)
        )
        assertTrue(
            NexaAuthManager.mapFirebaseError(
                FirebaseAuthInvalidCredentialsException("ERROR_INVALID_CREDENTIAL", "bad"),
                "fallback"
            ).contains("invalid email or password", ignoreCase = true)
        )
        assertTrue(
            NexaAuthManager.mapFirebaseError(
                FirebaseAuthInvalidUserException("ERROR_USER_NOT_FOUND", "missing"),
                "fallback"
            ).contains("no account found", ignoreCase = true)
        )
    }

    @Test
    fun missingFirebaseMessageMentionsGoogleServicesJson() {
        assertTrue(NexaAuthManager.MISSING_FIREBASE_MSG.contains("google-services.json"))
    }
}
