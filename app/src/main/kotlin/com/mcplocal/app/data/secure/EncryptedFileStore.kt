package com.mcplocal.app.data.secure

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import java.security.UnrecoverableKeyException
import android.security.keystore.KeyPermanentlyInvalidatedException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Supplies the AES key used for at-rest encryption. Swappable so JVM unit tests can use a software key. */
fun interface SecretKeyProvider {
    fun key(): SecretKey

    /** Forget a key that is permanently unusable so the next [key] call creates a fresh one. */
    fun discardUnusableKey() {}
}

/**
 * Names of the stores (`memories.json`, …) whose encrypted file could not be decrypted and was
 * reset to empty — after a lock-screen change that invalidated the key, a restore onto another
 * device, or a wiped Keystore. The UI shows a one-time "your saved X could not be restored"
 * notice from this instead of the data silently vanishing.
 */
object SecureStoreNotices {
    private val _resetStores = MutableStateFlow<Set<String>>(emptySet())
    val resetStores: StateFlow<Set<String>> = _resetStores.asStateFlow()

    internal fun report(baseName: String) = _resetStores.update { it + baseName }

    /** Call once the notice has been shown. */
    fun acknowledge() {
        _resetStores.value = emptySet()
    }
}

/**
 * The production key: one AES-256-GCM key generated inside the Android
 * Keystore and never exported. Replaces `androidx.security:security-crypto`
 * (deprecated by Google in 2025, no further releases) with the platform
 * API Google points to as its replacement.
 *
 * No user-authentication requirement on the key, deliberately: the
 * heartbeat worker reads memories in the background, when there is no
 * user present to unlock anything.
 */
object AndroidKeystoreKeyProvider : SecretKeyProvider {

    private const val KEYSTORE = "AndroidKeyStore"
    private const val ALIAS = "mcplocal_storage_key_v1"

    @Volatile
    private var cached: SecretKey? = null

    override fun key(): SecretKey {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
            val existing = try {
                keyStore.getKey(ALIAS, null) as? SecretKey
            } catch (e: UnrecoverableKeyException) {
                // The key exists but can never be used again (e.g. invalidated by a security
                // change). Replace it; whatever it encrypted is reset by EncryptedFileStore.
                Log.e("KeystoreKey", "Storage key unusable; creating a new one", e)
                keyStore.deleteEntry(ALIAS)
                null
            }
            val key = existing ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
                init(
                    KeyGenParameterSpec.Builder(
                        ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                    )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build(),
                )
                generateKey()
            }
            cached = key
            return key
        }
    }

    override fun discardUnusableKey() {
        synchronized(this) {
            cached = null
            runCatching { KeyStore.getInstance(KEYSTORE).apply { load(null) }.deleteEntry(ALIAS) }
        }
    }
}

/**
 * Pure encrypt/decrypt for one small blob. Format: `MLE1` magic, 12-byte
 * IV, then AES-GCM ciphertext with its 128-bit tag. [associatedData] (the
 * file's logical name) is authenticated but not stored, so a file copied
 * over a different store's file fails to decrypt instead of being
 * silently read as the wrong data.
 */
internal object BlobCipher {

    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private val MAGIC = byteArrayOf('M'.code.toByte(), 'L'.code.toByte(), 'E'.code.toByte(), '1'.code.toByte())

    fun encrypt(key: SecretKey, plaintext: ByteArray, associatedData: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        // No IV passed: Keystore keys require the cipher to pick a random IV
        // itself (randomized encryption), and doing the same for software
        // keys keeps one code path.
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(associatedData)
        val ciphertext = cipher.doFinal(plaintext)
        val iv = cipher.iv
        check(iv.size == IV_BYTES) { "Unexpected GCM IV length ${iv.size}" }
        return MAGIC + iv + ciphertext
    }

    /** Throws [GeneralSecurityException] on a wrong key, wrong [associatedData], or tampered data. */
    fun decrypt(key: SecretKey, blob: ByteArray, associatedData: ByteArray): ByteArray {
        if (blob.size < MAGIC.size + IV_BYTES || !blob.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) {
            throw GeneralSecurityException("Not an encrypted store file")
        }
        val iv = blob.copyOfRange(MAGIC.size, MAGIC.size + IV_BYTES)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(associatedData)
        return cipher.doFinal(blob, MAGIC.size + IV_BYTES, blob.size - MAGIC.size - IV_BYTES)
    }
}

/**
 * One encrypted text file in app-private storage, e.g. `memories.json.enc`
 * for [baseName] `memories.json`.
 *
 * **Migration:** if the encrypted file does not exist yet but the legacy
 * plain-text [baseName] does (a pre-encryption install), [read] returns the
 * legacy content and immediately rewrites it encrypted. The plain file is
 * deleted only after the encrypted copy has been written and read back
 * successfully, so a failure part-way through never loses data: the next
 * start simply tries again.
 *
 * **Unreadable data:** if the encrypted file cannot be decrypted (the
 * Keystore key is gone, for example after a device-to-device restore, which
 * never carries Keystore keys), it is moved aside to `<name>.unreadable`
 * rather than deleted, and [read] returns null so the caller starts empty.
 *
 * Not thread-safe on its own: every caller already serializes access with
 * its own lock, and this class is used only under that lock.
 */
class EncryptedFileStore(
    private val directory: File,
    private val baseName: String,
    private val keyProvider: SecretKeyProvider = AndroidKeystoreKeyProvider,
) {

    private val encryptedFile = File(directory, "$baseName.enc")
    private val legacyPlainFile = File(directory, baseName)
    private val associatedData = baseName.toByteArray(Charsets.UTF_8)

    /** The stored text, or null when nothing (readable) is stored. */
    fun read(): String? {
        if (encryptedFile.exists()) {
            return try {
                val bytes = BlobCipher.decrypt(keyProvider.key(), encryptedFile.readBytes(), associatedData)
                // An earlier migration may have written the encrypted copy but been
                // killed before deleting the plain one; finish that cleanup now.
                deleteLegacyPlainFiles()
                String(bytes, Charsets.UTF_8)
            } catch (e: KeyPermanentlyInvalidatedException) {
                // Key is gone for good: drop it so writes work again, and reset this store.
                keyProvider.discardUnusableKey()
                moveAsideUnreadable(e)
                null
            } catch (e: GeneralSecurityException) {
                moveAsideUnreadable(e)
                null
            } catch (e: ProviderException) {
                // Keystore daemon hiccup (not proof the key is lost): leave the file alone.
                Log.e(TAG, "Keystore unavailable while reading ${encryptedFile.name}; starting empty this run", e)
                null
            }
        }
        if (legacyPlainFile.exists()) return migrateLegacyPlainFile()
        return null
    }

    /** Encrypts and stores [text]. Atomic: written to a temp file, then renamed over the old one. */
    fun write(text: String) {
        val plain = text.toByteArray(Charsets.UTF_8)
        val blob = try {
            BlobCipher.encrypt(keyProvider.key(), plain, associatedData)
        } catch (e: KeyPermanentlyInvalidatedException) {
            keyProvider.discardUnusableKey()
            BlobCipher.encrypt(keyProvider.key(), plain, associatedData)
        }
        val partial = File(directory, encryptedFile.name + ".part")
        partial.writeBytes(blob)
        if (!partial.renameTo(encryptedFile)) {
            encryptedFile.delete()
            check(partial.renameTo(encryptedFile)) { "Could not persist ${encryptedFile.name}" }
        }
    }

    private fun migrateLegacyPlainFile(): String {
        val plain = legacyPlainFile.readText()
        try {
            write(plain)
            val verified = BlobCipher.decrypt(keyProvider.key(), encryptedFile.readBytes(), associatedData)
            check(String(verified, Charsets.UTF_8) == plain) { "Encrypted copy did not read back identically" }
            deleteLegacyPlainFiles()
            Log.i(TAG, "Migrated $baseName to encrypted storage")
        } catch (t: Throwable) {
            // Keep the plain original; the encrypted copy (if any) is dropped so the
            // next start retries the migration from the original instead of from it.
            encryptedFile.delete()
            Log.e(TAG, "Encrypting $baseName failed; plain copy kept, will retry next start", t)
        }
        return plain
    }

    private fun deleteLegacyPlainFiles() {
        if (legacyPlainFile.exists() && !legacyPlainFile.delete()) {
            Log.w(TAG, "Could not delete legacy plain file $baseName")
        }
        File(directory, "$baseName.part").delete()
    }

    private fun moveAsideUnreadable(cause: Throwable) {
        val aside = File(directory, encryptedFile.name + ".unreadable")
        aside.delete()
        val moved = encryptedFile.renameTo(aside)
        Log.e(TAG, "Could not decrypt ${encryptedFile.name} (moved aside: $moved); starting empty", cause)
        SecureStoreNotices.report(baseName)
    }

    private companion object {
        const val TAG = "EncryptedFileStore"
    }
}
