package com.apusapp.utils

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * 5 Supported Unlock Methods for Apus PDF:
 * 1. 4-Digit PIN Passcode
 * 2. 6-Digit PIN Passcode
 * 3. Pattern Lock (Drawing a pattern)
 * 4. Biometric (Fingerprint + Face Lock) + PIN Passcode
 * 5. Device Lock (Device Master PIN/Pattern + Biometrics)
 */
enum class AppLockType(val id: String) {
    NONE("none"),
    PIN_4("pin_4"),
    PIN_6("pin_6"),
    PATTERN("pattern"),
    BIOMETRIC_OR_PIN("biometric_or_pin"),
    DEVICE_CREDENTIAL("device_credential");

    companion object {
        fun fromId(id: String): AppLockType {
            return when (id) {
                "pin" -> PIN_4
                "biometric" -> BIOMETRIC_OR_PIN
                else -> entries.find { it.id == id } ?: NONE
            }
        }
    }
}

/**
 * Auto-Lock Timeout Intervals when app goes to background or screen closes.
 */
enum class AutoLockTimeout(val id: String, val durationMs: Long, val label: String) {
    IMMEDIATE("immediate", 0L, "Immediately"),
    ONE_MINUTE("1_min", 60_000L, "After 1 minute"),
    FIVE_MINUTES("5_min", 300_000L, "After 5 minutes"),
    TEN_MINUTES("10_min", 600_000L, "After 10 minutes"),
    SCREEN_CLOSED("screen_closed", -1L, "After screen closed");

    companion object {
        fun fromId(id: String): AutoLockTimeout {
            return entries.find { it.id == id } ?: IMMEDIATE
        }
    }
}

/**
 * Hardware & Enrollment status for Biometrics.
 */
enum class BiometricStatus {
    AVAILABLE,
    NOT_ENROLLED,
    NO_HARDWARE,
    UNAVAILABLE
}

/**
 * Production-Ready "App Lock" Engine for Apus PDF.
 */
object AppLockManager {
    private const val PREFS_NAME = "apus_pdf_security_prefs"
    private const val ENCRYPTED_PREFS_NAME = "apus_pdf_security_encrypted_prefs"
    private const val KEY_MIGRATED_PLAIN = "security_migrated_from_plain"
    private const val PBKDF2_PREFIX = "pbkdf2$"
    private const val PBKDF2_ITERATIONS = 10_000
    private const val KEY_LOCK_TYPE = "security_lock_type"
    private const val KEY_PIN_HASH = "security_pin_hash"
    private const val KEY_PIN_LENGTH = "security_pin_length"
    private const val KEY_BIO_PIN_HASH = "security_bio_pin_hash"
    private const val KEY_BIO_PIN_LENGTH = "security_bio_pin_length"
    private const val KEY_PATTERN_HASH = "security_pattern_hash"
    private const val KEY_AUTO_LOCK_TIMEOUT = "security_auto_lock_timeout"
    private const val KEY_PRIVACY_SHIELD = "security_privacy_shield_enabled"
    private const val KEY_FAILED_ATTEMPTS = "security_failed_attempts"
    private const val KEY_LOCKOUT_WALL_TIME = "security_lockout_wall_time"
    private const val KEY_DEVICE_SALT = "security_device_unique_salt"
    private const val SALT = "ApusPDF_Security_Salt_2026"

    private var prefs: SharedPreferences? = null

    private val _lockTypeFlow = MutableStateFlow(AppLockType.NONE)
    val lockTypeFlow: StateFlow<AppLockType> = _lockTypeFlow.asStateFlow()

    private val _isSessionUnlocked = MutableStateFlow(false)
    val isSessionUnlocked: StateFlow<Boolean> = _isSessionUnlocked.asStateFlow()

    private val _autoLockTimeoutFlow = MutableStateFlow(AutoLockTimeout.IMMEDIATE)
    val autoLockTimeoutFlow: StateFlow<AutoLockTimeout> = _autoLockTimeoutFlow.asStateFlow()

    private val _isPrivacyShieldEnabledFlow = MutableStateFlow(true)
    val isPrivacyShieldEnabledFlow: StateFlow<Boolean> = _isPrivacyShieldEnabledFlow.asStateFlow()

    private var backgroundTimestamp: Long = 0L
    private var failedAttempts: Int = 0
    private var lockoutUntilUptimeMs: Long = 0L
    @Volatile
    private var isSystemActivityActive: Boolean = false
    @Volatile
    private var suppressLockUntilUptimeMs: Long = 0L
    @Volatile
    private var cachedSalt: String? = null
    @Volatile
    private var cachedPinHash: String? = null
    @Volatile
    private var cachedBioPinHash: String? = null
    @Volatile
    private var cachedPatternHash: String? = null
    @Volatile
    private var cachedPinLength: Int = 4
    @Volatile
    private var cachedBioPinLength: Int = 4

    fun temporarilySuppressLock(durationMs: Long = 300_000L) {
        suppressLockUntilUptimeMs = android.os.SystemClock.uptimeMillis() + durationMs
    }

    fun markSystemActivityStarting(durationMs: Long = 300_000L) {
        isSystemActivityActive = true
        suppressLockUntilUptimeMs = android.os.SystemClock.uptimeMillis() + durationMs
    }

    fun markSystemActivityFinished() {
        isSystemActivityActive = false
        suppressLockUntilUptimeMs = android.os.SystemClock.uptimeMillis() + 15_000L
        backgroundTimestamp = android.os.SystemClock.uptimeMillis()
    }

    fun init(context: Context) {
        if (prefs == null) {
            val app = context.applicationContext
            val securePrefs = try {
                val masterKey = MasterKey.Builder(app)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                EncryptedSharedPreferences.create(
                    app,
                    ENCRYPTED_PREFS_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
            } catch (_: Exception) {
                app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            }

            if (securePrefs.getBoolean(KEY_MIGRATED_PLAIN, false).not()) {
                val legacyPrefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                if (legacyPrefs !== securePrefs && legacyPrefs.all.isNotEmpty()) {
                    val editor = securePrefs.edit()
                    for ((key, value) in legacyPrefs.all) {
                        when (value) {
                            is String -> editor.putString(key, value)
                            is Int -> editor.putInt(key, value)
                            is Long -> editor.putLong(key, value)
                            is Boolean -> editor.putBoolean(key, value)
                            is Float -> editor.putFloat(key, value)
                        }
                    }
                    editor.putBoolean(KEY_MIGRATED_PLAIN, true).apply()
                    legacyPrefs.edit().clear().apply()
                } else {
                    securePrefs.edit().putBoolean(KEY_MIGRATED_PLAIN, true).apply()
                }
            }
            prefs = securePrefs

            // Restore failed attempts and lockout to prevent restart bypass
            failedAttempts = prefs?.getInt(KEY_FAILED_ATTEMPTS, 0) ?: 0
            val savedLockoutWall = prefs?.getLong(KEY_LOCKOUT_WALL_TIME, 0L) ?: 0L
            val nowWall = System.currentTimeMillis()
            if (savedLockoutWall > nowWall) {
                val remainingMs = savedLockoutWall - nowWall
                lockoutUntilUptimeMs = SystemClock.uptimeMillis() + remainingMs
            }

            val savedType = prefs?.getString(KEY_LOCK_TYPE, AppLockType.NONE.id) ?: AppLockType.NONE.id
            var lockType = AppLockType.fromId(savedType)
            if (lockType == AppLockType.DEVICE_CREDENTIAL) {
                lockType = AppLockType.NONE
                prefs?.edit()?.putString(KEY_LOCK_TYPE, AppLockType.NONE.id)?.apply()
            }
            _lockTypeFlow.value = lockType

            val savedTimeout = prefs?.getString(KEY_AUTO_LOCK_TIMEOUT, AutoLockTimeout.IMMEDIATE.id) ?: AutoLockTimeout.IMMEDIATE.id
            _autoLockTimeoutFlow.value = AutoLockTimeout.fromId(savedTimeout)

            val privacyShield = prefs?.getBoolean(KEY_PRIVACY_SHIELD, true) ?: true
            _isPrivacyShieldEnabledFlow.value = privacyShield

            cachedSalt = prefs?.getString(KEY_DEVICE_SALT, null)
            cachedPinHash = prefs?.getString(KEY_PIN_HASH, null)
            cachedPinLength = prefs?.getInt(KEY_PIN_LENGTH, 4) ?: 4
            cachedBioPinHash = prefs?.getString(KEY_BIO_PIN_HASH, null)
            cachedBioPinLength = prefs?.getInt(KEY_BIO_PIN_LENGTH, 4) ?: 4
            cachedPatternHash = prefs?.getString(KEY_PATTERN_HASH, null)

            if (lockType == AppLockType.NONE) {
                _isSessionUnlocked.value = true
            } else {
                _isSessionUnlocked.value = false
            }

            // Ensure only data belonging to the currently active lockType is retained; delete all previous/stale methods
            val editor = prefs?.edit()
            when (lockType) {
                AppLockType.NONE, AppLockType.DEVICE_CREDENTIAL -> {
                    editor?.remove(KEY_PIN_HASH)?.remove(KEY_PIN_LENGTH)?.remove(KEY_BIO_PIN_HASH)?.remove(KEY_BIO_PIN_LENGTH)?.remove(KEY_PATTERN_HASH)
                }
                AppLockType.PIN_4, AppLockType.PIN_6 -> {
                    editor?.remove(KEY_BIO_PIN_HASH)?.remove(KEY_BIO_PIN_LENGTH)?.remove(KEY_PATTERN_HASH)
                }
                AppLockType.BIOMETRIC_OR_PIN -> {
                    editor?.remove(KEY_PIN_HASH)?.remove(KEY_PIN_LENGTH)?.remove(KEY_PATTERN_HASH)
                }
                AppLockType.PATTERN -> {
                    editor?.remove(KEY_PIN_HASH)?.remove(KEY_PIN_LENGTH)?.remove(KEY_BIO_PIN_HASH)?.remove(KEY_BIO_PIN_LENGTH)
                }
            }
            editor?.apply()
        }
    }

    fun isLockConfigured(context: Context): Boolean {
        init(context)
        return _lockTypeFlow.value != AppLockType.NONE
    }

    fun getLockType(context: Context): AppLockType {
        init(context)
        return _lockTypeFlow.value
    }

    // --- PIN Management (4 or 6 Digits) ---

    fun hasPinSet(context: Context): Boolean {
        init(context)
        return !(cachedPinHash ?: prefs?.getString(KEY_PIN_HASH, null)).isNullOrEmpty()
    }

    fun getPinLength(context: Context): Int {
        init(context)
        return cachedPinLength
    }

    fun setPin(context: Context, pin: String, length: Int = pin.length) {
        init(context)
        val salt = getDeviceSalt()
        val hash = pbkdf2Hash(pin, salt)
        savePinHashAndActivate(context, hash, length)
    }

    suspend fun setPinAsync(context: Context, pin: String, length: Int = pin.length) {
        init(context)
        val salt = getDeviceSalt()
        val hash = withContext(Dispatchers.Default) { pbkdf2Hash(pin, salt) }
        savePinHashAndActivate(context, hash, length)
    }

    private fun savePinHashAndActivate(context: Context, hash: String, length: Int) {
        cachedPinHash = hash
        cachedPinLength = length
        cachedBioPinHash = null
        cachedPatternHash = null
        prefs?.edit()
            ?.putString(KEY_PIN_HASH, hash)
            ?.putInt(KEY_PIN_LENGTH, length)
            ?.remove(KEY_BIO_PIN_HASH)
            ?.remove(KEY_BIO_PIN_LENGTH)
            ?.remove(KEY_PATTERN_HASH)
            ?.apply()
        val finalType = if (length == 6) AppLockType.PIN_6 else AppLockType.PIN_4
        setLockType(context, finalType)
    }

    fun verifyPin(pin: String): Boolean {
        if (isLockedOut()) return false

        val savedHash = cachedPinHash ?: prefs?.getString(KEY_PIN_HASH, null)?.also { cachedPinHash = it } ?: return false
        val matched = verifySecretHash(pin, savedHash)

        if (matched) {
            recordSuccessfulAttempt()
        } else {
            recordFailedAttempt()
        }
        return matched
    }

    suspend fun verifyPinAsync(pin: String): Boolean {
        if (isLockedOut()) return false

        val savedHash = cachedPinHash ?: prefs?.getString(KEY_PIN_HASH, null)?.also { cachedPinHash = it } ?: return false
        val salt = cachedSalt ?: prefs?.getString(KEY_DEVICE_SALT, null)?.also { cachedSalt = it } ?: SALT
        val matched = withContext(Dispatchers.Default) {
            verifySecretHashWithSalt(pin, savedHash, salt)
        }

        if (matched) {
            recordSuccessfulAttempt()
        } else {
            recordFailedAttempt()
        }
        return matched
    }

    // --- Biometric Dedicated Backup PIN Management ---

    fun hasBioPinSet(context: Context): Boolean {
        init(context)
        return !(cachedBioPinHash ?: prefs?.getString(KEY_BIO_PIN_HASH, null)).isNullOrEmpty()
    }

    fun getBioPinLength(context: Context): Int {
        init(context)
        return cachedBioPinLength
    }

    fun setBioPin(context: Context, pin: String, length: Int = pin.length) {
        init(context)
        val salt = getDeviceSalt()
        val hash = pbkdf2Hash(pin, salt)
        saveBioPinHash(hash, length)
    }

    suspend fun setBioPinAsync(context: Context, pin: String, length: Int = pin.length) {
        init(context)
        val salt = getDeviceSalt()
        val hash = withContext(Dispatchers.Default) { pbkdf2Hash(pin, salt) }
        saveBioPinHash(hash, length)
    }

    private fun saveBioPinHash(hash: String, length: Int) {
        cachedBioPinHash = hash
        cachedBioPinLength = length
        cachedPinHash = null
        cachedPatternHash = null
        prefs?.edit()
            ?.putString(KEY_BIO_PIN_HASH, hash)
            ?.putInt(KEY_BIO_PIN_LENGTH, length)
            ?.remove(KEY_PIN_HASH)
            ?.remove(KEY_PIN_LENGTH)
            ?.remove(KEY_PATTERN_HASH)
            ?.apply()
    }

    fun verifyBioPin(pin: String): Boolean {
        if (isLockedOut()) return false

        val savedHash = cachedBioPinHash ?: prefs?.getString(KEY_BIO_PIN_HASH, null)?.also { cachedBioPinHash = it } ?: return false
        val matched = verifySecretHash(pin, savedHash)

        if (matched) {
            recordSuccessfulAttempt()
        } else {
            recordFailedAttempt()
        }
        return matched
    }

    suspend fun verifyBioPinAsync(pin: String): Boolean {
        if (isLockedOut()) return false

        val savedHash = cachedBioPinHash ?: prefs?.getString(KEY_BIO_PIN_HASH, null)?.also { cachedBioPinHash = it } ?: return false
        val salt = cachedSalt ?: prefs?.getString(KEY_DEVICE_SALT, null)?.also { cachedSalt = it } ?: SALT
        val matched = withContext(Dispatchers.Default) {
            verifySecretHashWithSalt(pin, savedHash, salt)
        }

        if (matched) {
            recordSuccessfulAttempt()
        } else {
            recordFailedAttempt()
        }
        return matched
    }

    // --- Pattern Management ---

    fun hasPatternSet(context: Context): Boolean {
        init(context)
        return !(cachedPatternHash ?: prefs?.getString(KEY_PATTERN_HASH, null)).isNullOrEmpty()
    }

    fun setPattern(context: Context, pattern: List<Int>) {
        init(context)
        val salt = getDeviceSalt()
        val patternString = pattern.joinToString(",")
        val hash = pbkdf2Hash(patternString, salt)
        savePatternHash(hash)
    }

    suspend fun setPatternAsync(context: Context, pattern: List<Int>) {
        init(context)
        val salt = getDeviceSalt()
        val patternString = pattern.joinToString(",")
        val hash = withContext(Dispatchers.Default) { pbkdf2Hash(patternString, salt) }
        savePatternHash(hash)
    }

    private fun savePatternHash(hash: String) {
        cachedPatternHash = hash
        cachedPinHash = null
        cachedBioPinHash = null
        prefs?.edit()
            ?.putString(KEY_PATTERN_HASH, hash)
            ?.remove(KEY_PIN_HASH)
            ?.remove(KEY_PIN_LENGTH)
            ?.remove(KEY_BIO_PIN_HASH)
            ?.remove(KEY_BIO_PIN_LENGTH)
            ?.apply()
    }

    fun verifyPattern(pattern: List<Int>): Boolean {
        if (isLockedOut()) return false

        val savedHash = cachedPatternHash ?: prefs?.getString(KEY_PATTERN_HASH, null)?.also { cachedPatternHash = it } ?: return false
        val patternString = pattern.joinToString(",")
        val matched = verifySecretHash(patternString, savedHash)

        if (matched) {
            recordSuccessfulAttempt()
        } else {
            recordFailedAttempt()
        }
        return matched
    }

    suspend fun verifyPatternAsync(pattern: List<Int>): Boolean {
        if (isLockedOut()) return false

        val savedHash = cachedPatternHash ?: prefs?.getString(KEY_PATTERN_HASH, null)?.also { cachedPatternHash = it } ?: return false
        val salt = cachedSalt ?: prefs?.getString(KEY_DEVICE_SALT, null)?.also { cachedSalt = it } ?: SALT
        val patternString = pattern.joinToString(",")
        val matched = withContext(Dispatchers.Default) {
            verifySecretHashWithSalt(patternString, savedHash, salt)
        }

        if (matched) {
            recordSuccessfulAttempt()
        } else {
            recordFailedAttempt()
        }
        return matched
    }

    // --- Device Lock & Keyguard ---

    fun isDeviceSecure(context: Context): Boolean {
        val keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            keyguardManager?.isDeviceSecure == true
        } else {
            @Suppress("DEPRECATION")
            keyguardManager?.isKeyguardSecure == true
        }
    }

    // --- Biometric Modes & Specific Hardware Detection ---

    enum class BiometricMode(val id: String) {
        BOTH("both"),
        FINGERPRINT("fingerprint"),
        FACE("face");

        companion object {
            fun fromId(id: String): BiometricMode = entries.find { it.id == id } ?: BOTH
        }
    }

    private const val KEY_BIOMETRIC_MODE = "security_biometric_mode"

    fun getBiometricMode(context: Context): BiometricMode {
        init(context)
        val id = prefs?.getString(KEY_BIOMETRIC_MODE, BiometricMode.BOTH.id) ?: BiometricMode.BOTH.id
        return BiometricMode.fromId(id)
    }

    fun setBiometricMode(context: Context, mode: BiometricMode) {
        init(context)
        prefs?.edit()?.putString(KEY_BIOMETRIC_MODE, mode.id)?.apply()
    }

    @Suppress("DEPRECATION")
    fun hasEnrolledFingerprint(context: Context): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val fpManager = context.getSystemService(android.hardware.fingerprint.FingerprintManager::class.java)
                fpManager?.isHardwareDetected == true && fpManager.hasEnrolledFingerprints()
            } else {
                false
            }
        } catch (_: Exception) {
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)
        }
    }

    fun hasFaceCapability(context: Context): Boolean {
        return try {
            context.packageManager.hasSystemFeature("android.hardware.biometrics.face") ||
            context.packageManager.hasSystemFeature("android.hardware.camera.face") ||
            (Build.VERSION.SDK_INT >= 29 && context.packageManager.hasSystemFeature(PackageManager.FEATURE_FACE))
        } catch (_: Exception) {
            false
        }
    }

    // --- Biometrics Status ---

    fun getBiometricStatus(context: Context): BiometricStatus {
        val biometricManager = BiometricManager.from(context)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK
        return when (biometricManager.canAuthenticate(authenticators)) {
            BiometricManager.BIOMETRIC_SUCCESS -> BiometricStatus.AVAILABLE
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricStatus.NOT_ENROLLED
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> BiometricStatus.NO_HARDWARE
            else -> BiometricStatus.UNAVAILABLE
        }
    }

    fun isBiometricHardwareAvailable(context: Context): Boolean {
        return getBiometricStatus(context) == BiometricStatus.AVAILABLE
    }

    fun openBiometricEnrollment(context: Context) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val enrollIntent = Intent(Settings.ACTION_BIOMETRIC_ENROLL).apply {
                    putExtra(
                        Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED,
                        BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK
                    )
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(enrollIntent)
                return
            }
        } catch (_: Exception) {}

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                @Suppress("DEPRECATION")
                val enrollIntent = Intent(Settings.ACTION_FINGERPRINT_ENROLL).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(enrollIntent)
                return
            }
        } catch (_: Exception) {}

        try {
            val securityIntent = Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(securityIntent)
        } catch (_: Exception) {
            val settingsIntent = Intent(Settings.ACTION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(settingsIntent)
        }
    }

    fun setLockType(context: Context, type: AppLockType) {
        init(context)
        _lockTypeFlow.value = type
        val editor = prefs?.edit()?.putString(KEY_LOCK_TYPE, type.id)
        when (type) {
            AppLockType.NONE, AppLockType.DEVICE_CREDENTIAL -> {
                cachedPinHash = null; cachedBioPinHash = null; cachedPatternHash = null
                editor?.remove(KEY_PIN_HASH)?.remove(KEY_PIN_LENGTH)?.remove(KEY_BIO_PIN_HASH)?.remove(KEY_BIO_PIN_LENGTH)?.remove(KEY_PATTERN_HASH)
            }
            AppLockType.PIN_4, AppLockType.PIN_6 -> {
                cachedBioPinHash = null; cachedPatternHash = null
                editor?.remove(KEY_BIO_PIN_HASH)?.remove(KEY_BIO_PIN_LENGTH)?.remove(KEY_PATTERN_HASH)
            }
            AppLockType.BIOMETRIC_OR_PIN -> {
                cachedPinHash = null; cachedPatternHash = null
                editor?.remove(KEY_PIN_HASH)?.remove(KEY_PIN_LENGTH)?.remove(KEY_PATTERN_HASH)
            }
            AppLockType.PATTERN -> {
                cachedPinHash = null; cachedBioPinHash = null
                editor?.remove(KEY_PIN_HASH)?.remove(KEY_PIN_LENGTH)?.remove(KEY_BIO_PIN_HASH)?.remove(KEY_BIO_PIN_LENGTH)
            }
        }
        editor?.apply()
        if (type == AppLockType.NONE) {
            _isSessionUnlocked.value = true
        }
    }

    fun setAutoLockTimeout(context: Context, timeout: AutoLockTimeout) {
        init(context)
        _autoLockTimeoutFlow.value = timeout
        prefs?.edit()?.putString(KEY_AUTO_LOCK_TIMEOUT, timeout.id)?.apply()
    }

    fun setPrivacyShieldEnabled(activity: Activity?, enabled: Boolean) {
        if (activity != null) {
            init(activity)
            _isPrivacyShieldEnabledFlow.value = enabled
            prefs?.edit()?.putBoolean(KEY_PRIVACY_SHIELD, enabled)?.apply()
            applyPrivacyShield(activity)
        }
    }

    fun applyPrivacyShield(activity: Activity) {
        val enabled = _isPrivacyShieldEnabledFlow.value
        try {
            if (enabled) {
                activity.window.setFlags(
                    WindowManager.LayoutParams.FLAG_SECURE,
                    WindowManager.LayoutParams.FLAG_SECURE
                )
            } else {
                activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        } catch (_: Exception) {}
    }

    fun disableLock(context: Context) {
        clearAllLockData(context)
    }

    fun clearAllLockData(context: Context) {
        init(context)
        cachedPinHash = null
        cachedBioPinHash = null
        cachedPatternHash = null
        cachedPinLength = 4
        cachedBioPinLength = 4
        _lockTypeFlow.value = AppLockType.NONE
        prefs?.edit()
            ?.putString(KEY_LOCK_TYPE, AppLockType.NONE.id)
            ?.remove(KEY_PIN_HASH)
            ?.remove(KEY_PIN_LENGTH)
            ?.remove(KEY_BIO_PIN_HASH)
            ?.remove(KEY_BIO_PIN_LENGTH)
            ?.remove(KEY_PATTERN_HASH)
            ?.apply()
        _isSessionUnlocked.value = true
        failedAttempts = 0
        lockoutUntilUptimeMs = 0L
    }

    fun clearPin(context: Context) {
        init(context)
        prefs?.edit()
            ?.remove(KEY_PIN_HASH)
            ?.remove(KEY_PIN_LENGTH)
            ?.apply()
    }

    fun clearBioPin(context: Context) {
        init(context)
        prefs?.edit()
            ?.remove(KEY_BIO_PIN_HASH)
            ?.remove(KEY_BIO_PIN_LENGTH)
            ?.apply()
    }

    fun clearPattern(context: Context) {
        init(context)
        prefs?.edit()
            ?.remove(KEY_PATTERN_HASH)
            ?.apply()
    }

    fun unlockSession() {
        _isSessionUnlocked.value = true
        recordSuccessfulAttempt()
    }

    fun lockSession() {
        if (_lockTypeFlow.value != AppLockType.NONE) {
            _isSessionUnlocked.value = false
        }
    }

    // --- Lifecycle Background Departure & Resumption ---

    fun onAppBackgrounded() {
        if (isSystemActivityActive || SystemClock.uptimeMillis() < suppressLockUntilUptimeMs) {
            return
        }
        backgroundTimestamp = SystemClock.uptimeMillis()
        if (_autoLockTimeoutFlow.value == AutoLockTimeout.SCREEN_CLOSED) {
            lockSession()
        }
    }

    fun onScreenClosed() {
        if (_autoLockTimeoutFlow.value == AutoLockTimeout.SCREEN_CLOSED || _autoLockTimeoutFlow.value == AutoLockTimeout.IMMEDIATE) {
            lockSession()
        }
    }

    fun onAppForegrounded() {
        if (isSystemActivityActive || SystemClock.uptimeMillis() < suppressLockUntilUptimeMs) {
            backgroundTimestamp = SystemClock.uptimeMillis()
            return
        }
        if (_lockTypeFlow.value != AppLockType.NONE && _isSessionUnlocked.value) {
            val timeout = _autoLockTimeoutFlow.value
            if (timeout == AutoLockTimeout.SCREEN_CLOSED) {
                // If screen closed was selected, session was locked on departure
                return
            }
            val threshold = timeout.durationMs
            val elapsed = SystemClock.uptimeMillis() - backgroundTimestamp
            if (backgroundTimestamp > 0L && elapsed >= threshold) {
                _isSessionUnlocked.value = false
            }
        }
    }

    // --- Brute-Force Rate Limiting ---

    fun isLockedOut(): Boolean {
        return SystemClock.uptimeMillis() < lockoutUntilUptimeMs
    }

    fun getRemainingLockoutSeconds(): Long {
        val remainingMs = lockoutUntilUptimeMs - SystemClock.uptimeMillis()
        return if (remainingMs > 0L) (remainingMs / 1000L) + 1L else 0L
    }

    fun getFailedAttempts(): Int = failedAttempts

    fun getRemainingAttemptsBeforeLockout(): Int {
        return when {
            failedAttempts < 5 -> (5 - failedAttempts).coerceAtLeast(0)
            failedAttempts < 10 -> (10 - failedAttempts).coerceAtLeast(0)
            else -> 0
        }
    }

    private fun recordFailedAttempt(): Long {
        failedAttempts++
        val now = SystemClock.uptimeMillis()
        val nowWall = System.currentTimeMillis()
        var lockoutDuration = 0L
        if (failedAttempts >= 10) {
            lockoutDuration = 120_000L // 2 minutes lockout
        } else if (failedAttempts >= 5) {
            lockoutDuration = 30_000L // 30 seconds lockout
        }

        if (lockoutDuration > 0L) {
            lockoutUntilUptimeMs = now + lockoutDuration
            prefs?.edit()
                ?.putInt(KEY_FAILED_ATTEMPTS, failedAttempts)
                ?.putLong(KEY_LOCKOUT_WALL_TIME, nowWall + lockoutDuration)
                ?.apply()
        } else {
            prefs?.edit()?.putInt(KEY_FAILED_ATTEMPTS, failedAttempts)?.apply()
        }
        return getRemainingLockoutSeconds()
    }

    private fun recordSuccessfulAttempt() {
        failedAttempts = 0
        lockoutUntilUptimeMs = 0L
        prefs?.edit()
            ?.remove(KEY_FAILED_ATTEMPTS)
            ?.remove(KEY_LOCKOUT_WALL_TIME)
            ?.apply()
    }

    // --- Biometric Authentication Prompt (Fingerprint / Face Unlock + PIN Fallback) ---

    fun authenticateWithBiometrics(
        activity: FragmentActivity,
        title: String = "Unlock Apus PDF",
        subtitle: String? = null,
        negativeButtonText: String = "Use Passcode",
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        if (isLockedOut()) {
            onError("Security lockout active. Try again later.")
            return
        }

        val mode = getBiometricMode(activity)
        val resolvedSubtitle = subtitle ?: when (mode) {
            BiometricMode.FINGERPRINT -> "Touch fingerprint sensor"
            BiometricMode.FACE -> "Look at camera to unlock"
            BiometricMode.BOTH -> "Touch fingerprint sensor or look at camera"
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(resolvedSubtitle)
            .setNegativeButtonText(negativeButtonText)
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK
            )
            .build()

        val biometricPrompt = BiometricPrompt(activity, executor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                unlockSession()
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                super.onAuthenticationError(errorCode, errString)
                if (errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                    errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                    errorCode == BiometricPrompt.ERROR_CANCELED
                ) {
                    // User chose to fall back to PIN without an error state
                    return
                }
                onError(errString.toString())
            }

            override fun onAuthenticationFailed() {
                super.onAuthenticationFailed()
                recordFailedAttempt()
                onError("Biometric authentication failed. Try again.")
            }
        })

        try {
            biometricPrompt.authenticate(promptInfo)
        } catch (e: Exception) {
            onError(e.localizedMessage ?: "Biometric prompt failed")
        }
    }

    // --- Device Lock Authentication Prompt (System Master PIN / Pattern / Biometrics) ---

    fun authenticateWithDeviceCredential(
        activity: FragmentActivity,
        title: String = "Unlock Apus PDF",
        subtitle: String = "Use your device screen lock PIN, Pattern, or Biometrics",
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        if (isLockedOut()) {
            onError("Security lockout active. Try again later.")
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val builder = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                        BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
        } else {
            @Suppress("DEPRECATION")
            builder.setDeviceCredentialAllowed(true)
        }

        val biometricPrompt = BiometricPrompt(activity, executor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                unlockSession()
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                super.onAuthenticationError(errorCode, errString)
                if (errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                    errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                    errorCode == BiometricPrompt.ERROR_CANCELED
                ) {
                    // User chose to fall back to PIN without an error state
                    return
                }
                onError(errString.toString())
            }

            override fun onAuthenticationFailed() {
                super.onAuthenticationFailed()
                recordFailedAttempt()
                onError("Device authentication failed. Try again.")
            }
        })

        try {
            biometricPrompt.authenticate(builder.build())
        } catch (e: Exception) {
            onError(e.localizedMessage ?: "Device credential prompt failed")
        }
    }

    private fun getDeviceSalt(): String {
        var salt = cachedSalt ?: prefs?.getString(KEY_DEVICE_SALT, null)
        if (salt.isNullOrBlank()) {
            salt = "Apus_" + java.util.UUID.randomUUID().toString().replace("-", "")
            prefs?.edit()?.putString(KEY_DEVICE_SALT, salt)?.apply()
        }
        cachedSalt = salt
        return salt
    }

    private fun pbkdf2Hash(input: String, salt: String): String {
        val spec = PBEKeySpec(input.toCharArray(), salt.toByteArray(Charsets.UTF_8), PBKDF2_ITERATIONS, 256)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val digest = factory.generateSecret(spec).encoded
        return PBKDF2_PREFIX + digest.fold("") { str, it -> str + "%02x".format(it) }
    }

    private fun legacySha256Hash(input: String, salt: String): String {
        val bytes = "$salt$input$salt".toByteArray(Charsets.UTF_8)
        val md = MessageDigest.getInstance("SHA-256")
        val digest = md.digest(bytes)
        return digest.fold("") { str, it -> str + "%02x".format(it) }
    }

    private fun verifySecretHash(input: String, savedHash: String): Boolean {
        val salt = cachedSalt ?: prefs?.getString(KEY_DEVICE_SALT, null)?.also { cachedSalt = it } ?: SALT
        return verifySecretHashWithSalt(input, savedHash, salt)
    }

    private fun verifySecretHashWithSalt(input: String, savedHash: String, salt: String): Boolean {
        val computed = if (savedHash.startsWith(PBKDF2_PREFIX)) {
            pbkdf2Hash(input, salt)
        } else {
            legacySha256Hash(input, salt)
        }
        return MessageDigest.isEqual(
            computed.toByteArray(Charsets.UTF_8),
            savedHash.toByteArray(Charsets.UTF_8)
        )
    }
}
