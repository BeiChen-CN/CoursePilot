package app.coursepilot.network

import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountCookieJarTest {

    private val url = "https://mooc1.chaoxing.com/visit".toHttpUrl()

    private fun cookie(name: String, value: String, expiresAt: Long = Long.MAX_VALUE): Cookie =
        Cookie.Builder()
            .name(name)
            .value(value)
            .domain("chaoxing.com")
            .path("/")
            .expiresAt(expiresAt)
            .build()

    @Test
    fun accountsKeepSeparateCookies() {
        val first = AccountCookieJar()
        val second = AccountCookieJar()

        first.saveFromResponse(url, listOf(cookie("_uid", "111")))
        second.saveFromResponse(url, listOf(cookie("_uid", "222")))

        assertEquals("111", first.loadForRequest(url).single { it.name == "_uid" }.value)
        assertEquals("222", second.loadForRequest(url).single { it.name == "_uid" }.value)
    }

    @Test
    fun expiredCookiesAreNotReturned() {
        val jar = AccountCookieJar()
        jar.saveFromResponse(url, listOf(cookie("_d", "old", expiresAt = System.currentTimeMillis() - 1000)))

        assertTrue(jar.loadForRequest(url).isEmpty())
    }

    @Test
    fun savingSameCookieReplacesValue() {
        val jar = AccountCookieJar()
        jar.saveFromResponse(url, listOf(cookie("_uid", "old")))
        jar.saveFromResponse(url, listOf(cookie("_uid", "new")))

        val cookies = jar.loadForRequest(url).filter { it.name == "_uid" }
        assertEquals(1, cookies.size)
        assertEquals("new", cookies.single().value)
    }

    @Test
    fun clearRemovesEverything() {
        val jar = AccountCookieJar()
        jar.saveFromResponse(url, listOf(cookie("_uid", "1")))
        jar.clear()

        assertTrue(jar.loadForRequest(url).isEmpty())
    }
}
