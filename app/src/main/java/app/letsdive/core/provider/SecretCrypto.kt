package app.letsdive.core.provider

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-GCM secret codec (spec §12.7, §13). Pure JCE so the round-trip is
 * JVM-tested with a generated key; on device the key lives in the Android
 * Keystore and never leaves it (see data/SecureKeyStore.kt).
 *
 * Wire format: version(1) || iv(12) || ciphertext+tag. Base64 is applied by
 * the storage layer. A fresh random IV per encryption; tampering fails the
 * GCM tag check and throws — callers must treat that as "key unreadable",
 * never fall back to plaintext.
 */
object SecretCrypto {
    private const val VERSION: Byte = 1
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    fun encrypt(key: SecretKey, plaintext: String, @Suppress("UNUSED_PARAMETER") random: SecureRandom = SecureRandom()): ByteArray {
        // Phase 10 crash root cause: Android Keystore keys are generated
        // with setRandomizedEncryptionRequired(true), so the Keystore
        // FORBIDS caller-supplied IVs ("Caller-provided IV not permitted")
        // and every Save Key crashed. Let the cipher generate the IV and
        // read it back; wire format unchanged, decrypt unchanged.
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        require(iv != null && iv.size == IV_BYTES) { "cipher generated no IV" }
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return byteArrayOf(VERSION) + iv + ciphertext
    }

    fun decrypt(key: SecretKey, blob: ByteArray): String {
        require(blob.size > 1 + IV_BYTES) { "secret blob too short" }
        require(blob[0] == VERSION) { "unknown secret blob version" }
        val iv = blob.copyOfRange(1, 1 + IV_BYTES)
        val ciphertext = blob.copyOfRange(1 + IV_BYTES, blob.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }
}
