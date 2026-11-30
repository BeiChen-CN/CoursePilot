package app.coursepilot.chaoxing

import app.coursepilot.model.OperationError
import app.coursepilot.model.OperationResult
import app.coursepilot.model.SessionInfo
import app.coursepilot.network.AccountCookieJar
import app.coursepilot.network.ChaoxingHttpClientFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.IOException

/**
 * Validates a cookie header exported from the login WebView. The cookie is
 * never logged; only the resulting SessionInfo is returned.
 */
class ChaoxingSessionValidator(
    private val clients: ChaoxingHttpClientFactory = ChaoxingHttpClientFactory(),
) {

    suspend fun validate(cookieHeader: String): OperationResult<SessionInfo> =
        withContext(Dispatchers.IO) {
            val uid = cookieHeader.cookieValue("_uid")
                ?: return@withContext OperationResult.Failure(OperationError.SessionExpired)
            val fid = cookieHeader.cookieValue("fid")
            val jar = AccountCookieJar()
            jar.replace(parseCookies(cookieHeader))

            val request = Request.Builder()
                .url("https://i.chaoxing.com/base")
                .header("User-Agent", ChaoxingHttpClientFactory.DESKTOP_UA)
                .build()

            try {
                clients.create(jar).newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@use OperationResult.Failure(OperationError.Http(response.code))
                    }
                    val html = response.body?.string().orEmpty()
                    if (html.isBlank() || html.contains("passport2.chaoxing.com") && html.contains("登录")) {
                        return@use OperationResult.Failure(OperationError.SessionExpired)
                    }
                    val document = Jsoup.parse(html)
                    val name = document.selectFirst("span.user-name, .user-name, .userName")
                        ?.text()
                        ?.takeIf { it.isNotBlank() }
                        ?: document.title().takeIf { it.isNotBlank() && it != "个人空间" }.orEmpty()
                    OperationResult.Success(
                        SessionInfo(
                            upstreamUid = uid,
                            displayName = name.ifBlank { "已登录账号" },
                            schoolFid = fid,
                            schoolName = null,
                        ),
                    )
                }
            } catch (_: IOException) {
                OperationResult.Failure(OperationError.NoNetwork)
            } catch (_: RuntimeException) {
                OperationResult.Failure(OperationError.Unknown(null))
            }
        }

    /**
     * A WebView login is already a real upstream login. If the lightweight
     * validation call cannot reach the network, keep the cookie and let the
     * normal account refresh validate it later instead of discarding a valid
     * login.
     */
    fun sessionFromCookie(cookieHeader: String): SessionInfo? {
        val uid = cookieHeader.cookieValue("_uid")?.takeIf { it.isNotBlank() } ?: return null
        return SessionInfo(
            upstreamUid = uid,
            displayName = "已登录账号",
            schoolFid = cookieHeader.cookieValue("fid"),
            schoolName = null,
        )
    }

    private fun parseCookies(header: String): List<Cookie> =
        header.split(';').mapNotNull { part ->
            val separator = part.indexOf('=')
            if (separator <= 0) return@mapNotNull null
            val name = part.substring(0, separator).trim()
            val value = part.substring(separator + 1).trim()
            if (name.isEmpty()) return@mapNotNull null
            Cookie.Builder()
                .name(name)
                .value(value)
                .domain("chaoxing.com")
                .path("/")
                .build()
        }

    private fun String.cookieValue(name: String): String? =
        split(';').firstNotNullOfOrNull { part ->
            val separator = part.indexOf('=')
            if (separator <= 0) return@firstNotNullOfOrNull null
            if (part.substring(0, separator).trim() != name) return@firstNotNullOfOrNull null
            part.substring(separator + 1).trim().takeIf { it.isNotEmpty() }
        }
}
