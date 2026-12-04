package dev.ontime.data

import java.util.Base64
import org.junit.Assert.*
import org.junit.Test

class BackupEncryptionTest {
    private val password = "correct backup phrase"
    private val json = """{"profile":"தமிழ்","version":1}"""

    @Test fun portableBackupUsesFreshSaltAndNonce() {
        val first = BackupEncryption.seal(json, password)
        val second = BackupEncryption.seal(json, password)
        assertNotEquals(first, second)
        assertFalse(first.contains("profile"))
        assertEquals(json, BackupEncryption.open(first, password))
        assertEquals(json, BackupEncryption.open(second, password))
    }

    @Test fun rejectsWrongPasswordAndTamperedCiphertext() {
        val encrypted = BackupEncryption.seal(json, password)
        val prefix = encrypted.substringBefore('.') + "."
        val bytes = Base64.getDecoder().decode(encrypted.removePrefix(prefix))
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        val tampered = prefix + Base64.getEncoder().encodeToString(bytes)
        assertThrows(IllegalStateException::class.java) { BackupEncryption.open(encrypted, "incorrect phrase") }
        assertThrows(IllegalStateException::class.java) { BackupEncryption.open(tampered, password) }
    }

    @Test fun readsLegacyJsonWithNoPassword() {
        assertEquals(json, BackupEncryption.open("\uFEFF $json", ""))
    }
}
