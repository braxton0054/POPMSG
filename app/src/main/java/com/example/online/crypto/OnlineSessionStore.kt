package com.example.online.crypto

import android.content.Context
import android.util.Base64
import com.example.online.data.OnlineAuthSession
import java.nio.charset.StandardCharsets

/**
 * Stores only the active Online Chat session metadata (never passwords or private keys),
 * encrypted at rest using the Android Keystore master key.
 */
class OnlineSessionStore(context: Context, private val crypto: OnlineCrypto) {
    private val prefs = context.getSharedPreferences("online_session_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_USER_ID = "enc_user_id"
        private const val KEY_EMAIL = "enc_email"
        private const val KEY_USERNAME = "enc_username"
        private const val KEY_DISPLAY_NAME = "enc_display_name"
        private const val KEY_PUBLIC_KEY = "enc_public_key"
        private const val KEY_FINGERPRINT = "enc_fingerprint"
        private const val KEY_ACCESS_TOKEN = "enc_access_token"
        private const val KEY_REFRESH_TOKEN = "enc_refresh_token"
    }

    fun saveSession(session: OnlineAuthSession) {
        prefs.edit()
            .putString(KEY_USER_ID, encrypt(session.userId))
            .putString(KEY_EMAIL, encrypt(session.email))
            .putString(KEY_USERNAME, encrypt(session.username))
            .putString(KEY_DISPLAY_NAME, encrypt(session.displayName))
            .putString(KEY_PUBLIC_KEY, encrypt(session.publicKeyB64))
            .putString(KEY_FINGERPRINT, encrypt(session.publicKeyFingerprint))
            .putString(KEY_ACCESS_TOKEN, encrypt(session.accessToken))
            .putString(KEY_REFRESH_TOKEN, encrypt(session.refreshToken))
            .apply()
    }

    fun loadSession(): OnlineAuthSession? {
        return try {
            val uid = decrypt(prefs.getString(KEY_USER_ID, null) ?: return null)
            val email = decrypt(prefs.getString(KEY_EMAIL, null) ?: return null)
            val uname = decrypt(prefs.getString(KEY_USERNAME, null) ?: return null)
            val dname = decrypt(prefs.getString(KEY_DISPLAY_NAME, null) ?: return null)
            val pub = decrypt(prefs.getString(KEY_PUBLIC_KEY, null) ?: return null)
            val fp = decrypt(prefs.getString(KEY_FINGERPRINT, null) ?: return null)
            val accessToken = decrypt(prefs.getString(KEY_ACCESS_TOKEN, null) ?: return null)
            val refreshToken = prefs.getString(KEY_REFRESH_TOKEN, null)?.let { decrypt(it) }.orEmpty()
            if (accessToken.isBlank()) {
                clear()
                return null
            }
            OnlineAuthSession(uid, email, uname, dname, pub, fp, accessToken, refreshToken)
        } catch (_: Exception) {
            clear()
            null
        }
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private fun encrypt(value: String): String {
        val wrapped = crypto.wrapWithKeystore(value.toByteArray(StandardCharsets.UTF_8))
        return Base64.encodeToString(wrapped, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val raw = Base64.decode(encoded, Base64.NO_WRAP)
        return String(crypto.unwrapWithKeystore(raw), StandardCharsets.UTF_8)
    }
}
