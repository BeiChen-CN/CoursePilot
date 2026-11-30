package app.coursepilot.network

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Per-account cookie jar. OkHttp calls this on its own IO threads, so all
 * persistence is delegated to [onChange] as a fire-and-forget snapshot.
 */
class AccountCookieJar(
    private val onChange: (List<Cookie>) -> Unit = {},
) : CookieJar {

    private val cookies = CopyOnWriteArrayList<Cookie>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val now = System.currentTimeMillis()
        val incomingKeys = cookies.map { it.identityKey() }.toSet()
        this.cookies.removeAll { it.identityKey() in incomingKeys }
        this.cookies.addAll(cookies.filter { it.expiresAt > now })
        prune()
        onChange(snapshot())
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        prune()
        return cookies.filter { it.matches(url) }
    }

    fun snapshot(): List<Cookie> = cookies.toList()

    fun replace(newCookies: List<Cookie>) {
        cookies.clear()
        cookies.addAll(newCookies.filter { it.expiresAt > System.currentTimeMillis() })
        onChange(snapshot())
    }

    fun clear() {
        cookies.clear()
        onChange(emptyList())
    }

    private fun prune() {
        val now = System.currentTimeMillis()
        cookies.removeAll { it.expiresAt <= now }
    }

    private fun Cookie.identityKey(): String = "$domain|$path|$name"
}
