package ai.nexa.personal.auth

import android.content.Context
import android.util.Patterns
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import ai.nexa.personal.core.NexaPrefs
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

sealed class AuthResult {
    data class Success(val email: String, val emailVerified: Boolean) : AuthResult()
    data class Notice(val message: String) : AuthResult()
    data class Error(val message: String) : AuthResult()
}

/**
 * Firebase Authentication + Android Credential Manager integration.
 * Fails closed with explicit owner setup instructions if google-services.json
 * is not configured; never invents credentials or substitutes another provider.
 */
object NexaAuthManager {

    fun isFirebaseConfigured(context: Context): Boolean {
        val app = context.applicationContext
        if (FirebaseApp.getApps(app).isNotEmpty()) return true
        val apiKeyId = app.resources.getIdentifier("google_api_key", "string", app.packageName)
        val appId = app.resources.getIdentifier("google_app_id", "string", app.packageName)
        if (apiKeyId != 0 && appId != 0) {
            return runCatching { FirebaseApp.initializeApp(app) != null }.getOrDefault(false)
        }
        return false
    }

    fun webClientId(context: Context): String? {
        val app = context.applicationContext
        val id = app.resources.getIdentifier("default_web_client_id", "string", app.packageName)
        if (id == 0) return null
        return runCatching { app.getString(id) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun currentUser(context: Context): FirebaseUser? {
        if (!isFirebaseConfigured(context)) return null
        return runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()
    }

    fun isSignedIn(context: Context): Boolean {
        val user = currentUser(context) ?: return false
        return !user.isAnonymous
    }

    fun validateEmail(email: String): String? {
        val trimmed = email.trim()
        if (trimmed.isBlank()) return "Enter your email address."
        if (!Patterns.EMAIL_ADDRESS.matcher(trimmed).matches()) return "Enter a valid email address."
        return null
    }

    fun validatePassword(password: String): String? {
        if (password.length < 8) return "Password must be at least 8 characters."
        if (!password.any { it.isDigit() } || !password.any { it.isLetter() }) {
            return "Password must include both letters and numbers."
        }
        return null
    }

    suspend fun signInWithGoogle(activityContext: Context): AuthResult {
        if (!isFirebaseConfigured(activityContext)) {
            return AuthResult.Error(MISSING_FIREBASE_MSG)
        }
        val serverClientId = webClientId(activityContext)
            ?: return AuthResult.Error("Google Sign-In requires default_web_client_id from google-services.json (enable Google provider in Firebase Console).")
        return try {
            val googleIdOption = GetGoogleIdOption.Builder()
                .setFilterByAuthorizedAccounts(false)
                .setServerClientId(serverClientId)
                .build()
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(googleIdOption)
                .build()
            val credentialManager = CredentialManager.create(activityContext)
            val result = credentialManager.getCredential(activityContext, request)
            val credential = result.credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val tokenCred = GoogleIdTokenCredential.createFrom(credential.data)
                val firebaseCred = GoogleAuthProvider.getCredential(tokenCred.idToken, null)
                signInFirebaseCredential(firebaseCred)
            } else {
                AuthResult.Error("Unsupported credential type returned by Google.")
            }
        } catch (_: GetCredentialCancellationException) {
            AuthResult.Error("Google sign-in cancelled.")
        } catch (e: Exception) {
            AuthResult.Error(e.localizedMessage ?: "Google sign-in failed.")
        }
    }

    private suspend fun signInFirebaseCredential(credential: com.google.firebase.auth.AuthCredential): AuthResult =
        suspendCancellableCoroutine { cont ->
            FirebaseAuth.getInstance().signInWithCredential(credential)
                .addOnSuccessListener { res ->
                    val email = res.user?.email.orEmpty()
                    NexaPrefs.authEmail = email
                    NexaPrefs.onboardingCompleted = true
                    if (cont.isActive) cont.resume(AuthResult.Success(email, res.user?.isEmailVerified == true))
                }
                .addOnFailureListener { err ->
                    if (cont.isActive) cont.resume(AuthResult.Error(err.localizedMessage ?: "Firebase Google auth failed."))
                }
        }

    suspend fun signInWithEmail(context: Context, email: String, password: String): AuthResult {
        validateEmail(email)?.let { return AuthResult.Error(it) }
        if (password.isBlank()) return AuthResult.Error("Enter your password.")
        if (!isFirebaseConfigured(context)) return AuthResult.Error(MISSING_FIREBASE_MSG)

        return suspendCancellableCoroutine { cont ->
            FirebaseAuth.getInstance().signInWithEmailAndPassword(email.trim(), password)
                .addOnSuccessListener { res ->
                    val user = res.user
                    val resolvedEmail = user?.email ?: email.trim()
                    NexaPrefs.authEmail = resolvedEmail
                    NexaPrefs.onboardingCompleted = true
                    if (cont.isActive) cont.resume(AuthResult.Success(resolvedEmail, user?.isEmailVerified == true))
                }
                .addOnFailureListener { err ->
                    if (cont.isActive) cont.resume(AuthResult.Error(err.localizedMessage ?: "Email sign-in failed."))
                }
        }
    }

    suspend fun registerWithEmail(context: Context, email: String, password: String): AuthResult {
        validateEmail(email)?.let { return AuthResult.Error(it) }
        validatePassword(password)?.let { return AuthResult.Error(it) }
        if (!isFirebaseConfigured(context)) return AuthResult.Error(MISSING_FIREBASE_MSG)

        return suspendCancellableCoroutine { cont ->
            FirebaseAuth.getInstance().createUserWithEmailAndPassword(email.trim(), password)
                .addOnSuccessListener { res ->
                    val user = res.user
                    user?.sendEmailVerification()
                    val resolvedEmail = user?.email ?: email.trim()
                    NexaPrefs.authEmail = resolvedEmail
                    NexaPrefs.onboardingCompleted = true
                    if (cont.isActive) cont.resume(AuthResult.Success(resolvedEmail, user?.isEmailVerified == true))
                }
                .addOnFailureListener { err ->
                    if (cont.isActive) cont.resume(AuthResult.Error(err.localizedMessage ?: "Registration failed."))
                }
        }
    }

    suspend fun sendPasswordReset(context: Context, email: String): AuthResult {
        validateEmail(email)?.let { return AuthResult.Error(it) }
        if (!isFirebaseConfigured(context)) return AuthResult.Error(MISSING_FIREBASE_MSG)

        return suspendCancellableCoroutine { cont ->
            FirebaseAuth.getInstance().sendPasswordResetEmail(email.trim())
                .addOnSuccessListener {
                    if (cont.isActive) cont.resume(AuthResult.Notice("Password reset email sent to ${email.trim()}."))
                }
                .addOnFailureListener { err ->
                    if (cont.isActive) cont.resume(AuthResult.Error(err.localizedMessage ?: "Could not send password reset email."))
                }
        }
    }

    fun signOut(context: Context) {
        if (isFirebaseConfigured(context)) {
            runCatching { FirebaseAuth.getInstance().signOut() }
        }
        NexaPrefs.authEmail = ""
    }

    const val MISSING_FIREBASE_MSG =
        "Firebase Auth is not configured in this build. Add google-services.json (with Google & Email/Password providers enabled in Firebase Console) to android-native/app/ and rebuild."
}
