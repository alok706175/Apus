package com.apusapp.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.apusapp.data.model.AccountTier
import com.apusapp.data.model.AuthProvider
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await
import com.apusapp.data.model.AuthResult
import com.apusapp.data.model.AuthState
import com.apusapp.data.model.UserProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

class AuthRepository private constructor(private val context: Context) {

    private val scope = CoroutineScope(Dispatchers.IO)
    private val securePrefs: SharedPreferences = createSecurePreferences(context)
    private val usersDbFile: File = File(context.filesDir, "apus_users_db.json")

    private val _authState = MutableStateFlow<AuthState>(AuthState.Initial)
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    private val _currentUser = MutableStateFlow<UserProfile?>(null)
    val currentUser: StateFlow<UserProfile?> = _currentUser.asStateFlow()

    init {
        restoreSession()
    }

    private fun createSecurePreferences(ctx: Context): SharedPreferences {
        return try {
            val masterKey = MasterKey.Builder(ctx)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()

            EncryptedSharedPreferences.create(
                ctx,
                "apus_secure_auth_prefs",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize EncryptedSharedPreferences, falling back to standard prefs", e)
            ctx.getSharedPreferences("apus_auth_fallback_prefs", Context.MODE_PRIVATE)
        }
    }

    /**
     * Cold start session restoration.
     */
    fun restoreSession() {
        val isLoggedIn = securePrefs.getBoolean(KEY_IS_LOGGED_IN, false)
        val isGuest = securePrefs.getBoolean(KEY_IS_GUEST, false)
        val sessionUid = securePrefs.getString(KEY_SESSION_UID, null)

        if (isLoggedIn && !sessionUid.isNullOrBlank()) {
            val user = findUserByUid(sessionUid)
            if (user != null) {
                _currentUser.value = user
                _authState.value = AuthState.Authenticated(user = user, isNewUser = false)
                return
            }
        }

        if (isGuest && !sessionUid.isNullOrBlank()) {
            val guestProfile = findUserByUid(sessionUid) ?: UserProfile.createGuestUser()
            _currentUser.value = guestProfile
            _authState.value = AuthState.Guest(user = guestProfile)
            return
        }

        _currentUser.value = null
        _authState.value = AuthState.Unauthenticated()
    }

    /**
     * Unified "Continue with Google" sign-in and sign-up with deduplication.
     */
    suspend fun authenticateWithGoogle(
        uid: String,
        email: String,
        displayName: String,
        photoUrl: String?
    ): AuthResult = withContext(Dispatchers.IO) {
        try {
            val trimmedEmail = email.trim().lowercase()
            val existingByUid = findUserByUid(uid)
            val existingByEmail = findUserByEmail(trimmedEmail)
            val existingUser = existingByUid ?: existingByEmail

            if (existingUser != null) {
                // Deduplication: User already exists.
                // Do NOT overwrite existing preferences, creation timestamp, or tier.
                val updatedUser = existingUser.copy(
                    uid = uid, // Ensure linked with current Google UID
                    email = trimmedEmail,
                    displayName = if (displayName.isNotBlank()) displayName else existingUser.displayName,
                    photoUrl = photoUrl ?: existingUser.photoUrl,
                    provider = AuthProvider.GOOGLE,
                    lastLoginAt = System.currentTimeMillis(),
                    isEmailVerified = true,
                    isNewUser = false
                )
                saveOrUpdateUserInternal(updatedUser)
                saveSession(updatedUser, isGuest = false)
                syncUserToFirestore(updatedUser)

                _currentUser.value = updatedUser
                _authState.value = AuthState.Authenticated(user = updatedUser, isNewUser = false)

                Log.d(TAG, "Existing user logged in with Google deduplication: $trimmedEmail")
                AuthResult.Success(user = updatedUser, isNewUser = false)
            } else {
                // Check Cloud Firestore for existing user profile (e.g. fresh install / new device)
                val remoteUser = fetchUserFromFirestore(
                    uid = uid,
                    email = trimmedEmail,
                    displayName = displayName,
                    photoUrl = photoUrl
                )
                val resolvedUser = remoteUser ?: UserProfile(
                    uid = uid.ifBlank { "google_${UUID.randomUUID()}" },
                    email = trimmedEmail,
                    displayName = displayName.ifBlank { trimmedEmail.substringBefore("@").replaceFirstChar { it.uppercase() } },
                    photoUrl = photoUrl,
                    provider = AuthProvider.GOOGLE,
                    createdAt = System.currentTimeMillis(),
                    lastLoginAt = System.currentTimeMillis(),
                    accountTier = AccountTier.FREE,
                    cloudQuotaBytes = AccountTier.FREE.quotaBytes,
                    cloudUsedBytes = 0L,
                    isEmailVerified = true,
                    isNewUser = true
                )
                saveOrUpdateUserInternal(resolvedUser)
                saveSession(resolvedUser, isGuest = false)
                syncUserToFirestore(resolvedUser)

                _currentUser.value = resolvedUser
                _authState.value = AuthState.Authenticated(user = resolvedUser, isNewUser = resolvedUser.isNewUser)

                Log.d(TAG, "User authenticated with Google (restored=${remoteUser != null}): $trimmedEmail")
                AuthResult.Success(user = resolvedUser, isNewUser = resolvedUser.isNewUser)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Google authentication failed", e)
            AuthResult.Failure(errorMessage = e.message ?: "Authentication failed")
        }
    }

    /**
     * Email / Password Authentication via Firebase Authentication & Cloud Firestore.
     */
    suspend fun authenticateWithEmail(
        email: String,
        password: String,
        displayName: String? = null,
        isSignUp: Boolean = false
    ): AuthResult = withContext(Dispatchers.IO) {
        try {
            val cleanEmail = email.trim().lowercase()
            if (cleanEmail.isBlank() || !android.util.Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
                return@withContext AuthResult.Failure(errorMessage = "Please enter a valid email address.")
            }
            if (password.length < 6) {
                return@withContext AuthResult.Failure(errorMessage = "Password must be at least 6 characters.")
            }
            if (!com.apusapp.utils.GoogleAuthManager.isNetworkAvailable(context)) {
                return@withContext AuthResult.Failure(
                    errorMessage = "No internet connection. Please check your network and try again.",
                    isNetworkError = true
                )
            }

            val firebaseAuth = FirebaseAuth.getInstance()
            val fallbackName = displayName?.trim()?.ifBlank { null }
                ?: cleanEmail.substringBefore("@").replaceFirstChar { it.uppercase() }

            if (isSignUp) {
                val authResult = firebaseAuth.createUserWithEmailAndPassword(cleanEmail, password).await()
                val firebaseUser = authResult.user
                    ?: return@withContext AuthResult.Failure(errorMessage = "Failed to create account.")

                if (!displayName.isNullOrBlank()) {
                    runCatching {
                        val profileUpdates = UserProfileChangeRequest.Builder()
                            .setDisplayName(fallbackName)
                            .build()
                        firebaseUser.updateProfile(profileUpdates).await()
                    }
                }

                val newUser = UserProfile(
                    uid = firebaseUser.uid,
                    email = firebaseUser.email ?: cleanEmail,
                    displayName = firebaseUser.displayName?.takeIf { it.isNotBlank() } ?: fallbackName,
                    photoUrl = firebaseUser.photoUrl?.toString(),
                    provider = AuthProvider.EMAIL,
                    createdAt = System.currentTimeMillis(),
                    lastLoginAt = System.currentTimeMillis(),
                    accountTier = AccountTier.FREE,
                    cloudQuotaBytes = AccountTier.FREE.quotaBytes,
                    cloudUsedBytes = 0L,
                    isEmailVerified = firebaseUser.isEmailVerified,
                    isNewUser = true
                )
                saveOrUpdateUserInternal(newUser)
                saveSession(newUser, isGuest = false)
                syncUserToFirestore(newUser)
                _currentUser.value = newUser
                _authState.value = AuthState.Authenticated(user = newUser, isNewUser = true)
                AuthResult.Success(user = newUser, isNewUser = true)
            } else {
                val authResult = firebaseAuth.signInWithEmailAndPassword(cleanEmail, password).await()
                val firebaseUser = authResult.user
                    ?: return@withContext AuthResult.Failure(errorMessage = "Authentication failed.")

                val resolvedName = firebaseUser.displayName?.takeIf { it.isNotBlank() } ?: fallbackName
                val remoteUser = fetchUserFromFirestore(
                    uid = firebaseUser.uid,
                    email = firebaseUser.email ?: cleanEmail,
                    displayName = resolvedName,
                    photoUrl = firebaseUser.photoUrl?.toString(),
                    defaultProvider = AuthProvider.EMAIL
                )
                val localExisting = findUserByUid(firebaseUser.uid)
                val resolvedUser = (remoteUser ?: localExisting ?: UserProfile(
                    uid = firebaseUser.uid,
                    email = firebaseUser.email ?: cleanEmail,
                    displayName = resolvedName,
                    photoUrl = firebaseUser.photoUrl?.toString(),
                    provider = AuthProvider.EMAIL,
                    createdAt = System.currentTimeMillis(),
                    lastLoginAt = System.currentTimeMillis(),
                    accountTier = AccountTier.FREE,
                    cloudQuotaBytes = AccountTier.FREE.quotaBytes,
                    cloudUsedBytes = 0L,
                    isEmailVerified = firebaseUser.isEmailVerified,
                    isNewUser = false
                )).copy(
                    lastLoginAt = System.currentTimeMillis(),
                    isEmailVerified = firebaseUser.isEmailVerified,
                    isNewUser = false
                )

                saveOrUpdateUserInternal(resolvedUser)
                saveSession(resolvedUser, isGuest = false)
                syncUserToFirestore(resolvedUser)
                _currentUser.value = resolvedUser
                _authState.value = AuthState.Authenticated(user = resolvedUser, isNewUser = false)
                AuthResult.Success(user = resolvedUser, isNewUser = false)
            }
        } catch (e: FirebaseAuthWeakPasswordException) {
            AuthResult.Failure(errorMessage = "Password is too weak. Please use at least 6 characters.")
        } catch (e: FirebaseAuthInvalidCredentialsException) {
            AuthResult.Failure(errorMessage = "Invalid email or password. Please check and try again.")
        } catch (e: FirebaseAuthUserCollisionException) {
            AuthResult.Failure(errorMessage = "An account already exists with this email. Please Sign In instead.")
        } catch (e: FirebaseAuthInvalidUserException) {
            AuthResult.Failure(errorMessage = "No account found with this email. Tap 'Create one' to register.")
        } catch (e: FirebaseNetworkException) {
            AuthResult.Failure(errorMessage = "Network error. Please check your internet connection.", isNetworkError = true)
        } catch (e: Exception) {
            Log.e(TAG, "Email auth error", e)
            AuthResult.Failure(errorMessage = e.localizedMessage ?: "Authentication error")
        }
    }

    suspend fun sendPasswordResetEmail(email: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            val cleanEmail = email.trim().lowercase()
            if (cleanEmail.isBlank() || !android.util.Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
                return@withContext Result.failure(IllegalArgumentException("Please enter a valid email address."))
            }
            if (!com.apusapp.utils.GoogleAuthManager.isNetworkAvailable(context)) {
                return@withContext Result.failure(IllegalStateException("No internet connection. Please check your network."))
            }
            FirebaseAuth.getInstance().sendPasswordResetEmail(cleanEmail).await()
            Result.success("Password reset link sent to $cleanEmail. Check your inbox or spam folder.")
        } catch (e: FirebaseAuthInvalidUserException) {
            Result.failure(IllegalStateException("No account found with this email address."))
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Failed to send password reset email."))
        }
    }

    /**
     * Guest mode: continue without an account to use offline PDF tools.
     */
    fun continueAsGuest(): UserProfile {
        val guest = UserProfile.createGuestUser()
        saveOrUpdateUserInternal(guest)
        saveSession(guest, isGuest = true)
        _currentUser.value = guest
        _authState.value = AuthState.Guest(user = guest)
        return guest
    }

    /**
     * Clean Sign Out: revokes active session, clears in-memory tokens and profile.
     */
    fun signOut() {
        runCatching { FirebaseAuth.getInstance().signOut() }
        securePrefs.edit()
            .putBoolean(KEY_IS_LOGGED_IN, false)
            .putBoolean(KEY_IS_GUEST, false)
            .remove(KEY_SESSION_UID)
            .remove(KEY_AUTH_TOKEN)
            .apply()

        _currentUser.value = null
        _authState.value = AuthState.Unauthenticated()
        Log.d(TAG, "User signed out successfully")
    }

    /**
     * Delete Account: completely removes the user profile and wipes session data.
     */
    suspend fun deleteAccount(uid: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val users = loadAllUsersInternal().toMutableList()
            val removed = users.removeAll { it.uid == uid }
            if (removed) {
                saveAllUsersInternal(users)
            }
            runCatching { FirebaseFirestore.getInstance().collection("users").document(uid).delete().await() }
            runCatching { FirebaseAuth.getInstance().currentUser?.delete()?.await() }
            signOut()
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete user account: $uid", e)
            false
        }
    }

    private suspend fun fetchUserFromFirestore(
        uid: String,
        email: String,
        displayName: String,
        photoUrl: String?,
        defaultProvider: AuthProvider = AuthProvider.GOOGLE
    ): UserProfile? {
        if (uid.isBlank() || FirebaseAuth.getInstance().currentUser == null) return null
        return try {
            val snapshot = FirebaseFirestore.getInstance()
                .collection("users")
                .document(uid)
                .get()
                .await()
            if (!snapshot.exists()) return null

            val tierName = snapshot.getString("accountTier") ?: AccountTier.FREE.name
            val tier = runCatching { AccountTier.valueOf(tierName) }.getOrDefault(AccountTier.FREE)
            val providerName = snapshot.getString("provider") ?: defaultProvider.name
            val resolvedProvider = runCatching { AuthProvider.valueOf(providerName) }.getOrDefault(defaultProvider)
            val remoteDisplayName = snapshot.getString("displayName")?.takeIf { it.isNotBlank() }
                ?: displayName.ifBlank { email.substringBefore("@").replaceFirstChar { it.uppercase() } }
            val remotePhotoUrl = photoUrl ?: snapshot.getString("photoUrl")?.takeIf { it.isNotBlank() }
            val createdAt = snapshot.getLong("createdAt") ?: System.currentTimeMillis()
            val cloudQuota = snapshot.getLong("cloudQuotaBytes") ?: tier.quotaBytes
            val cloudUsed = snapshot.getLong("cloudUsedBytes") ?: 0L

            UserProfile(
                uid = uid,
                email = email,
                displayName = remoteDisplayName,
                photoUrl = remotePhotoUrl,
                provider = resolvedProvider,
                createdAt = createdAt,
                lastLoginAt = System.currentTimeMillis(),
                accountTier = tier,
                cloudQuotaBytes = cloudQuota,
                cloudUsedBytes = cloudUsed,
                isEmailVerified = snapshot.getBoolean("isEmailVerified") ?: true,
                isNewUser = false
            )
        } catch (e: Exception) {
            Log.w(TAG, "Cloud Firestore user fetch skipped/failed: ${e.message}")
            null
        }
    }

    private suspend fun syncUserToFirestore(user: UserProfile) {
        try {
            val userDoc = hashMapOf(
                "uid" to user.uid,
                "email" to user.email,
                "displayName" to user.displayName,
                "photoUrl" to (user.photoUrl ?: ""),
                "provider" to user.provider.name,
                "accountTier" to user.accountTier.name,
                "cloudQuotaBytes" to user.cloudQuotaBytes,
                "cloudUsedBytes" to user.cloudUsedBytes,
                "isEmailVerified" to user.isEmailVerified,
                "createdAt" to user.createdAt,
                "lastLoginAt" to FieldValue.serverTimestamp(),
            )
            FirebaseFirestore.getInstance()
                .collection("users")
                .document(user.uid)
                .set(userDoc, SetOptions.merge())
                .await()
        } catch (e: Exception) {
            Log.w(TAG, "Cloud Firestore user sync skipped/failed: ${e.message}")
        }
    }

    // --- Internal Storage & Deduplication Helpers ---

    private fun saveSession(user: UserProfile, isGuest: Boolean) {
        securePrefs.edit()
            .putBoolean(KEY_IS_LOGGED_IN, !isGuest)
            .putBoolean(KEY_IS_GUEST, isGuest)
            .putString(KEY_SESSION_UID, user.uid)
            .putString(KEY_AUTH_TOKEN, "token_${user.uid}_${System.currentTimeMillis()}")
            .putLong(KEY_LAST_LOGIN_TIMESTAMP, System.currentTimeMillis())
            .apply()
    }

    fun findUserByUid(uid: String): UserProfile? {
        return loadAllUsersInternal().firstOrNull { it.uid == uid }
    }

    fun findUserByEmail(email: String): UserProfile? {
        val normalized = email.trim().lowercase()
        return loadAllUsersInternal().firstOrNull { it.email.trim().lowercase() == normalized }
    }

    @Synchronized
    private fun saveOrUpdateUserInternal(user: UserProfile) {
        val users = loadAllUsersInternal().toMutableList()
        val index = users.indexOfFirst { it.uid == user.uid || (it.email.isNotBlank() && it.email.equals(user.email, ignoreCase = true)) }
        if (index >= 0) {
            users[index] = user
        } else {
            users.add(user)
        }
        saveAllUsersInternal(users)
    }

    @Synchronized
    private fun loadAllUsersInternal(): List<UserProfile> {
        return try {
            if (!usersDbFile.exists()) return emptyList()
            val text = usersDbFile.readText()
            if (text.isBlank()) return emptyList()
            val jsonArray = JSONArray(text)
            val list = mutableListOf<UserProfile>()
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                list.add(UserProfile.fromJson(obj))
            }
            list
        } catch (e: Exception) {
            Log.e(TAG, "Error reading users db", e)
            emptyList()
        }
    }

    @Synchronized
    private fun saveAllUsersInternal(users: List<UserProfile>) {
        try {
            val jsonArray = JSONArray()
            users.forEach { jsonArray.put(it.toJson()) }
            usersDbFile.writeText(jsonArray.toString(2))
        } catch (e: Exception) {
            Log.e(TAG, "Error writing users db", e)
        }
    }

    companion object {
        private const val TAG = "AuthRepository"
        private const val KEY_IS_LOGGED_IN = "key_is_logged_in"
        private const val KEY_IS_GUEST = "key_is_guest"
        private const val KEY_SESSION_UID = "key_session_uid"
        private const val KEY_AUTH_TOKEN = "key_auth_token"
        private const val KEY_LAST_LOGIN_TIMESTAMP = "key_last_login_timestamp"

        @Volatile
        private var instance: AuthRepository? = null

        fun getInstance(context: Context): AuthRepository {
            return instance ?: synchronized(this) {
                instance ?: AuthRepository(context.applicationContext).also { instance = it }
            }
        }
    }
}
