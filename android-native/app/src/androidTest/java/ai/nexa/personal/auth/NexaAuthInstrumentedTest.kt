package ai.nexa.personal.auth

import ai.nexa.personal.core.NexaPrefs
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NexaAuthInstrumentedTest {
    @Test
    fun firebaseIsConfiguredWithGoogleServicesJsonAndReactiveLocalFallback() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        assertTrue(NexaAuthManager.ensureInitialized(ctx))
        assertNotNull(NexaAuthManager.webClientId(ctx))
        assertFalse(NexaAuthManager.isSignedIn(ctx))
        assertEquals(AuthProviderKind.LOCAL, NexaAuthManager.authState.value.provider)
        assertEquals(0L, NexaAuthManager.authState.value.lastSyncedAtMs)
    }

    @Test
    fun deleteAccountFailsHonestlyWhenSignedOut() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val result = NexaAuthManager.deleteAccount(ctx)
        assertTrue(result is AuthResult.Error)
    }

    @Test
    fun onboardingPersistenceHandlesFreshInstallUpgradeAndProcessRestoration() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        NexaPrefs.init(ctx)
        val prevCompleted = NexaPrefs.onboardingCompleted
        val prevVersion = NexaPrefs.onboardingVersion
        val prevStep = NexaPrefs.onboardingStep
        try {
            // 1. Fresh install -> shows onboarding
            NexaPrefs.onboardingCompleted = false
            NexaPrefs.onboardingVersion = 0
            NexaPrefs.onboardingStep = 0
            assertTrue(NexaPrefs.shouldShowOnboarding())
            assertTrue(NexaAuthManager.shouldShowAuthGate(ctx))

            // 2. Upgrade from v1.1.3 (old flag set, version=0) -> does NOT permanently skip
            NexaPrefs.onboardingCompleted = true
            NexaPrefs.onboardingVersion = 0
            assertTrue(NexaPrefs.shouldShowOnboarding())

            // 3. Process kill / restart mid-onboarding -> step persists
            NexaPrefs.onboardingStep = 2
            assertEquals(2, NexaPrefs.onboardingStep)

            // 4. Completion persists and survives sign-out
            NexaPrefs.markOnboardingCompleted()
            assertFalse(NexaPrefs.shouldShowOnboarding())
            assertEquals(NexaPrefs.CURRENT_ONBOARDING_VERSION, NexaPrefs.onboardingVersion)
            NexaAuthManager.signOut(ctx)
            assertFalse(NexaPrefs.shouldShowOnboarding())
        } finally {
            NexaPrefs.onboardingCompleted = prevCompleted
            NexaPrefs.onboardingVersion = prevVersion
            NexaPrefs.onboardingStep = prevStep
        }
    }

    @Test
    fun firebaseExceptionMappingProducesClearMessagesOnAndroid() {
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
        assertTrue(
            NexaAuthManager.mapFirebaseError(
                FirebaseAuthRecentLoginRequiredException("ERROR_REQUIRES_RECENT_LOGIN", "reauth"),
                "fallback"
            ).contains("sign in again", ignoreCase = true)
        )
    }
}
