package app.coursepilot.security

/**
 * Encrypted session persistence. Implementations must never write cookies in
 * plaintext and must scope every entry to a single account.
 */
interface SessionStore {
    suspend fun save(accountId: String, cookies: List<String>)
    suspend fun load(accountId: String): List<String>
    suspend fun delete(accountId: String)
    suspend fun clearAll()
}
