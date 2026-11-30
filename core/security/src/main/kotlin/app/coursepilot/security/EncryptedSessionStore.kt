package app.coursepilot.security

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

private val cookieListSerializer = ListSerializer(String.serializer())

/**
 * One encrypted file per account. Cookie values never touch disk in plaintext.
 */
class EncryptedSessionStore(
    private val directory: File,
    private val cipher: KeystoreCipher,
    private val json: Json = Json,
) : SessionStore {

    override suspend fun save(accountId: String, cookies: List<String>) = withContext(Dispatchers.IO) {
        directory.mkdirs()
        val plain = json.encodeToString(cookieListSerializer, cookies).toByteArray()
        fileFor(accountId).writeBytes(cipher.encrypt(plain))
    }

    override suspend fun load(accountId: String): List<String> = withContext(Dispatchers.IO) {
        val file = fileFor(accountId)
        if (!file.exists()) return@withContext emptyList()
        val plain = cipher.decrypt(file.readBytes()).decodeToString()
        json.decodeFromString(cookieListSerializer, plain)
    }

    override suspend fun delete(accountId: String) = withContext(Dispatchers.IO) {
        fileFor(accountId).delete()
        Unit
    }

    override suspend fun clearAll() = withContext(Dispatchers.IO) {
        directory.listFiles()?.forEach { file -> if (file.isFile) file.delete() }
        Unit
    }

    private fun fileFor(accountId: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(accountId.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(directory, "$digest.sess")
    }
}
