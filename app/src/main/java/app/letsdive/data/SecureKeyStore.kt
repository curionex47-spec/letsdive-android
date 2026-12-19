package app.letsdive.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import app.letsdive.core.provider.SecretCrypto
import app.letsdive.core.ui.KeySaveOutcome
import app.letsdive.core.ui.keySaveFailure
import app.letsdive.core.ui.validateApiKey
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

    fun hasKey(providerId: String): Boolean =
        runCatching { keyFile(providerId).exists() }.getOrDefault(false)

    /** Masked hint like "…ab12" for UI confirmation; never the full key. */
    fun hint(providerId: String): String? = runCatching {
        hintFile(providerId).takeIf { it.exists() }?.readText()?.trim()?.ifEmpty { null }
    }.getOrNull()

    /**
     * Bulletproof save (Phase 10 crash fix): validation first, every
     * Keystore/IO failure mapped to an honest outcome. NEVER throws —
     * the owner crashed to the home screen tapping Save Key in rc1,
     * where an uncaught Keystore/IO exception escaped the click handler.
     */
    fun saveKey(providerId: String, apiKey: String): KeySaveOutcome {
        validateApiKey(apiKey)?.let { return it }
        val trimmed = apiKey.trim()
        return try {
            val blob = SecretCrypto.encrypt(keystoreKey(), trimmed)
            // Write ciphertext first, hint second; a hint failure must
            // not lose a saved key.
            keyFile(providerId).writeText(Base64.encodeToString(blob, Base64.NO_WRAP))
            runCatching { hintFile(providerId).writeText("…" + trimmed.takeLast(4)) }
            KeySaveOutcome.Saved
        } catch (e: Exception) {
            keySaveFailure(e)
        }
    }

    /** Returns the plaintext key, or null if absent/unreadable. Never throws to UI. */
    fun readKey(providerId: String): String? {
        val file = runCatching { keyFile(providerId) }.getOrNull() ?: return null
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
        runCatching { keyFile(providerId).delete() }
        runCatching { hintFile(providerId).delete() }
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
