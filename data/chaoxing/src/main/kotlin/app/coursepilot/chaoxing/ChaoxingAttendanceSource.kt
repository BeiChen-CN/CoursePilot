package app.coursepilot.chaoxing

import app.coursepilot.model.AttendanceFingerprint
import app.coursepilot.model.AttendanceKind
import app.coursepilot.model.OperationError
import app.coursepilot.model.OperationResult
import app.coursepilot.network.AccountCookieJar
import app.coursepilot.network.ChaoxingCookies
import app.coursepilot.network.ChaoxingHttpClientFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/**
 * Attendance discovery, implemented from the MIT-licensed
 * cxOrz/chaoxing-signin (archived). Endpoints/fields follow
 * `apps/server/src/functions/activity.ts` and `configs/api.ts`:
 *
 * - `GET mobilelearn.chaoxing.com/v2/apis/active/student/activelist`
 *   `fid=0&courseId=&classId=&_=`
 *   -> `data.activeList[]` with `id`, `nameOne`, `otherId`, `status`, `startTime`
 * - `GET mobilelearn.chaoxing.com/v2/apis/active/getPPTActiveInfo?activeId=`
 *   -> `data.otherId`, `data.ifphoto`
 *
 * A null `data` or "请勿频繁操作" maps to RateLimited, never to an empty list.
 */
class ChaoxingAttendanceSource(
    private val clients: ChaoxingHttpClientFactory = ChaoxingHttpClientFactory(),
) {

    suspend fun loadActivities(
        cookieHeader: String,
        courseId: String,
        classId: String,
        now: Long = System.currentTimeMillis(),
    ): OperationResult<List<ChaoxingActivity>> = withContext(Dispatchers.IO) {
        val jar = AccountCookieJar()
        jar.replace(ChaoxingCookies.parse(cookieHeader))
        val client = clients.create(jar)
        val url = okhttp3.HttpUrl.Builder()
            .scheme("https")
            .host("mobilelearn.chaoxing.com")
            .addPathSegments("v2/apis/active/student/activelist")
            .addQueryParameter("fid", "0")
            .addQueryParameter("courseId", courseId)
            .addQueryParameter("classId", classId)
            .addQueryParameter("_", now.toString())
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", ChaoxingHttpClientFactory.DESKTOP_UA)
            .header("Referer", "https://mobilelearn.chaoxing.com/")
            .build()
        try {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.code == 429) return@use OperationResult.Failure(OperationError.RateLimited)
                if (!response.isSuccessful) return@use OperationResult.Failure(OperationError.Http(response.code))
                if (ChaoxingCookies.looksLoggedOut(body)) {
                    return@use OperationResult.Failure(OperationError.SessionExpired)
                }
                parseActiveList(body)
            }
        } catch (_: IOException) {
            OperationResult.Failure(OperationError.NoNetwork)
        } catch (_: RuntimeException) {
            OperationResult.Failure(OperationError.Parse)
        }
    }

    suspend fun loadActivityInfo(
        cookieHeader: String,
        activeId: String,
    ): OperationResult<ChaoxingActivityInfo> = withContext(Dispatchers.IO) {
        val jar = AccountCookieJar()
        jar.replace(ChaoxingCookies.parse(cookieHeader))
        val client = clients.create(jar)
        val url = okhttp3.HttpUrl.Builder()
            .scheme("https")
            .host("mobilelearn.chaoxing.com")
            .addPathSegments("v2/apis/active/getPPTActiveInfo")
            .addQueryParameter("activeId", activeId)
            .build()
        try {
            client.newCall(
                Request.Builder().url(url)
                    .header("User-Agent", ChaoxingHttpClientFactory.DESKTOP_UA)
                    .header("Referer", "https://mobilelearn.chaoxing.com/")
                    .build(),
            ).execute().use { response ->
                if (response.code == 429) return@use OperationResult.Failure(OperationError.RateLimited)
                if (!response.isSuccessful) return@use OperationResult.Failure(OperationError.Http(response.code))
                val body = response.body?.string().orEmpty()
                if (ChaoxingCookies.looksLoggedOut(body)) {
                    return@use OperationResult.Failure(OperationError.SessionExpired)
                }
                val data = JSONObject(body).optJSONObject("data")
                    ?: return@use OperationResult.Failure(OperationError.Parse)
                OperationResult.Success(
                    ChaoxingActivityInfo(
                        otherId = data.optInt("otherId", -1),
                        ifPhoto = data.optInt("ifphoto", 0),
                        signInId = data.optString("signInId").takeIf { it.isNotBlank() },
                        signOutId = data.optString("signOutId").takeIf { it.isNotBlank() },
                    ),
                )
            }
        } catch (_: IOException) {
            OperationResult.Failure(OperationError.NoNetwork)
        } catch (_: RuntimeException) {
            OperationResult.Failure(OperationError.Parse)
        }
    }

    companion object {
        fun parseActiveList(body: String, now: Long = System.currentTimeMillis()): OperationResult<List<ChaoxingActivity>> {
            val root = runCatching { JSONObject(body) }.getOrNull()
                ?: return OperationResult.Failure(OperationError.Parse)
            val data = root.opt("data")
            if (data == null || data == JSONObject.NULL) {
                val message = root.optString("errorMsg")
                return if (message.contains("频繁")) {
                    OperationResult.Failure(OperationError.RateLimited)
                } else {
                    OperationResult.Failure(OperationError.Parse)
                }
            }
            val list = (data as? JSONObject)?.optJSONArray("activeList")
                ?: return OperationResult.Failure(OperationError.Parse)
            val result = mutableListOf<ChaoxingActivity>()
            for (index in 0 until list.length()) {
                val item = list.optJSONObject(index) ?: continue
                if (item.optInt("status", 0) != 1) continue
                val otherId = item.optInt("otherId", -1)
                if (otherId !in 0..5) continue
                val startTime = item.optLong("startTime", 0L)
                if (startTime <= 0L || now - startTime > ACTIVE_WINDOW_MS) continue
                val id = item.optString("id").takeIf { it.isNotBlank() } ?: continue
                result += ChaoxingActivity(
                    activeId = id,
                    title = item.optString("nameOne").takeIf { it.isNotBlank() } ?: "课堂签到",
                    otherId = otherId,
                    ifPhoto = item.optInt("ifphoto", 0),
                    startTime = startTime,
                    expiresAt = startTime + ACTIVE_WINDOW_MS,
                )
            }
            return OperationResult.Success(result)
        }

        fun kindOf(otherId: Int, ifPhoto: Int): AttendanceKind? = when (otherId) {
            0 -> if (ifPhoto == 1) AttendanceKind.Photo else AttendanceKind.Normal
            2 -> AttendanceKind.Qr
            3 -> AttendanceKind.Gesture
            4 -> AttendanceKind.Location
            5 -> AttendanceKind.Code
            else -> null
        }

        const val ACTIVE_WINDOW_MS = 2L * 60L * 60L * 1000L
    }
}

data class ChaoxingActivity(
    val activeId: String,
    val title: String,
    val otherId: Int,
    val ifPhoto: Int,
    val startTime: Long,
    val expiresAt: Long,
)

data class ChaoxingActivityInfo(
    val otherId: Int,
    val ifPhoto: Int,
    val signInId: String? = null,
    val signOutId: String? = null,
) {
    /** A sign-out activity carries the original sign-in activity id. */
    val isSignOut: Boolean
        get() = signInId != null && signInId !in setOf("0", "4999", "null")
}
