package com.example.security

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import java.security.MessageDigest

/**
 * Handles native Android Fingerprint / BiometricPrompt (API 28+),
 * KeyguardManager Phone Password fallback, and local SHA-256 PIN hashing.
 * Once verified, the state is stored persistently in DataStore so re-verification is not required.
 */
class DeviceSecurityManager(private val context: Context) {

    private val keyguardManager: KeyguardManager?
        get() = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager

    fun isPhonePasswordConfigured(): Boolean {
        return keyguardManager?.isDeviceSecure == true
    }

    fun canUseNativeBiometricPrompt(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bm = context.getSystemService(BiometricManager::class.java) ?: return false
            val res = bm.canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            return res == BiometricManager.BIOMETRIC_SUCCESS
        }
        return isPhonePasswordConfigured()
    }

    /**
     * Triggers Android's native Fingerprint / Biometric + Device Credential prompt directly on API 28+.
     * Falls back to false if caller should launch Keyguard credential Intent instead.
     */
    fun showNativeFingerprintPrompt(
        activity: Activity,
        title: String,
        subtitle: String,
        onSuccess: () -> Unit,
        onFallbackToKeyguard: () -> Unit,
        onError: (String) -> Unit
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            onFallbackToKeyguard()
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val cancellationSignal = CancellationSignal()

        val builder = BiometricPrompt.Builder(activity)
            .setTitle(title)
            .setSubtitle(subtitle)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            @Suppress("DEPRECATION")
            builder.setDeviceCredentialAllowed(true)
        } else {
            builder.setNegativeButton("Use Password", executor) { _, _ ->
                onFallbackToKeyguard()
            }
        }

        val prompt = builder.build()
        prompt.authenticate(
            cancellationSignal,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                    if (errorCode == BiometricPrompt.BIOMETRIC_ERROR_NO_BIOMETRICS ||
                        errorCode == BiometricPrompt.BIOMETRIC_ERROR_HW_NOT_PRESENT ||
                        errorCode == BiometricPrompt.BIOMETRIC_ERROR_HW_UNAVAILABLE
                    ) {
                        onFallbackToKeyguard()
                    } else if (errorCode != BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED &&
                        errorCode != BiometricPrompt.BIOMETRIC_ERROR_CANCELED
                    ) {
                        onError(errString?.toString() ?: "Verification error ($errorCode)")
                    }
                }
            }
        )
    }

    @Suppress("DEPRECATION")
    fun createPhonePasswordIntent(title: String, description: String): Intent? {
        val km = keyguardManager ?: return null
        if (!km.isDeviceSecure) return null
        return km.createConfirmDeviceCredentialIntent(title, description)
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
