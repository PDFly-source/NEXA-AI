package ai.nexa.personal.auth

import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialInterruptedException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.NoCredentialException
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.memory.room.RoomBackedNexaMemory
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

enum class AuthProviderKind {
    LOCAL,
    GOOGLE,
    EMAIL
}

data class NexaAuthState(
    val isSignedIn: Boolean = false,
    val provider: AuthProviderKind = AuthProviderKind.LOCAL,
    val uid: String = "",
    val email: String = "",
    val displayName: String = "",
    val emailVerified: Boolean = false,
    val lastSyncedAtMs: Long = 0L,
    val syncStatus: String = ""
)

sealed class AuthResult {
    data class Success(val email: String, val emailVerified: Boolean) : AuthResult()
    data class Notice(val message: String) : AuthResult()
    data class Error(val message: String, val requiresRecentLogin: Boolean = false) : AuthResult()
}

/**
 * Single reactive source of truth for Firebase Authentication + Android Credential Manager.
 *
 * - FirebaseAuth.currentUser is authoritative for authenticated identity (Google vs Email vs Local).
 * - AuthStateListener keeps Settings, Profile, and Home synchronized across sign-in, sign-out,
 *   token revocation, account deletion, and process restoration.
 * - Local encrypted Room/SQLCipher memory remains independent of cloud authentication.
 */
object NexaAuthManager {

    private val listenerRegistered = AtomicBoolean(false)
    @Volatile
    private var testAuthStateOverride = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _authState = MutableStateFlow(NexaAuthState())
    val authState: StateFlow<NexaAuthState> = _authState.asStateFlow()

    fun ensureInitialized(context: Context): Boolean {
        val configured = isFirebaseConfigured(context)
        if (!configured) {
            if (!testAuthStateOverride) {
                _authState.value = NexaAuthState()
            }
            return false
        }
        val auth = runCatching { FirebaseAuth.getInstance() }.getOrNull() ?: return false
        if (listenerRegistered.compareAndSet(false, true)) {
            auth.addAuthStateListener { firebaseAuth ->
                if (!testAuthStateOverride) {
                    refreshAuthState(firebaseAuth.currentUser)
                }
            }
        }
        if (!testAuthStateOverride) {
            refreshAuthState(auth.currentUser)
        }
        return true
    }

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
        if (!ensureInitialized(context)) return null
        return runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()
    }

    fun isSignedIn(context: Context): Boolean {
        val user = currentUser(context) ?: return false
        return !user.isAnonymous
    }

    fun refreshAuthState(user: FirebaseUser? = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()) {
        if (user == null || user.isAnonymous) {
            NexaPrefs.authEmail = ""
            _authState.value = NexaAuthState(
                isSignedIn = false,
                provider = AuthProviderKind.LOCAL
            )
            return
        }
        val providerIds = user.providerData.map { it.providerId }
        val resolvedEmail = user.email
            ?: user.providerData.firstOrNull { !it.email.isNullOrBlank() }?.email
            ?: ""
        if (resolvedEmail.isNotBlank()) {
            NexaPrefs.authEmail = resolvedEmail
        }
        _authState.value = stateFromDetails(
            uid = user.uid,
            email = resolvedEmail,
            displayName = user.displayName.orEmpty(),
            emailVerified = user.isEmailVerified,
            providerIds = providerIds,
            lastSyncedAtMs = NexaPrefs.lastCloudSyncAt,
            syncStatus = _authState.value.syncStatus
        )
    }

    @androidx.annotation.VisibleForTesting
    internal fun setTestAuthState(state: NexaAuthState) {
        testAuthStateOverride = state.isSignedIn
        _authState.value = state
    }

    internal fun stateFromDetails(
        uid: String,
        email: String,
        displayName: String,
        emailVerified: Boolean,
        providerIds: List<String>,
        lastSyncedAtMs: Long,
        syncStatus: String = ""
    ): NexaAuthState {
        if (uid.isBlank()) {
            return NexaAuthState(isSignedIn = false, provider = AuthProviderKind.LOCAL)
        }
        val provider = when {
            GoogleAuthProvider.PROVIDER_ID in providerIds -> AuthProviderKind.GOOGLE
            EmailAuthProvider.PROVIDER_ID in providerIds -> AuthProviderKind.EMAIL
            else -> AuthProviderKind.EMAIL
        }
        return NexaAuthState(
            isSignedIn = true,
            provider = provider,
            uid = uid,
            email = email,
            displayName = displayName,
            emailVerified = emailVerified,
            lastSyncedAtMs = lastSyncedAtMs,
            syncStatus = syncStatus
        )
    }

    fun notifySyncSuccess(syncedAtMs: Long, statusMessage: String = "Synced") {
        NexaPrefs.lastCloudSyncAt = syncedAtMs
        val current = _authState.value
        if (current.isSignedIn) {
            _authState.value = current.copy(
                lastSyncedAtMs = syncedAtMs,
                syncStatus = statusMessage
            )
        }
    }

    fun formatSyncTime(timestampMs: Long): String {
        if (timestampMs <= 0L) return ""
        return SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(timestampMs))
    }

    /**
     * Routes startup through:
     * 1) 3-screen onboarding if never completed (or upgraded from v1.1.3 before version 2).
     * 2) Auth step if Firebase is configured and no authenticated user is signed in.
     */
    fun shouldShowAuthGate(context: Context): Boolean {
        if (NexaPrefs.shouldShowOnboarding()) return true
        return ensureInitialized(context) && !isSignedIn(context)
    }

    /** Validates the persisted Firebase session and refreshes the ID token if needed. */
    suspend fun validateSession(context: Context): Boolean {
        val user = currentUser(context) ?: run {
            refreshAuthState(null)
            return false
        }
        return suspendCancellableCoroutine { cont ->
            user.getIdToken(false)
                .addOnSuccessListener {
                    refreshAuthState(user)
                    if (cont.isActive) cont.resume(true)
                }
                .addOnFailureListener {
                    signOut(context)
                    if (cont.isActive) cont.resume(false)
                }
        }
    }

    private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

    fun validateEmail(email: String): String? {
        val trimmed = email.trim()
        if (trimmed.isBlank()) return "Enter your email address."
        if (!EMAIL_REGEX.matches(trimmed)) return "Enter a valid email address."
        return null
    }

    fun validatePassword(password: String): String? {
        if (password.length < 8) return "Password must be at least 8 characters."
        if (!password.any { it.isDigit() } || !password.any { it.isLetter() }) {
            return "Password must include both letters and numbers."
        }
        return null
    }

    private tailrec fun Context.findActivity(): android.app.Activity? = when (this) {
        is android.app.Activity -> this
        is android.content.ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    suspend fun signInWithGoogle(activityContext: Context): AuthResult {
        if (!ensureInitialized(activityContext)) {
            return AuthResult.Error(MISSING_FIREBASE_MSG)
        }
        val serverClientId = webClientId(activityContext)
            ?: return AuthResult.Error("Google Sign-In requires default_web_client_id from google-services.json (enable Google provider in Firebase Console).")

        val uiContext = activityContext.findActivity() ?: activityContext
        val credentialManager = CredentialManager.create(uiContext)
        val signInWithGoogleOption = GetSignInWithGoogleOption.Builder(serverClientId).build()
        val buttonRequest = GetCredentialRequest.Builder()
            .addCredentialOption(signInWithGoogleOption)
            .build()

        return try {
            val result = try {
                credentialManager.getCredential(uiContext, buttonRequest)
            } catch (_: NoCredentialException) {
                val googleIdOption = GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(false)
                    .setAutoSelectEnabled(false)
                    .setServerClientId(serverClientId)
                    .build()
                val fallbackRequest = GetCredentialRequest.Builder()
                    .addCredentialOption(googleIdOption)
                    .build()
                credentialManager.getCredential(uiContext, fallbackRequest)
            }
            val credential = result.credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val tokenCred = GoogleIdTokenCredential.createFrom(credential.data)
                val firebaseCred = GoogleAuthProvider.getCredential(tokenCred.idToken, null)
                signInFirebaseCredential(activityContext, firebaseCred)
            } else {
                AuthResult.Error("Unsupported credential type returned by Google.")
            }
        } catch (_: GetCredentialCancellationException) {
            AuthResult.Error(mapCredentialError("CANCELLED", null))
        } catch (e: NoCredentialException) {
            AuthResult.Error(mapCredentialError("NO_CREDENTIAL", e.errorMessage?.toString()))
        } catch (e: GetCredentialProviderConfigurationException) {
            AuthResult.Error(mapCredentialError("PROVIDER_CONFIG", e.errorMessage?.toString()))
        } catch (e: GetCredentialInterruptedException) {
            AuthResult.Error(mapCredentialError("INTERRUPTED", e.errorMessage?.toString()))
        } catch (e: FirebaseNetworkException) {
            AuthResult.Error(mapCredentialError("NETWORK", e.localizedMessage))
        } catch (e: GetCredentialException) {
            AuthResult.Error(e.errorMessage?.toString()?.takeIf { it.isNotBlank() } ?: "Google sign-in failed.")
        } catch (e: Exception) {
            AuthResult.Error(mapFirebaseError(e, "Google sign-in failed."))
        }
    }

    internal fun mapCredentialError(kind: String, detail: String?): String = when (kind) {
        "CANCELLED" -> "Google sign-in cancelled."
        "NO_CREDENTIAL" -> "No Google account available on this device, or this APK's signing fingerprint is not authorized in Firebase."
        "PROVIDER_CONFIG" -> "Google Sign-In is unavailable on this device (Google Play Services / Credential Manager not configured)."
        "INTERRUPTED" -> "Google sign-in was interrupted. Please try again."
        "NETWORK" -> "Network error while signing in. Check your internet connection and try again."
        else -> detail?.takeIf { it.isNotBlank() } ?: "Google sign-in failed."
    }

    private suspend fun signInFirebaseCredential(
        context: Context,
        credential: com.google.firebase.auth.AuthCredential
    ): AuthResult =
        suspendCancellableCoroutine { cont ->
            FirebaseAuth.getInstance().signInWithCredential(credential)
                .addOnSuccessListener { res ->
                    val user = res.user
                    val appCtx = context.applicationContext
                    val prevUid = NexaPrefs.lastAuthenticatedUid
                    val newUid = user?.uid.orEmpty()
                    refreshAuthState(user)
                    NexaCloudAccountSync.notifyRestoringStarted()
                    scope.launch {
                        NexaAccountVault.switchActiveAccount(prevUid, newUid, appCtx)
                        val r = NexaFirestoreSync.restoreFromCloud(appCtx, forceOnSignIn = true)
                        if (r is SyncResult.Error) NexaAccountBackupWorker.enqueueRestore(appCtx)
                    }
                    val email = user?.email.orEmpty()
                    if (cont.isActive) cont.resume(AuthResult.Success(email, user?.isEmailVerified == true))
                }
                .addOnFailureListener { err ->
                    if (cont.isActive) cont.resume(AuthResult.Error(mapFirebaseError(err, "Firebase Google auth failed.")))
                }
        }

    suspend fun signInWithEmail(context: Context, email: String, password: String): AuthResult {
        validateEmail(email)?.let { return AuthResult.Error(it) }
        if (password.isBlank()) return AuthResult.Error("Enter your password.")
        if (!ensureInitialized(context)) return AuthResult.Error(MISSING_FIREBASE_MSG)

        return suspendCancellableCoroutine { cont ->
            FirebaseAuth.getInstance().signInWithEmailAndPassword(email.trim(), password)
                .addOnSuccessListener { res ->
                    val user = res.user
                    val appCtx = context.applicationContext
                    val prevUid = NexaPrefs.lastAuthenticatedUid
                    val newUid = user?.uid.orEmpty()
                    refreshAuthState(user)
                    NexaCloudAccountSync.notifyRestoringStarted()
                    scope.launch {
                        NexaAccountVault.switchActiveAccount(prevUid, newUid, appCtx)
                        val r = NexaFirestoreSync.restoreFromCloud(appCtx, forceOnSignIn = true)
                        if (r is SyncResult.Error) NexaAccountBackupWorker.enqueueRestore(appCtx)
                    }
                    val resolvedEmail = user?.email ?: email.trim()
                    if (cont.isActive) cont.resume(AuthResult.Success(resolvedEmail, user?.isEmailVerified == true))
                }
                .addOnFailureListener { err ->
                    if (cont.isActive) cont.resume(AuthResult.Error(mapFirebaseError(err, "Email sign-in failed.")))
                }
        }
    }

    suspend fun registerWithEmail(context: Context, email: String, password: String): AuthResult {
        validateEmail(email)?.let { return AuthResult.Error(it) }
        validatePassword(password)?.let { return AuthResult.Error(it) }
        if (!ensureInitialized(context)) return AuthResult.Error(MISSING_FIREBASE_MSG)

        return suspendCancellableCoroutine { cont ->
            FirebaseAuth.getInstance().createUserWithEmailAndPassword(email.trim(), password)
                .addOnSuccessListener { res ->
                    val user = res.user
                    val appCtx = context.applicationContext
                    val prevUid = NexaPrefs.lastAuthenticatedUid
                    val newUid = user?.uid.orEmpty()
                    user?.sendEmailVerification()
                    refreshAuthState(user)
                    scope.launch {
                        NexaAccountVault.switchActiveAccount(prevUid, newUid, appCtx)
                    }
                    val resolvedEmail = user?.email ?: email.trim()
                    if (cont.isActive) cont.resume(AuthResult.Success(resolvedEmail, user?.isEmailVerified == true))
                }
                .addOnFailureListener { err ->
                    if (cont.isActive) cont.resume(AuthResult.Error(mapFirebaseError(err, "Registration failed.")))
                }
        }
    }

    suspend fun resendVerificationEmail(context: Context): AuthResult {
        val user = currentUser(context) ?: return AuthResult.Error("Sign in first to verify your email.")
        return suspendCancellableCoroutine { cont ->
            user.sendEmailVerification()
                .addOnSuccessListener {
                    if (cont.isActive) cont.resume(AuthResult.Notice("Verification email sent to ${user.email ?: "your address"}."))
                }
                .addOnFailureListener { err ->
                    if (cont.isActive) cont.resume(AuthResult.Error(mapFirebaseError(err, "Could not send verification email.")))
                }
        }
    }

    suspend fun sendPasswordReset(context: Context, email: String): AuthResult {
        validateEmail(email)?.let { return AuthResult.Error(it) }
        if (!ensureInitialized(context)) return AuthResult.Error(MISSING_FIREBASE_MSG)

        return suspendCancellableCoroutine { cont ->
            FirebaseAuth.getInstance().sendPasswordResetEmail(email.trim())
                .addOnSuccessListener {
                    if (cont.isActive) cont.resume(AuthResult.Notice("Password reset email sent to ${email.trim()}."))
                }
                .addOnFailureListener { err ->
                    if (cont.isActive) cont.resume(AuthResult.Error(mapFirebaseError(err, "Could not send password reset email.")))
                }
        }
    }

    /**
     * Signs out from Firebase Auth after preserving the current account's encrypted per-UID vault
     * snapshot and attempting a bounded cloud flush. Active working state is then cleared so the
     * next signed-in account sees zero data from the previous user.
     */
    suspend fun signOutAndClearSession(context: Context): AuthResult {
        val appCtx = context.applicationContext
        val activeUid = currentUser(appCtx)?.uid ?: NexaPrefs.lastAuthenticatedUid
        if (activeUid.isNotBlank()) {
            NexaAccountVault.saveAccountSnapshot(activeUid, appCtx)
            kotlinx.coroutines.withTimeoutOrNull(4_000L) {
                runCatching { NexaCloudAccountSync.syncNow(appCtx) }
            }
        }
        if (isFirebaseConfigured(appCtx)) {
            val fbErr = runCatching { FirebaseAuth.getInstance().signOut() }.exceptionOrNull()
            if (fbErr != null) {
                return AuthResult.Error("Sign-out failed: ${fbErr.localizedMessage ?: "Firebase error"}")
            }
        }
        val credErr = withContext(Dispatchers.IO) {
            runCatching {
                CredentialManager.create(appCtx)
                    .clearCredentialState(ClearCredentialStateRequest())
            }.exceptionOrNull()
        }
        if (credErr != null && credErr !is androidx.credentials.exceptions.ClearCredentialUnsupportedException) {
            return AuthResult.Error("Failed to clear Google credential session: ${credErr.localizedMessage ?: "unknown error"}")
        }
        testAuthStateOverride = false
        NexaCloudAccountSync.lockRecoveryInMemory()
        if (activeUid.isNotBlank()) {
            NexaAccountVault.wipeActiveWorkingState(appCtx, cancelAlarms = true)
        } else {
            NexaPrefs.authEmail = ""
            NexaPrefs.lastCloudSyncAt = 0L
        }
        refreshAuthState(null)
        return AuthResult.Success(email = "", emailVerified = false)
    }

    /** Synchronous wrapper for non-UI session invalidation paths. */
    fun signOut(context: Context) {
        val appCtx = context.applicationContext
        val activeUid = currentUser(appCtx)?.uid ?: NexaPrefs.lastAuthenticatedUid
        if (activeUid.isNotBlank()) {
            NexaAccountVault.saveAccountSnapshot(activeUid, appCtx)
        }
        if (isFirebaseConfigured(appCtx)) {
            runCatching { FirebaseAuth.getInstance().signOut() }
        }
        scope.launch {
            runCatching {
                CredentialManager.create(appCtx)
                    .clearCredentialState(ClearCredentialStateRequest())
            }
            NexaCloudAccountSync.lockRecoveryInMemory()
            if (activeUid.isNotBlank()) {
                NexaAccountVault.wipeActiveWorkingState(appCtx, cancelAlarms = true)
            }
        }
        NexaPrefs.authEmail = ""
        NexaPrefs.lastCloudSyncAt = 0L
        refreshAuthState(null)
    }

    /**
     * Deletes the authenticated user's Cloudflare D1 account data and Firebase Auth account.
     * Prompts for reauthentication if Firebase requires a recent login, and never reports
     * success if deletion fails. Local encrypted memory is only cleared when deleteLocalMemory=true.
     */
    suspend fun deleteAccount(
        activityContext: Context,
        reauthPassword: String? = null,
        deleteLocalMemory: Boolean = false
    ): AuthResult {
        val user = currentUser(activityContext)
            ?: return AuthResult.Error("No signed-in cloud account to delete.")

        // Reauthenticate first if credentials were provided.
        val isGoogle = user.providerData.any { it.providerId == GoogleAuthProvider.PROVIDER_ID }
        if (!reauthPassword.isNullOrBlank() && !isGoogle && !user.email.isNullOrBlank()) {
            val reauthErr = reauthenticateWithCredential(user, EmailAuthProvider.getCredential(user.email!!, reauthPassword))
            if (reauthErr != null) return reauthErr
        }

        // Delete Cloudflare D1 account data first while still authenticated.
        val cloudDelete = NexaFirestoreSync.deleteUserCloudData(activityContext, user.uid)
        if (cloudDelete.isFailure) {
            return AuthResult.Error("Could not delete cloud data: ${cloudDelete.exceptionOrNull()?.localizedMessage ?: "unknown error"}")
        }

        val deleteResult = deleteFirebaseUser(user)
        if (deleteResult is AuthResult.Error && deleteResult.requiresRecentLogin && isGoogle) {
            // Attempt interactive Google reauthentication via Credential Manager.
            val serverClientId = webClientId(activityContext)
                ?: return AuthResult.Error("Google reauthentication requires default_web_client_id.", requiresRecentLogin = true)
            val reauth = try {
                val option = GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(true)
                    .setServerClientId(serverClientId)
                    .build()
                val req = GetCredentialRequest.Builder().addCredentialOption(option).build()
                val res = CredentialManager.create(activityContext).getCredential(activityContext, req)
                val cred = res.credential
                if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val googleCred = GoogleAuthProvider.getCredential(GoogleIdTokenCredential.createFrom(cred.data).idToken, null)
                    reauthenticateWithCredential(user, googleCred)
                } else {
                    AuthResult.Error("Google reauthentication returned an unsupported credential.", requiresRecentLogin = true)
                }
            } catch (_: GetCredentialCancellationException) {
                AuthResult.Error("Account deletion cancelled.", requiresRecentLogin = true)
            } catch (e: Exception) {
                AuthResult.Error(mapFirebaseError(e, "Google reauthentication failed."), requiresRecentLogin = true)
            }
            if (reauth != null) return reauth
            val retryResult = deleteFirebaseUser(user)
            if (retryResult !is AuthResult.Success) return retryResult
        } else if (deleteResult !is AuthResult.Success) {
            return deleteResult
        }

        if (deleteLocalMemory) {
            withContext(Dispatchers.IO) {
                runCatching {
                    RoomBackedNexaMemory(activityContext.applicationContext).clearAll()
                }
                NexaPrefs.memoryText = ""
                NexaPrefs.firstName = ""
                NexaPrefs.lastName = ""
                NexaPrefs.userName = ""
            }
        }
        NexaPrefs.cloudSyncEnabled = false
        NexaPrefs.lastCloudSyncAt = 0L
        NexaPrefs.authEmail = ""
        refreshAuthState(null)
        return AuthResult.Notice("Account deleted.")
    }

    private suspend fun reauthenticateWithCredential(
        user: FirebaseUser,
        credential: com.google.firebase.auth.AuthCredential
    ): AuthResult? = suspendCancellableCoroutine { cont ->
        user.reauthenticate(credential)
            .addOnSuccessListener {
                if (cont.isActive) cont.resume(null)
            }
            .addOnFailureListener { err ->
                if (cont.isActive) cont.resume(AuthResult.Error(mapFirebaseError(err, "Reauthentication failed."), requiresRecentLogin = true))
            }
    }

    private suspend fun deleteFirebaseUser(user: FirebaseUser): AuthResult =
        suspendCancellableCoroutine { cont ->
            user.delete()
                .addOnSuccessListener {
                    if (cont.isActive) cont.resume(AuthResult.Success(user.email.orEmpty(), user.isEmailVerified))
                }
                .addOnFailureListener { err ->
                    val needsRecent = err is FirebaseAuthRecentLoginRequiredException
                    val msg = if (needsRecent) {
                        "For security, confirm your password or Google sign-in before deleting your account."
                    } else {
                        mapFirebaseError(err, "Account deletion failed.")
                    }
                    if (cont.isActive) cont.resume(AuthResult.Error(msg, requiresRecentLogin = needsRecent))
                }
        }

    internal fun mapFirebaseError(error: Throwable, fallback: String): String = when (error) {
        is FirebaseAuthUserCollisionException -> "An account with this email already exists. Try signing in instead."
        is FirebaseAuthWeakPasswordException -> "Password is too weak. Use at least 8 characters with letters and numbers."
        is FirebaseAuthInvalidCredentialsException -> "Invalid email or password. Please check your credentials."
        is FirebaseAuthInvalidUserException -> "No account found for this email, or the account is disabled."
        is FirebaseAuthRecentLoginRequiredException -> "Please sign in again before performing this sensitive action."
        else -> error.localizedMessage ?: fallback
    }

    const val MISSING_FIREBASE_MSG =
        "Firebase Auth is not configured in this build. Add google-services.json (with Google & Email/Password providers enabled in Firebase Console) to android-native/app/ and rebuild."
}
