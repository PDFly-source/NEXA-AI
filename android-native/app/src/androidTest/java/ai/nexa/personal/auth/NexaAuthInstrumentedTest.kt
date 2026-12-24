package ai.nexa.personal.auth

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NexaAuthInstrumentedTest {
    @Test
    fun firebaseIsConfiguredWithGoogleServicesJsonAndWebClientId() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        assertTrue(NexaAuthManager.isFirebaseConfigured(ctx))
        assertNotNull(NexaAuthManager.webClientId(ctx))
        assertFalse(NexaAuthManager.isSignedIn(ctx))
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
    }
}
