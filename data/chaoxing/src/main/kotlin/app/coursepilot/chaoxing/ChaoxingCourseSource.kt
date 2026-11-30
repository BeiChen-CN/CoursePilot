package app.coursepilot.chaoxing

import app.coursepilot.model.Course
import app.coursepilot.model.OperationError
import app.coursepilot.model.OperationResult
import app.coursepilot.network.AccountCookieJar
import app.coursepilot.network.ChaoxingHttpClientFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.Jsoup
import java.io.IOException

/**
 * Read-only course discovery. Selectors are intentionally defensive: upstream
 * HTML changes must surface as Parse failures instead of empty course lists.
 */
class ChaoxingCourseSource(
    private val clients: ChaoxingHttpClientFactory = ChaoxingHttpClientFactory(),
) {

    suspend fun loadCourses(cookieHeader: String): OperationResult<List<Course>> =
        withContext(Dispatchers.IO) {
            val jar = AccountCookieJar()
            jar.replace(parseCookies(cookieHeader))
            val form = FORM_BODY.toRequestBody(FORM_TYPE)
            val request = Request.Builder()
                .url(COURSE_LIST_URL)
                .post(form)
                .header("User-Agent", ChaoxingHttpClientFactory.DESKTOP_UA)
                .header("Referer", "https://i.chaoxing.com/")
                .header("Accept", "text/html, */*; q=0.01")
                .build()

            try {
                clients.create(jar).newCall(request).execute().use { response ->
                    if (response.code == 302) {
                        return@use OperationResult.Failure(OperationError.SessionExpired)
                    }
                    if (!response.isSuccessful) {
                        return@use OperationResult.Failure(OperationError.Http(response.code))
                    }
                    val body = response.body?.string().orEmpty()
                    if (body.isBlank()) return@use OperationResult.Failure(OperationError.Parse)
                    parseCourses(body)
                }
            } catch (_: IOException) {
                OperationResult.Failure(OperationError.NoNetwork)
            }
        }

    companion object {
        /**
         * An account without courses is a successful empty result, not a parse
         * failure; anything else without recognizable rows is a parse failure.
         */
        fun parseCourses(body: String): OperationResult<List<Course>> {
            val ids = COURSE_PATTERN.findAll(body)
                .map { it.groupValues[1] to it.groupValues[2] }
                .distinctBy { it.first }
                .toList()
            if (ids.isEmpty()) {
                val compact = body.replace(Regex("\\s+"), "")
                val empty = compact.contains("\"channelList\":[]") ||
                    compact.contains("channelList:[]") ||
                    body.contains("暂无课程")
                return if (empty) OperationResult.Success(emptyList())
                else OperationResult.Failure(OperationError.Parse)
            }
            return OperationResult.Success(
                ids.map { (courseId, classId) ->
                    Course(
                        remoteId = courseId,
                        name = extractName(body, courseId) ?: "课程 $courseId",
                        teacher = null,
                        progressPercent = null,
                        classId = classId,
                        cpi = extractCpi(body, courseId),
                    )
                },
            )
        }

        private fun extractName(body: String, courseId: String): String? {
            val index = body.indexOf("course_$courseId")
            if (index < 0) return null
            val window = body.substring(maxOf(0, index - 600), minOf(body.length, index + 600))
            return NAME_PATTERN.find(window)?.groupValues?.get(1)
        }

        private fun extractCpi(body: String, courseId: String): String? {
            val index = body.indexOf("course_$courseId")
            if (index < 0) return null
            val window = body.substring(maxOf(0, index - 900), minOf(body.length, index + 900))
            return CPI_PATTERN.find(window)?.groupValues?.get(1)
        }

        private const val COURSE_LIST_URL = "https://mooc1-1.chaoxing.com/visit/courselistdata"
        private const val FORM_BODY = "courseType=1&courseFolderId=0&courseFolderSize=0"
        private val FORM_TYPE = "application/x-www-form-urlencoded".toMediaType()
        private val COURSE_PATTERN = Regex("course_(\\d+)_(\\d+)")
        private val NAME_PATTERN = Regex("title=\"([^\"]{2,40})\"")
        private val CPI_PATTERN = Regex("cpi=([A-Za-z0-9]+)")
    }

    private fun parseCookies(header: String): List<Cookie> =
        header.split(';').mapNotNull { part ->
            val separator = part.indexOf('=')
            if (separator <= 0) return@mapNotNull null
            val name = part.substring(0, separator).trim()
            val value = part.substring(separator + 1).trim()
            if (name.isEmpty()) return@mapNotNull null
            Cookie.Builder().name(name).value(value).domain("chaoxing.com").path("/").build()
        }
}
