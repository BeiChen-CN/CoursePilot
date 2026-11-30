package app.coursepilot.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCryptoTest {
    private val crypto = BackupCrypto(
        argon2Iterations = 2,
        argon2MemoryKiB = 8 * 1024,
        argon2Parallelism = 1,
    )
    private val payload = """{"accounts":[{"name":"甲"}],"schemaVersion":4}""".toByteArray()

    @Test
    fun `password and recovery code both unlock the same payload`() {
        val created = crypto.create("correct horse battery", payload)
        assertTrue(created.recoveryCode.startsWith("CP-"))
        assertArrayEquals(payload, crypto.unlockWithPassword(created.bytes, "correct horse battery"))
        assertArrayEquals(payload, crypto.unlockWithRecovery(created.bytes, created.recoveryCode))
        assertEquals(1, crypto.preview(created.bytes).version)
    }

    @Test
    fun `wrong password fails authentication`() {
        val created = crypto.create("correct horse battery", payload)
        assertThrows(Exception::class.java) {
            crypto.unlockWithPassword(created.bytes, "wrong password value")
        }
    }

    @Test
    fun `wrong recovery code fails`() {
        val created = crypto.create("correct horse battery", payload)
        val wrong = "CP-" + "0".repeat(64).chunked(4).joinToString("-")
        assertThrows(Exception::class.java) {
            crypto.unlockWithRecovery(created.bytes, wrong)
        }
    }

    @Test
    fun `tampered header is rejected by GCM AAD`() {
        val created = crypto.create("correct horse battery", payload)
        val text = created.bytes.decodeToString()
        val tampered = text.replace("\"createdAt\":", "\"createdAt\":1").toByteArray()
        assertThrows(Exception::class.java) {
            crypto.unlockWithPassword(tampered, "correct horse battery")
        }
    }

    @Test
    fun `higher envelope version is rejected before decryption`() {
        val created = crypto.create("correct horse battery", payload)
        val text = created.bytes.decodeToString().replace("\"version\":1", "\"version\":99")
        assertThrows(Exception::class.java) {
            crypto.preview(text.toByteArray())
        }
    }
}
