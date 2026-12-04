package dev.ontime.data

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal object BackupEncryption {
    private const val prefix = "ON-TIME-ENCRYPTED-1."
    private const val maxBytes = 16 * 1024 * 1024
    private const val saltBytes = 16
    private const val nonceBytes = 12
    private val random = SecureRandom()

    fun seal(json: String, password: String): String {
        require(password.length >= 12) { "Use a backup passphrase of at least 12 characters." }
        val bytes = json.toByteArray(Charsets.UTF_8)
        require(bytes.size <= maxBytes) { "Backup exceeds the 16 MiB encrypted backup limit." }
        val salt = ByteArray(saltBytes).also(random::nextBytes)
        val nonce = ByteArray(nonceBytes).also(random::nextBytes)
        val encrypted = cipher(Cipher.ENCRYPT_MODE, password, salt, nonce).doFinal(bytes)
        return prefix + Base64.getEncoder().encodeToString(salt + nonce + encrypted)
    }

    fun open(file: String, password: String): String {
        val text = file.trimStart('\uFEFF', ' ', '\r', '\n', '\t')
        if (text.startsWith("{")) return text
        require(text.startsWith(prefix)) { "Unsupported backup format." }
        require(password.isNotEmpty()) { "Enter the passphrase used for this backup." }
        val payload = Base64.getDecoder().decode(text.removePrefix(prefix).trim())
        val offset = saltBytes + nonceBytes
        require(payload.size in (offset + 16)..(offset + 16 + maxBytes)) { "Invalid backup size." }
        val cipher = cipher(Cipher.DECRYPT_MODE, password, payload.copyOfRange(0, saltBytes),
            payload.copyOfRange(saltBytes, offset))
        return try {
            String(cipher.doFinal(payload, offset, payload.size - offset), Charsets.UTF_8)
        } catch (_: AEADBadTagException) {
            error("Wrong backup passphrase or damaged file.")
        }
    }

    private fun cipher(mode: Int, password: String, salt: ByteArray, nonce: ByteArray): Cipher {
        val spec = PBEKeySpec(password.toCharArray(), salt, 600_000, 256)
        val bytes = try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
        finally { spec.clearPassword() }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(bytes, "AES"), GCMParameterSpec(128, nonce))
                updateAAD(prefix.toByteArray(Charsets.US_ASCII))
            }
        } finally {
            bytes.fill(0)
        }
    }
}
