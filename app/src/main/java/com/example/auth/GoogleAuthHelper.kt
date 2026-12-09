package com.example.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import java.security.MessageDigest
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.OAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

private const val TAG = "Auth"
private const val AUTH_PREFS_NAME = "amarguard_auth_prefs"
private const val KEY_SKIP_CLOUD_SIGN_IN = "skip_cloud_sign_in"

fun isLocalOnlyModePreferred(context: Context): Boolean {
    return context.applicationContext
        .getSharedPreferences(AUTH_PREFS_NAME, Context.MODE_PRIVATE)
        .getBoolean(KEY_SKIP_CLOUD_SIGN_IN, false)
}

fun setLocalOnlyModePreferred(context: Context, skipSignIn: Boolean) {
    context.applicationContext
        .getSharedPreferences(AUTH_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putBoolean(KEY_SKIP_CLOUD_SIGN_IN, skipSignIn)
        .apply()
}

fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { auth ->
        trySend(auth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Suppress("DEPRECATION")
private fun readInstalledApkSha1(context: Context): String? {
    return runCatching {
        val pm = context.packageManager
        val pkg = context.packageName
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
            val signingInfo = info.signingInfo ?: return null
            if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.signingCertificateHistory
            }
        } else {
            pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES).signatures
        }
        val certBytes = signatures?.firstOrNull()?.toByteArray() ?: return null
        val digest = MessageDigest.getInstance("SHA-1").digest(certBytes)
        digest.joinToString(":") { "%02X".format(it) }
    }.getOrNull()
}

private fun formatGoogleAuthError(context: Context, error: Throwable): String {
    val raw = error.localizedMessage.orEmpty()
    val lower = raw.lowercase()
    if (
        lower.contains("certificate hash") ||
        lower.contains("cert_hash") ||
        lower.contains("17028") ||
        looksLikeSystemOrSha1Rejection(error)
    ) {
        val sha1 = readInstalledApkSha1(context)
        return if (sha1 != null) {
            "This APK's signing certificate ($sha1) is not registered for Google Sign-In on Firebase. Install an APK signed with the registered keystore (or add this SHA-1 in Firebase Console), or tap \"Skip & Use Locally\" below."
        } else {
            "APK signing certificate mismatch with Firebase. Reinstall from the latest signed build or tap \"Skip & Use Locally\" below."
        }
    }
    return raw.ifBlank {
        "Google sign-in could not complete. Check your internet connection or tap \"Skip & Use Locally\" below."
    }
}

private fun looksLikeSystemOrSha1Rejection(error: Throwable): Boolean {
    val msg = error.message.orEmpty().lowercase()
    return msg.contains("16:") ||
        msg.contains("10:") ||
        msg.contains("developer") ||
        msg.contains("caller") ||
        msg.contains("reauth") ||
        msg.contains("matching credential") ||
        msg.contains("sha") ||
        msg.contains("signature") ||
        msg.contains("certificate") ||
        msg.contains("not configured") ||
        msg.contains("server client")
}

private suspend fun signInWithGoogleBrowserFlow(
    activity: Activity,
    auth: FirebaseAuth
): FirebaseUser? {
    val pending = auth.pendingAuthResult
    val result = if (pending != null) {
        pending.await()
    } else {
        val provider = OAuthProvider.newBuilder("google.com")
            .addCustomParameter("prompt", "select_account")
            .build()
        auth.startActivityForSignInWithProvider(activity, provider).await()
    }
    return result.user ?: auth.currentUser
}

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope
) {
    val auth = runCatching { Firebase.auth }.getOrNull()
    if (auth == null) {
        onUnauthenticated()
        return
    }
    if (auth.currentUser != null) {
        onAuthSuccess()
        return
    }

    scope.launch {
        // Complete any pending browser OAuth sign-in if the Activity was recreated mid-flow.
        val pendingTask = auth.pendingAuthResult
        if (pendingTask != null) {
            val completedUser = runCatching { pendingTask.await().user ?: auth.currentUser }.getOrNull()
            if (completedUser != null) {
                onAuthSuccess()
                return@launch
            }
        }

        val clientId = runCatching { context.getString(R.string.default_web_client_id) }
            .getOrNull()
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: run {
                onUnauthenticated()
                return@launch
            }
        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setServerClientId(clientId)
            .setAutoSelectEnabled(true)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()
        try {
            val activity = context.findActivity() ?: context
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                auth.signInWithCredential(
                    GoogleAuthProvider.getCredential(token, null)
                ).await()
                if (auth.currentUser != null) {
                    onAuthSuccess()
                } else {
                    onUnauthenticated()
                }
            } else {
                onUnauthenticated()
            }
        } catch (_: Exception) {
            onUnauthenticated()
        }
    }
}

fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: (String?) -> Unit = {}
) {
    val auth = runCatching { Firebase.auth }.getOrNull()
    if (auth == null) {
        onAuthError("Cloud authentication service is unavailable. You can continue offline in Local-Only mode.")
        return
    }
    val activity = context.findActivity()
    if (activity == null) {
        onAuthError("Unable to locate foreground Activity for Google Sign-In.")
        return
    }
    val clientId = runCatching { context.getString(R.string.default_web_client_id) }
        .getOrNull()
        ?.trim()
        ?.takeIf { it.isNotBlank() }

    scope.launch {
        if (clientId == null) {
            runBrowserFallback(activity, auth, onAuthSuccess, onAuthError)
            return@launch
        }

        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                auth.signInWithCredential(
                    GoogleAuthProvider.getCredential(token, null)
                ).await()
                if (auth.currentUser != null) {
                    setLocalOnlyModePreferred(context, false)
                    onAuthSuccess()
                } else {
                    onAuthError("Google sign-in completed, but no active session was returned. Try browser sign-in below.")
                }
            } else {
                Log.w(TAG, "Unexpected credential type (${cred.type}); falling back to Google browser OAuth")
                runBrowserFallback(activity, auth, onAuthSuccess, onAuthError)
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w(TAG, "Google Credential Manager cancelled/rejected: ${e.message}", e)
            if (looksLikeSystemOrSha1Rejection(e)) {
                // Play Services frequently wraps SHA-1/OAuth rejections inside cancellation errors.
                runBrowserFallback(activity, auth, onAuthSuccess, onAuthError)
            } else {
                onAuthCancelled(
                    "Google account picker did not complete. Tap \"Sign in via Browser\" if selecting your account returned you here, or continue offline."
                )
            }
        } catch (e: NoCredentialException) {
            Log.w(TAG, "No Google Play credential returned; falling back to Google browser OAuth: ${e.message}", e)
            runBrowserFallback(activity, auth, onAuthSuccess, onAuthError)
        } catch (e: GetCredentialException) {
            Log.w(TAG, "Credential Manager failed (${e.type}); falling back to Google browser OAuth", e)
            runBrowserFallback(activity, auth, onAuthSuccess, onAuthError)
        } catch (e: Exception) {
            Log.e(TAG, "Google Sign-In failed", e)
            onAuthError(formatGoogleAuthError(activity, e))
        }
    }
}

fun onGoogleBrowserSignInClicked(
    context: Context,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope
) {
    val auth = runCatching { Firebase.auth }.getOrNull()
    if (auth == null) {
        onAuthError("Cloud authentication service is unavailable. You can continue offline in Local-Only mode.")
        return
    }
    val activity = context.findActivity()
    if (activity == null) {
        onAuthError("Unable to locate foreground Activity for Google Sign-In.")
        return
    }
    scope.launch {
        runBrowserFallback(activity, auth, onAuthSuccess, onAuthError)
    }
}

private suspend fun runBrowserFallback(
    activity: Activity,
    auth: FirebaseAuth,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit
) {
    try {
        val user = signInWithGoogleBrowserFlow(activity, auth)
        if (user != null) {
            setLocalOnlyModePreferred(activity, false)
            onAuthSuccess()
        } else {
            onAuthError("Google sign-in did not return an account. Please try again or continue offline.")
        }
    } catch (e: Exception) {
        Log.e(TAG, "Google browser OAuth sign-in failed", e)
        onAuthError(formatGoogleAuthError(activity, e))
    }
}

fun signOutFromGoogle(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    beforeFirebaseSignOut: suspend () -> Unit = {},
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        withContext(NonCancellable) {
            try {
                beforeFirebaseSignOut()
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w(TAG, "Failed to clear credential state: ${e.message}")
            } finally {
                runCatching { Firebase.auth.signOut() }
                onSignOutComplete()
            }
        }
    }
}
