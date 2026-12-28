package ai.nexa.personal.auth

import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.GoogleAuthProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun stateFromDetailsMapsGoogleEmailAndLocalCorrectly() {
        val googleState = NexaAuthManager.stateFromDetails(
            uid = "uid-google-1",
            email = "owner@gmail.com",
            displayName = "Owner",
            emailVerified = true,
            providerIds = listOf("firebase", GoogleAuthProvider.PROVIDER_ID),
            lastSyncedAtMs = 1_700_000_000_000L
        )
        assertTrue(googleState.isSignedIn)
        assertEquals(AuthProviderKind.GOOGLE, googleState.provider)
        assertEquals("owner@gmail.com", googleState.email)
        assertEquals(1_700_000_000_000L, googleState.lastSyncedAtMs)

        val emailState = NexaAuthManager.stateFromDetails(
            uid = "uid-email-1",
            email = "user@nexa.ai",
            displayName = "",
            emailVerified = false,
            providerIds = listOf("firebase", EmailAuthProvider.PROVIDER_ID),
            lastSyncedAtMs = 0L
        )
        assertTrue(emailState.isSignedIn)
        assertEquals(AuthProviderKind.EMAIL, emailState.provider)
        assertEquals(0L, emailState.lastSyncedAtMs)

        val localState = NexaAuthManager.stateFromDetails(
            uid = "",
            email = "",
            displayName = "",
            emailVerified = false,
            providerIds = emptyList(),
            lastSyncedAtMs = 0L
        )
        assertFalse(localState.isSignedIn)
        assertEquals(AuthProviderKind.LOCAL, localState.provider)
    }

    @Test
    fun formatSyncTimeReturnsEmptyWhenNeverSyncedAndFormatsWhenSynced() {
        assertEquals("", NexaAuthManager.formatSyncTime(0L))
        assertTrue(NexaAuthManager.formatSyncTime(1_700_000_000_000L).isNotBlank())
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
    fun credentialErrorMappingHandlesNoCredentialCancelProviderAndNetwork() {
        assertTrue(
            NexaAuthManager.mapCredentialError("NO_CREDENTIAL", null)
                .contains("no google account", ignoreCase = true)
        )
        assertTrue(
            NexaAuthManager.mapCredentialError("CANCELLED", null)
                .contains("cancelled", ignoreCase = true)
        )
        assertTrue(
            NexaAuthManager.mapCredentialError("PROVIDER_CONFIG", null)
                .contains("unavailable", ignoreCase = true)
        )
        assertTrue(
            NexaAuthManager.mapCredentialError("INTERRUPTED", null)
                .contains("interrupted", ignoreCase = true)
        )
        assertTrue(
            NexaAuthManager.mapCredentialError("NETWORK", null)
                .contains("network", ignoreCase = true)
        )
    }

    @Test
    fun missingFirebaseMessageMentionsGoogleServicesJson() {
        assertTrue(NexaAuthManager.MISSING_FIREBASE_MSG.contains("google-services.json"))
    }
}
