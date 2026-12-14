package com.luxpower.widget.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Password + session cookie storage: AES-GCM with a key in the Android
 * Keystore. Ciphertext lives in SharedPreferences; plaintext never does.
 */
object CredentialsStore {

    private const val PREFS_NAME = "luxpower_credentials_enc"
    private const val KEY_ALIAS = "luxpower_creds_v1"
    private const val KEY_PASSWORD = "password_enc"
    private const val KEY_COOKIE = "cookie_enc"
    private const val GCM_TAG_BITS = 128
    private const val IV_SIZE = 12

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore")
        keyStore.load(null)
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encrypt(plaintext: String): String {
        if (plaintext.isEmpty()) return ""
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val data = iv + cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(data, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String {
        if (stored.isEmpty()) return ""
        return try {
            val data = Base64.decode(stored, Base64.NO_WRAP)
            val iv = data.copyOfRange(0, IV_SIZE)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(data.copyOfRange(IV_SIZE, data.size)), Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    fun setPassword(context: Context, value: String) {
        prefs(context).edit().putString(KEY_PASSWORD, encrypt(value)).apply()
    }

    fun getPassword(context: Context): String = decrypt(prefs(context).getString(KEY_PASSWORD, "") ?: "")

    fun setCookie(context: Context, value: String) {
        prefs(context).edit().putString(KEY_COOKIE, encrypt(value)).apply()
    }

    fun getCookie(context: Context): String = decrypt(prefs(context).getString(KEY_COOKIE, "") ?: "")

    fun clearCookie(context: Context) {
        prefs(context).edit().remove(KEY_COOKIE).apply()
    }

    /**
     * One-time migration from the legacy plaintext SharedPreferences:
     * encrypt password/cookie and remove the plaintext copies.
     */
    fun migrateLegacy(context: Context) {
        val legacy = context.applicationContext.getSharedPreferences("luxpower_widget_prefs", Context.MODE_PRIVATE)
        val editor = legacy.edit()
        var changed = false

        val plainPassword = legacy.getString("password", "") ?: ""
        if (plainPassword.isNotEmpty()) {
            if (getPassword(context).isEmpty()) setPassword(context, plainPassword)
            editor.remove("password")
            changed = true
        }
        val plainCookie = legacy.getString("cookie", "") ?: ""
        if (plainCookie.isNotEmpty()) {
            if (getCookie(context).isEmpty()) setCookie(context, plainCookie)
            editor.remove("cookie")
            changed = true
        }
        if (changed) editor.apply()
    }
}
