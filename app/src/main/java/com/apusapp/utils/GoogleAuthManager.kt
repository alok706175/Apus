package com.apusapp.utils

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.tasks.await
import java.security.MessageDigest
import java.util.UUID

sealed class GoogleAuthResult {
    data class Success(
        val uid: String,
        val email: String,
        val displayName: String,
        val photoUrl: String?,
        val idToken: String?
    ) : GoogleAuthResult()

    data class Error(
        val message: String,
        val isNetworkError: Boolean = false
    ) : GoogleAuthResult()

    data object Cancelled : GoogleAuthResult()
    data object RequiresFallbackPicker : GoogleAuthResult()
}

object GoogleAuthManager {

    private const val TAG = "GoogleAuthManager"

    // Firebase Web Client ID from app/google-services.json (client_type: 3)
    private const val DEFAULT_SERVER_CLIENT_ID = "436912843155-dfer1igus8qt0msbnpllrl6t4gu2fh4c.apps.googleusercontent.com"

    fun isNetworkAvailable(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            val network = cm.activeNetwork ?: return false
            val capabilities = cm.getNetworkCapabilities(network) ?: return false
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } catch (e: Exception) {
            true // assume true if cannot check
        }
    }

    fun resolveServerClientId(context: Context): String {
        val resId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
        if (resId != 0) {
            val fromRes = runCatching { context.getString(resId) }.getOrNull()
            if (!fromRes.isNullOrBlank()) return fromRes
        }
        return DEFAULT_SERVER_CLIENT_ID
    }

    suspend fun signInWithGoogle(
        context: Context,
        serverClientId: String = resolveServerClientId(context)
    ): GoogleAuthResult {
        val appContext = context.applicationContext

        // Network connectivity check
        if (!isNetworkAvailable(appContext)) {
            Log.w(TAG, "Sign in failed: No internet connection")
            return GoogleAuthResult.Error(
                message = "Network error. Please check your internet connection and try again.",
                isNetworkError = true
            )
        }

        val activityContext = findActivity(context) ?: context
        val credentialManager = CredentialManager.create(activityContext)

        try {
            val rawNonce = UUID.randomUUID().toString()
            val bytes = rawNonce.toByteArray()
            val md = MessageDigest.getInstance("SHA-256")
            val digest = md.digest(bytes)
            val hashedNonce = digest.fold("") { str, it -> str + "%02x".format(it) }

            // 1. Primary: Explicit "Sign in with Google" button flow (shows all device Google accounts)
            val signInWithGoogleOption = GetSignInWithGoogleOption.Builder(serverClientId)
                .setNonce(hashedNonce)
                .build()
            val primaryRequest = GetCredentialRequest.Builder()
                .addCredentialOption(signInWithGoogleOption)
                .build()

            val response = try {
                credentialManager.getCredential(
                    request = primaryRequest,
                    context = activityContext
                )
            } catch (primaryEx: GetCredentialCancellationException) {
                throw primaryEx
            } catch (primaryEx: Exception) {
                Log.w(TAG, "GetSignInWithGoogleOption failed (${primaryEx.javaClass.simpleName}: ${primaryEx.message}), trying GetGoogleIdOption")
                // 2. Secondary: Google ID / One-Tap option
                val googleIdOption = GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(false)
                    .setServerClientId(serverClientId)
                    .setAutoSelectEnabled(false)
                    .setNonce(hashedNonce)
                    .build()
                val secondaryRequest = GetCredentialRequest.Builder()
                    .addCredentialOption(googleIdOption)
                    .build()
                credentialManager.getCredential(
                    request = secondaryRequest,
                    context = activityContext
                )
            }

            val credential = response.credential

            if (credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val googleIdToken = GoogleIdTokenCredential.createFrom(credential.data)
                val firebaseCred = GoogleAuthProvider.getCredential(googleIdToken.idToken, null)
                val authResult = FirebaseAuth.getInstance().signInWithCredential(firebaseCred).await()
                val firebaseUser = authResult.user
                val email = firebaseUser?.email ?: googleIdToken.id
                val uid = firebaseUser?.uid ?: googleIdToken.id.ifBlank { "google_${googleIdToken.id.hashCode()}" }
                val displayName = firebaseUser?.displayName?.takeIf { it.isNotBlank() }
                    ?: googleIdToken.displayName
                    ?: email.substringBefore("@").replaceFirstChar { it.uppercase() }
                val photoUrl = firebaseUser?.photoUrl?.toString() ?: googleIdToken.profilePictureUri?.toString()

                return GoogleAuthResult.Success(
                    uid = uid,
                    email = email,
                    displayName = displayName,
                    photoUrl = photoUrl,
                    idToken = googleIdToken.idToken
                )
            } else {
                Log.w(TAG, "Unexpected credential type: ${credential.type}")
                return GoogleAuthResult.RequiresFallbackPicker
            }
        } catch (e: GetCredentialCancellationException) {
            Log.d(TAG, "User cancelled Google Sign-in flow")
            return GoogleAuthResult.Cancelled
        } catch (e: NoCredentialException) {
            Log.w(TAG, "No Google credentials available on device: ${e.message}")
            return GoogleAuthResult.RequiresFallbackPicker
        } catch (e: GetCredentialException) {
            Log.w(TAG, "Credential Manager error: ${e.message}")
            return GoogleAuthResult.RequiresFallbackPicker
        } catch (e: Exception) {
            Log.e(TAG, "Unhandled error during Google sign-in", e)
            return GoogleAuthResult.Error(
                message = e.localizedMessage ?: "Google Sign-In failed. Please try again."
            )
        }
    }

    private fun findActivity(context: Context): Activity? {
        var current = context
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return null
    }

    suspend fun signOut(context: Context) {
        runCatching { FirebaseAuth.getInstance().signOut() }
        runCatching { CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest()) }
    }
}
