package org.nizhal.app.data.db

import android.content.Context
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.SecureRandom

/**
 * Generates (once) and retrieves the SQLCipher database passphrase.
 *
 * The passphrase itself is a random 256-bit value, never derived from
 * anything guessable; it is stored in [EncryptedSharedPreferences], which
 * wraps it with a key held in the Android Keystore (AES256-GCM master
 * key, non-exportable). This satisfies the product rule "encrypt the
 * local database with a key in the Android Keystore" without hand-rolling
 * Keystore Cipher plumbing.
 */
object DbPassphraseProvider {
    private const val PREFS_FILE_NAME = "nizhal_secure_prefs"
    private const val PREF_KEY = "db_passphrase_b64"

    fun getOrCreatePassphrase(context: Context): ByteArray {
        val prefs = encryptedPrefs(context)
        val existing = prefs.getString(PREF_KEY, null)
        if (existing != null) {
            return Base64.decode(existing, Base64.NO_WRAP)
        }
        val newPassphrase = ByteArray(32)
        SecureRandom().nextBytes(newPassphrase)
        prefs.edit().putString(PREF_KEY, Base64.encodeToString(newPassphrase, Base64.NO_WRAP)).apply()
        return newPassphrase
    }

    /** Used only by the "clear everything now" flow: forgetting this key
     * makes any existing encrypted database file permanently unreadable,
     * which is an acceptable (and fast) way to satisfy a full wipe when
     * combined with also deleting the database file itself. */
    fun forgetPassphrase(context: Context) {
        encryptedPrefs(context).edit().remove(PREF_KEY).apply()
    }

    private fun encryptedPrefs(context: Context) = EncryptedSharedPreferences.create(
        context,
        PREFS_FILE_NAME,
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )
}
