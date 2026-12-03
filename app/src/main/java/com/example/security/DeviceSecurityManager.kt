package com.example.security

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.security.MessageDigest

sealed class BiometricAvailability {
    data object Available : BiometricAvailability()
    data class Unavailable(val reason: String, val canFallbackToDevicePin: Boolean) : BiometricAvailability()
}

/**
 * Crash-proof Security Manager using AndroidX Biometric (API 23 - API 36),
 * KeyguardManager Device Credential fallback, and local SHA-256 PIN hashing.
 * Every biometric call is checked with BiometricManager.canAuthenticate() and wrapped in
 * SecurityException-safe guards so missing permissions or OEM quirks never crash the app.
 */
class DeviceSecurityManager(private val context: Context) {

    private val keyguardManager: KeyguardManager?
        get() = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager

    fun isPhonePasswordConfigured(): Boolean {
        return runCatching { keyguardManager?.isDeviceSecure == true }.getOrDefault(false)
    }

    fun hasBiometricPermissionGranted(): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                ContextCompat.checkSelfPermission(
                    context,
                    android.Manifest.permission.USE_BIOMETRIC
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                @Suppress("DEPRECATION")
                ContextCompat.checkSelfPermission(
                    context,
                    android.Manifest.permission.USE_FINGERPRINT
                ) == PackageManager.PERMISSION_GRANTED
            }
        } catch (_: SecurityException) {
            false
        }
    }

    private fun supportedAuthenticators(): Int {
        // On Android 11+ (API 30+), BIOMETRIC_WEAK or DEVICE_CREDENTIAL is natively supported together.
        // On Android 6-10 (API 23-29), use BIOMETRIC_WEAK + negative button fallback to avoid OEM IllegalArgumentException.
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK
        }
    }

    fun checkBiometricSupport(): BiometricAvailability {
        if (!hasBiometricPermissionGranted()) {
            return BiometricAvailability.Unavailable(
                reason = "Biometric permission is missing or denied by the system.",
                canFallbackToDevicePin = isPhonePasswordConfigured()
            )
        }

        return try {
            val bm = BiometricManager.from(context)
            val status = bm.canAuthenticate(supportedAuthenticators())
            when (status) {
                BiometricManager.BIOMETRIC_SUCCESS -> BiometricAvailability.Available
                BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> BiometricAvailability.Unavailable(
                    reason = "No fingerprint or biometric hardware on this device.",
                    canFallbackToDevicePin = isPhonePasswordConfigured()
                )
                BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> BiometricAvailability.Unavailable(
                    reason = "Biometric sensor is currently busy or unavailable.",
                    canFallbackToDevicePin = isPhonePasswordConfigured()
                )
                BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricAvailability.Unavailable(
                    reason = "No fingerprint or face enrolled in Android Settings.",
                    canFallbackToDevicePin = isPhonePasswordConfigured()
                )
                BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED -> BiometricAvailability.Unavailable(
                    reason = "Biometric sensor requires a system security update.",
                    canFallbackToDevicePin = isPhonePasswordConfigured()
                )
                else -> BiometricAvailability.Unavailable(
                    reason = "Biometric authentication is unavailable on this device.",
                    canFallbackToDevicePin = isPhonePasswordConfigured()
                )
            }
        } catch (se: SecurityException) {
            BiometricAvailability.Unavailable(
                reason = "Permission denied for biometric hardware (${se.message ?: "SecurityException"}).",
                canFallbackToDevicePin = isPhonePasswordConfigured()
            )
        } catch (t: Throwable) {
            BiometricAvailability.Unavailable(
                reason = "Biometric check failed: ${t.message ?: "unsupported"}",
                canFallbackToDevicePin = isPhonePasswordConfigured()
            )
        }
    }

    fun canUseNativeBiometricPrompt(): Boolean {
        return checkBiometricSupport() is BiometricAvailability.Available
    }

    /**
     * Triggers AndroidX BiometricPrompt safely across API 23..36.
     * Pre-checks BiometricManager.canAuthenticate() and wraps every call against SecurityException.
     */
    fun showNativeFingerprintPrompt(
        activity: FragmentActivity,
        title: String,
        subtitle: String,
        onSuccess: () -> Unit,
        onFallbackToKeyguard: () -> Unit,
        onError: (String) -> Unit
    ) {
        when (val check = checkBiometricSupport()) {
            is BiometricAvailability.Unavailable -> {
                onError(check.reason)
                if (check.canFallbackToDevicePin) {
                    onFallbackToKeyguard()
                }
                return
            }
            BiometricAvailability.Available -> Unit
        }

        try {
            val executor = ContextCompat.getMainExecutor(activity)
            val callback = object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    when (errorCode) {
                        BiometricPrompt.ERROR_NEGATIVE_BUTTON -> onFallbackToKeyguard()
                        BiometricPrompt.ERROR_NO_BIOMETRICS -> {
                            onError("No fingerprint enrolled in device settings.")
                            onFallbackToKeyguard()
                        }
                        BiometricPrompt.ERROR_HW_NOT_PRESENT -> {
                            onError("No biometric hardware found on this device.")
                            onFallbackToKeyguard()
                        }
                        BiometricPrompt.ERROR_HW_UNAVAILABLE -> {
                            onError("Biometric hardware is currently unavailable.")
                            onFallbackToKeyguard()
                        }
                        BiometricPrompt.ERROR_USER_CANCELED,
                        BiometricPrompt.ERROR_CANCELED -> Unit
                        else -> onError(errString.toString().ifBlank { "Biometric error ($errorCode)" })
                    }
                }
            }

            val biometricPrompt = BiometricPrompt(activity, executor, callback)
            val authenticators = supportedAuthenticators()
            val promptInfoBuilder = BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setAllowedAuthenticators(authenticators)

            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                promptInfoBuilder.setNegativeButtonText("Use Phone Password")
            }

            biometricPrompt.authenticate(promptInfoBuilder.build())
        } catch (se: SecurityException) {
            onError("Biometric permission denied (${se.message ?: "SecurityException"}). Falling back safely.")
            onFallbackToKeyguard()
        } catch (t: Throwable) {
            onError("Unable to open biometric dialog: ${t.message ?: "unknown error"}")
            onFallbackToKeyguard()
        }
    }

    @Suppress("DEPRECATION")
    fun createPhonePasswordIntent(title: String, description: String): Intent? {
        return try {
            val km = keyguardManager ?: return null
            if (!km.isDeviceSecure) return null
            km.createConfirmDeviceCredentialIntent(title, description)
        } catch (_: Throwable) {
            null
        }
    }

    fun hashPin(pin: String): String {
        val salt = "meo_aura_local_pin_v1"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$salt:$pin".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun verifyPin(inputPin: String, storedHash: String?): Boolean {
        if (storedHash.isNullOrBlank()) return false
        return hashPin(inputPin) == storedHash
    }
}
