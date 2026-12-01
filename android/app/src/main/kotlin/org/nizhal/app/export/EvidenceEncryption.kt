package org.nizhal.app.export

import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Optional password protection for an exported evidence PDF (product
 * rule: "password-protected exports option"). PdfDocument has no native
 * encryption, so instead of a half-working fake-password PDF, this wraps
 * the whole exported file in a small AES-256-GCM container keyed from
 * the user's password via PBKDF2 -- a plain, auditable format with no
 * proprietary PDF-encryption library dependency. The resulting
 * `.nizhal-evidence` file needs this app (or the documented
 * openssl recipe in the README) to open; that tradeoff is explained to
 * the user at export time.
 */
object EvidenceEncryption {
    private const val ITERATIONS = 150_000
    private const val KEY_LENGTH_BITS = 256
    private const val SALT_LENGTH = 16
    private const val IV_LENGTH = 12

    fun encryptFile(source: File, password: CharArray): File {
        val salt = ByteArray(SALT_LENGTH).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(IV_LENGTH).also { SecureRandom().nextBytes(it) }
        val key = deriveKey(password, salt)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val ciphertext = cipher.doFinal(source.readBytes())

        val output = File(source.parentFile, source.nameWithoutExtension + ".nizhal-evidence")
        output.outputStream().use { out ->
            out.write(MAGIC)
            out.write(salt)
            out.write(iv)
            out.write(ciphertext)
        }
        source.delete()
        return output
    }

    fun decryptFile(encrypted: File, password: CharArray): ByteArray {
        val bytes = encrypted.readBytes()
        require(bytes.size > MAGIC.size + SALT_LENGTH + IV_LENGTH) { "File too small to be a valid evidence container" }
        require(bytes.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) { "Not a Nizhal evidence file" }

        var offset = MAGIC.size
        val salt = bytes.copyOfRange(offset, offset + SALT_LENGTH); offset += SALT_LENGTH
        val iv = bytes.copyOfRange(offset, offset + IV_LENGTH); offset += IV_LENGTH
        val ciphertext = bytes.copyOfRange(offset, bytes.size)

        val key = deriveKey(password, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        return cipher.doFinal(ciphertext)
    }

    private fun deriveKey(password: CharArray, salt: ByteArray): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(password, salt, ITERATIONS, KEY_LENGTH_BITS)
        val raw = factory.generateSecret(spec).encoded
        return SecretKeySpec(raw, "AES")
    }

    private val MAGIC = "NZEV1".toByteArray(Charsets.US_ASCII)
}
