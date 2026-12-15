package com.fityatra.app.ai

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** Stores AI provider keys encrypted with the Android Keystore. Keys never leave the device except to the provider. */
class ApiKeyStore(context: Context) {
    private val prefs: SharedPreferences by lazy {
        val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context, "fityatra_secure", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun get(providerId: String): String? = prefs.getString("key_$providerId", null)?.takeIf { it.isNotBlank() }

    fun set(providerId: String, value: String?) {
        prefs.edit().apply {
            if (value.isNullOrBlank()) remove("key_$providerId") else putString("key_$providerId", value.trim())
        }.apply()
    }
}
