package com.fityatra.app.ai

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** Small secrets kept per provider: the API token and values that go with it. */
interface SecretStore {
    fun get(providerId: String): String?
    fun set(providerId: String, value: String?)
    fun extra(providerId: String, name: String): String?
    fun setExtra(providerId: String, name: String, value: String?)
}

/** Stores AI provider keys encrypted with the Android Keystore. Keys never leave the device except to the provider. */
class ApiKeyStore(context: Context) : SecretStore {
    private val prefs: SharedPreferences by lazy {
        val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context, "fityatra_secure", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    override fun get(providerId: String): String? = prefs.getString("key_$providerId", null)?.takeIf { it.isNotBlank() }

    override fun set(providerId: String, value: String?) {
        prefs.edit().apply {
            if (value.isNullOrBlank()) remove("key_$providerId") else putString("key_$providerId", value.trim())
        }.apply()
    }

    /** Server address for self-hosted providers. */
    fun baseUrl(providerId: String): String? = prefs.getString("url_$providerId", null)?.takeIf { it.isNotBlank() }

    fun setBaseUrl(providerId: String, value: String?) {
        prefs.edit().apply {
            if (value.isNullOrBlank()) remove("url_$providerId") else putString("url_$providerId", value.trim())
        }.apply()
    }

    fun connection(providerId: String) = AiConnection(get(providerId), baseUrl(providerId))

    /** Other small values that belong with a provider's key, such as the signed-in email. */
    override fun extra(providerId: String, name: String): String? = prefs.getString("${name}_$providerId", null)?.takeIf { it.isNotBlank() }

    override fun setExtra(providerId: String, name: String, value: String?) {
        prefs.edit().apply {
            if (value.isNullOrBlank()) remove("${name}_$providerId") else putString("${name}_$providerId", value.trim())
        }.apply()
    }
}
