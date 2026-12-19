package app.letsdive.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import app.letsdive.core.provider.SecretCrypto
import java.io.File
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Provider API-key storage (spec §8.1 auth reference, §12.7, §13).
 *
 * - The AES-256 key is generated inside the Android Keystore
 *   (`AndroidKeyStore`), non-exportable, used only for AES-GCM.
 * - Only ciphertext (Base64) is written, to a file in `noBackupFilesDir`,
 *   so Android backup and device transfer exclude it by construction.
 * - The plaintext key exists only transiently in memory at entry/call time.
 *   It is never logged, never put in DataStore/Room, and the UI shows only
 *   "key saved / not saved" plus a masked last-4 hint stored separately
 *   from the ciphertext filename (hint is not derived at read time).
 * - Delete removes the ciphertext file; the Keystore key remains but is
 *   useless without ciphertext. Revoking in the provider console is the
 *   owner's ultimate control and is explained in the UI/README.
 */
class SecureKeyStore(context: Context) {

    private val dir: File = File(context.noBackupFilesDir, "secrets").apply { mkdirs() }

    // Provider ids are internal constants; validate anyway so a future
    // caller can never turn an id into a path traversal (Phase 9 audit).
    private fun safeId(providerId: String): String {
        require(providerId.matches(Regex("[a-z0-9_-]{1,64}"))) { "bad provider id" }
        return providerId
    }

    private fun keyFile(providerId: String) = File(dir, "${safeId(providerId)}.key")
    private fun hintFile(providerId: String) = File(dir, "${safeId(providerId)}.hint")

    fun hasKey(providerId: String): Boolean = keyFile(providerId).exists()

    /** Masked hint like "…ab12" for UI confirmation; never the full key. */
    fun hint(providerId: String): String? =
        hintFile(providerId).takeIf { it.exists() }?.readText()?.trim()?.ifEmpty { null }

    fun saveKey(providerId: String, apiKey: String) {
        val trimmed = apiKey.trim()
        require(trimmed.isNotEmpty()) { "API key is empty" }
        val blob = SecretCrypto.encrypt(keystoreKey(), trimmed)
        keyFile(providerId).writeText(Base64.encodeToString(blob, Base64.NO_WRAP))
        hintFile(providerId).writeText("…" + trimmed.takeLast(4))
    }

    /** Returns the plaintext key, or null if absent/unreadable. Never throws to UI. */
    fun readKey(providerId: String): String? {
        val file = keyFile(providerId)
        if (!file.exists()) return null
        return try {
            val blob = Base64.decode(file.readText().trim(), Base64.NO_WRAP)
            SecretCrypto.decrypt(keystoreKey(), blob)
        } catch (e: Exception) {
            // Tampered ciphertext, invalidated Keystore key, etc. Honest
            // "unreadable" — caller asks the owner to re-enter the key.
            null
        }
    }

    fun deleteKey(providerId: String) {
        keyFile(providerId).delete()
        hintFile(providerId).delete()
    }

    /** Privacy wipe: remove every stored key + hint (Phase 9 danger zone). */
    fun deleteAllKeys(): Int {
        val files = dir.listFiles()?.filter {
            it.name.endsWith(".key") || it.name.endsWith(".hint")
        } ?: emptyList()
        files.forEach { it.delete() }
        return files.count { it.name.endsWith(".key") }
    }

    private fun keystoreKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let {
            return it.secretKey
        }
        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore",
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val ALIAS = "letsdive_provider_keys_v1"
    }
}
