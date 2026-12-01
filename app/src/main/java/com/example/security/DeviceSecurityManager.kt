package com.example.security

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import java.security.MessageDigest

/**
 * Handles Phone Password / Device Credential checks (KeyguardManager)
 * and salted SHA-256 fallback App Security PIN when device lock isn't configured.
 */
class DeviceSecurityManager(private val context: Context) {

    private val keyguardManager: KeyguardManager?
        get() = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager

    fun isPhonePasswordConfigured(): Boolean {
        return keyguardManager?.isDeviceSecure == true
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
