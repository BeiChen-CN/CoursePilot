package app.coursepilot.security

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

@Serializable
data class BackupEnvelopeV1(
    val format: String = FORMAT,
    val version: Int = 1,
    val createdAt: Long,
    val argon2Iterations: Int,
    val argon2MemoryKiB: Int,
    val argon2Parallelism: Int,
    val passwordSalt: String,
    val passwordNonce: String,
    val passwordWrappedKey: String,
    val recoverySalt: String,
    val recoveryNonce: String,
    val recoveryWrappedKey: String,
    val payloadNonce: String,
    val payloadCiphertext: String,
) {
    companion object {
        const val FORMAT = "CoursePilotBackup"
        const val CURRENT_VERSION = 1
    }
}

data class BackupPreview(
    val version: Int,
    val createdAt: Long,
)

data class BackupCreation(
    val bytes: ByteArray,
    val recoveryCode: String,
)

/**
 * Versioned encrypted backup envelope:
 * random 256-bit master key, wrapped by Argon2id(password) and a 256-bit
 * recovery code; payload encrypted with AES-256-GCM and the envelope header as
 * authenticated data.
 */
class BackupCrypto(
    private val argon2Iterations: Int = 3,
    private val argon2MemoryKiB: Int = 64 * 1024,
    private val argon2Parallelism: Int = 2,
    private val random: SecureRandom = SecureRandom(),
) {
    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = false
    }

    fun create(password: String, payload: ByteArray): BackupCreation {
        require(password.length >= 12) { "密码至少需要 12 个字符" }
        val masterKey = ByteArray(32).also(random::nextBytes)
        val passwordSalt = ByteArray(16).also(random::nextBytes)
        val passwordNonce = ByteArray(12).also(random::nextBytes)
        val passwordKey = argon2(password, passwordSalt, argon2Iterations, argon2MemoryKiB, argon2Parallelism)
        val passwordWrapped = aesGcmEncrypt(passwordKey, passwordNonce, masterKey, headerAad(
            createdAt = System.currentTimeMillis(),
            passwordSalt = passwordSalt,
            recoverySalt = ByteArray(0),
            iterations = argon2Iterations,
            memoryKiB = argon2MemoryKiB,
            parallelism = argon2Parallelism,
        ))

        val recoveryCodeBytes = ByteArray(32).also(random::nextBytes)
        val recoveryCode = encodeRecovery(recoveryCodeBytes)
        val recoverySalt = ByteArray(16).also(random::nextBytes)
        val recoveryNonce = ByteArray(12).also(random::nextBytes)
        val recoveryKey = recoveryKey(recoveryCodeBytes, recoverySalt)
        val createdAt = System.currentTimeMillis()
        val aad = headerAad(
            createdAt = createdAt,
            passwordSalt = passwordSalt,
            recoverySalt = recoverySalt,
            iterations = argon2Iterations,
            memoryKiB = argon2MemoryKiB,
            parallelism = argon2Parallelism,
        )
        val recoveryWrapped = aesGcmEncrypt(recoveryKey, recoveryNonce, masterKey, aad)
        val payloadNonce = ByteArray(12).also(random::nextBytes)
        val payloadCiphertext = aesGcmEncrypt(masterKey, payloadNonce, payload, aad)

        val envelope = BackupEnvelopeV1(
            createdAt = createdAt,
            argon2Iterations = argon2Iterations,
            argon2MemoryKiB = argon2MemoryKiB,
            argon2Parallelism = argon2Parallelism,
            passwordSalt = b64(passwordSalt),
            passwordNonce = b64(passwordNonce),
            passwordWrappedKey = b64(passwordWrapped),
            recoverySalt = b64(recoverySalt),
            recoveryNonce = b64(recoveryNonce),
            recoveryWrappedKey = b64(recoveryWrapped),
            payloadNonce = b64(payloadNonce),
            payloadCiphertext = b64(payloadCiphertext),
        )
        // Password wrap used a placeholder recovery salt; rebuild it with the final AAD.
        val finalPasswordWrapped = aesGcmEncrypt(passwordKey, passwordNonce, masterKey, aad)
        val finalEnvelope = envelope.copy(passwordWrappedKey = b64(finalPasswordWrapped))
        return BackupCreation(
            bytes = json.encodeToString(BackupEnvelopeV1.serializer(), finalEnvelope).toByteArray(),
            recoveryCode = recoveryCode,
        )
    }

    fun preview(bytes: ByteArray): BackupPreview {
        val envelope = decode(bytes)
        require(envelope.format == BackupEnvelopeV1.FORMAT) { "不是 CoursePilot 备份文件" }
        require(envelope.version <= BackupEnvelopeV1.CURRENT_VERSION) {
            "备份版本 ${envelope.version} 高于当前应用支持的版本"
        }
        return BackupPreview(envelope.version, envelope.createdAt)
    }

    fun unlockWithPassword(bytes: ByteArray, password: String): ByteArray {
        val envelope = decode(bytes)
        require(envelope.version <= BackupEnvelopeV1.CURRENT_VERSION) {
            "备份版本高于当前应用支持的版本"
        }
        val salt = unb64(envelope.passwordSalt)
        val key = argon2(
            password,
            salt,
            envelope.argon2Iterations,
            envelope.argon2MemoryKiB,
            envelope.argon2Parallelism,
        )
        val aad = envelopeAad(envelope)
        val master = aesGcmDecrypt(key, unb64(envelope.passwordNonce), unb64(envelope.passwordWrappedKey), aad)
        return aesGcmDecrypt(master, unb64(envelope.payloadNonce), unb64(envelope.payloadCiphertext), aad)
    }

    fun unlockWithRecovery(bytes: ByteArray, recoveryCode: String): ByteArray {
        val envelope = decode(bytes)
        require(envelope.version <= BackupEnvelopeV1.CURRENT_VERSION) {
            "备份版本高于当前应用支持的版本"
        }
        val code = decodeRecovery(recoveryCode)
        val key = recoveryKey(code, unb64(envelope.recoverySalt))
        val aad = envelopeAad(envelope)
        val master = aesGcmDecrypt(key, unb64(envelope.recoveryNonce), unb64(envelope.recoveryWrappedKey), aad)
        return aesGcmDecrypt(master, unb64(envelope.payloadNonce), unb64(envelope.payloadCiphertext), aad)
    }

    private fun decode(bytes: ByteArray): BackupEnvelopeV1 =
        json.decodeFromString(BackupEnvelopeV1.serializer(), bytes.decodeToString())

    private fun envelopeAad(envelope: BackupEnvelopeV1): ByteArray = headerAad(
        createdAt = envelope.createdAt,
        passwordSalt = unb64(envelope.passwordSalt),
        recoverySalt = unb64(envelope.recoverySalt),
        iterations = envelope.argon2Iterations,
        memoryKiB = envelope.argon2MemoryKiB,
        parallelism = envelope.argon2Parallelism,
    )

    private fun headerAad(
        createdAt: Long,
        passwordSalt: ByteArray,
        recoverySalt: ByteArray,
        iterations: Int,
        memoryKiB: Int,
        parallelism: Int,
    ): ByteArray = buildString {
        append(BackupEnvelopeV1.FORMAT).append('|')
        append(1).append('|')
        append(createdAt).append('|')
        append(iterations).append('|')
        append(memoryKiB).append('|')
        append(parallelism).append('|')
        append(b64(passwordSalt)).append('|')
        append(b64(recoverySalt))
    }.toByteArray()

    private fun argon2(
        password: String,
        salt: ByteArray,
        iterations: Int,
        memoryKiB: Int,
        parallelism: Int,
    ): ByteArray {
        val params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withSalt(salt)
            .withIterations(iterations)
            .withMemoryAsKB(memoryKiB)
            .withParallelism(parallelism)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .build()
        val generator = Argon2BytesGenerator().apply { init(params) }
        return ByteArray(32).also { generator.generateBytes(password.toCharArray(), it, 0, it.size) }
    }

    private fun recoveryKey(code: ByteArray, salt: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(code, "HmacSHA256"))
        mac.update(salt)
        mac.update("coursepilot-recovery-v1".toByteArray())
        return mac.doFinal()
    }

    private fun aesGcmEncrypt(key: ByteArray, nonce: ByteArray, plain: ByteArray, aad: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(aad)
        return cipher.doFinal(plain)
    }

    private fun aesGcmDecrypt(key: ByteArray, nonce: ByteArray, ciphertext: ByteArray, aad: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(aad)
        return cipher.doFinal(ciphertext)
    }

    private fun encodeRecovery(bytes: ByteArray): String {
        val hex = bytes.joinToString("") { "%02x".format(it) }.uppercase()
        return "CP-" + hex.chunked(4).joinToString("-")
    }

    private fun decodeRecovery(value: String): ByteArray {
        val normalized = value.uppercase().removePrefix("CP-").replace("-", "").replace(" ", "")
        require(normalized.length == 64 && normalized.all { it in '0'..'9' || it in 'A'..'F' }) {
            "恢复码格式无效"
        }
        return ByteArray(32) { index ->
            normalized.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }

    private fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
    private fun unb64(value: String): ByteArray = Base64.getDecoder().decode(value)
}
