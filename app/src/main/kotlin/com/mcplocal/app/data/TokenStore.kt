package com.mcplocal.app.data

import android.content.Context
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.mcplocal.app.data.secure.AndroidKeystoreKeyProvider
import com.mcplocal.app.data.secure.EncryptedFileStore
import com.mcplocal.app.data.secure.SecretKeyProvider
import java.io.File

/**
 * Stores the Hugging Face access token, encrypted with the app's Keystore
 * key (see [EncryptedFileStore]). The token is only needed for gated repos
 * (e.g. Gemma-license models); Apache-2.0 repos like gemma-4 download
 * without one.
 *
 * Earlier versions kept the token in `EncryptedSharedPreferences` from
 * `androidx.security:security-crypto`, which Google deprecated in 2025 with
 * no further releases. On first use this class reads any token left there
 * once, moves it into the new store and deletes the old preferences file.
 * That one-time read is the only remaining use of the deprecated library;
 * once every install has migrated, the dependency can be dropped.
 */
class TokenStore(
    private val context: Context,
    keyProvider: SecretKeyProvider = AndroidKeystoreKeyProvider,
) {

    private val store = EncryptedFileStore(context.filesDir, "hf_token", keyProvider)
    private val lock = Any()

    init {
        synchronized(lock) { migrateFromLegacyPrefsIfPresent() }
    }

    var token: String
        get() = synchronized(lock) { store.read().orEmpty() }
        set(value) = synchronized(lock) { store.write(value.trim()) }

    @Suppress("DEPRECATION")
    private fun migrateFromLegacyPrefsIfPresent() {
        // Checked by file, not by opening the prefs: opening them would create the
        // old library's master key in the Keystore even on fresh installs.
        val legacyFile = File(context.applicationInfo.dataDir, "shared_prefs/$LEGACY_PREFS.xml")
        if (!legacyFile.exists()) return
        try {
            val legacy = EncryptedSharedPreferences.create(
                context,
                LEGACY_PREFS,
                MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
            val oldToken = legacy.getString(LEGACY_KEY_TOKEN, "").orEmpty()
            if (oldToken.isNotBlank() && store.read().isNullOrBlank()) store.write(oldToken.trim())
            legacy.edit().clear().commit()
            context.deleteSharedPreferences(LEGACY_PREFS)
            Log.i(TAG, "Migrated Hugging Face token off the deprecated security-crypto store")
        } catch (t: Throwable) {
            // Leave the old file in place so a later start can retry; the user can
            // also simply re-enter the token in the Models tab.
            Log.e(TAG, "Could not migrate the Hugging Face token from the old store", t)
        }
    }

    private companion object {
        const val TAG = "TokenStore"
        const val LEGACY_PREFS = "hf_secure_prefs"
        const val LEGACY_KEY_TOKEN = "hf_token"
    }
}
