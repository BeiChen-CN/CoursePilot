package app.coursepilot.android.data.attendance

import app.coursepilot.model.AttendanceClaim
import app.coursepilot.model.AttendanceKind
import app.coursepilot.model.AttendancePayload
import app.coursepilot.model.OperationError
import app.coursepilot.model.OperationResult
import app.coursepilot.network.AccountCookieJar
import app.coursepilot.network.ChaoxingCookies
import app.coursepilot.network.ChaoxingHttpClientFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Submission follows the MIT-licensed cxOrz/chaoxing-signin, commit
 * 946df7ce94a749450894dcf243bca4eaec891db0:
 *
 * - `newsign/preSign`
 * - `pptSign/analysis` + `pptSign/analysis2` (sign-code chain)
 * - `pptSign/stuSignajax` with per-type query parameters
 * - `pan-yz.chaoxing.com/api/token/uservalid` + `/upload` for photo
 *
 * The upstream repository exposes no personal status endpoint and no sign-out
 * endpoint; both are surfaced as explicit limitations rather than guessed.
 */
class ChaoxingAttendanceSubmitter(
    private val clients: ChaoxingHttpClientFactory = ChaoxingHttpClientFactory(),
    private val context: android.content.Context? = null,
) : AttendanceSubmitter {

    override suspend fun submit(
        claim: AttendanceClaim,
        account: AttendanceAccount,
        cookieHeader: String,
    ): AttendanceSubmitResult = withContext(Dispatchers.IO) {
        if (claim.kind == AttendanceKind.SignOut) {
            return@withContext AttendanceSubmitResult.Rejected("上游协议未提供签退提交接口，请在官方页面完成签退")
        }
        val jar = AccountCookieJar()
        jar.replace(ChaoxingCookies.parse(cookieHeader))
        val client = clients.create(jar)
        try {
            val reference = "https://mobilelearn.chaoxing.com/pptSign/stuSignajax"
            val activeId = claim.upstreamEventId
                ?: return@withContext AttendanceSubmitResult.Rejected("缺少活动编号，无法提交")
            preSign(client, claim, account, activeId)
            val url = when (claim.kind) {
                AttendanceKind.Code, AttendanceKind.Gesture -> {
                    val signCode = when (val payload = claim.payload) {
                        is AttendancePayload.Code -> payload.code
                        is AttendancePayload.Gesture -> payload.pattern
                        else -> ""
                    }
                    checkSignCode(client, activeId, signCode)
                    delay(200)
                    generalUrl(claim, account, activeId, signCode)
                }
                AttendanceKind.Location -> {
                    analysisChain(client, activeId)
                    locationUrl(claim, account, activeId)
                }
                AttendanceKind.Photo -> {
                    val objectId = uploadPhoto(client, claim, account)
                        ?: return@withContext AttendanceSubmitResult.Rejected("照片上传失败，未提交签到")
                    photoUrl(account, activeId, objectId)
                }
                AttendanceKind.Qr -> qrUrl(claim, account, activeId)
                else -> generalUrl(claim, account, activeId, null)
            }
            val body = get(client, url, reference)
                ?: return@withContext AttendanceSubmitResult.Ambiguous
            classify(body)
        } catch (rejected: SignRejected) {
            AttendanceSubmitResult.Rejected(rejected.message ?: "签到校验失败")
        } catch (_: IOException) {
            // The request may have reached upstream before the connection died.
            AttendanceSubmitResult.Ambiguous
        } catch (_: RuntimeException) {
            AttendanceSubmitResult.Ambiguous
        }
    }

    /**
     * No dedicated personal-status endpoint exists. The MIT/AGPL implementations
     * parse the `primaryAttend.status` (or `signstatus`) value returned by the
     * preSign page and treat {1,2,3,9} as already signed. We only ever upgrade
     * Unknown -> Succeeded when that field is present; otherwise Unknown stays.
     */
    override suspend fun queryStatus(
        query: AttendanceStatusQuery,
        cookieHeader: String,
    ): AttendanceUpstreamStatus = withContext(Dispatchers.IO) {
        val activeId = query.upstreamId ?: return@withContext AttendanceUpstreamStatus.Unknown
        val jar = AccountCookieJar()
        jar.replace(ChaoxingCookies.parse(cookieHeader))
        val client = clients.create(jar)
        val url = base("https://mobilelearn.chaoxing.com/newsign/preSign")
            .addQueryParameter("courseId", query.courseRemoteId)
            .addQueryParameter("classId", query.classId.orEmpty())
            .addQueryParameter("activePrimaryId", activeId)
            .addQueryParameter("general", "1")
            .addQueryParameter("sys", "1")
            .addQueryParameter("ls", "1")
            .addQueryParameter("appType", "15")
            .addQueryParameter("tid", "")
            .addQueryParameter("uid", query.account.upstreamUid)
            .addQueryParameter("ut", "s")
            .build()
        val body = runCatching { get(client, url, "https://mobilelearn.chaoxing.com/") }
            .getOrNull() ?: return@withContext AttendanceUpstreamStatus.Unknown
        val status = primaryAttendStatus(body) ?: return@withContext AttendanceUpstreamStatus.Unknown
        if (status) AttendanceUpstreamStatus.Signed else AttendanceUpstreamStatus.Unknown
    }

    companion object {
        private const val SIGN_URL = "https://mobilelearn.chaoxing.com/pptSign/stuSignajax"
        private val LATITUDE_REGEX = Regex(
            """(?:locationLatitude|locationLat)\s*["']?\s*[:=]\s*["']?(-?\d{1,3}(?:\.\d+)?)""",
            RegexOption.IGNORE_CASE,
        )
        private val LONGITUDE_REGEX = Regex(
            """(?:locationLongitude|locationLng)\s*["']?\s*[:=]\s*["']?(-?\d{1,3}(?:\.\d+)?)""",
            RegexOption.IGNORE_CASE,
        )
        private val LOCATION_TEXT_REGEX = Regex(
            """locationText\s*["']?\s*[:=]\s*["']([^"']{1,300})""",
            RegexOption.IGNORE_CASE,
        )

        /** Parses the teacher location carried by the preSign page. */
        fun parseLocationRequirementHtml(html: String): LocationRequirement? =
            parseLocationRequirement(org.jsoup.Jsoup.parse(html))

        private fun parseLocationRequirement(
            document: org.jsoup.nodes.Document,
        ): LocationRequirement? {
            fun value(vararg selectors: String): String? =
                selectors.firstNotNullOfOrNull { selector ->
                    document.selectFirst(selector)?.let { element ->
                        element.attr("value").ifBlank { element.text() }.trim()
                            .takeIf { it.isNotEmpty() }
                    }
                }
            val latitude = value("#locationLatitude", "input[name=locationLatitude]", "#latitude")
                ?.toDoubleOrNull() ?: return null
            val longitude = value("#locationLongitude", "input[name=locationLongitude]", "#longitude")
                ?.toDoubleOrNull() ?: return null
            if (!latitude.isFinite() || !longitude.isFinite()) return null
            if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
            // Chaoxing uses -1/-1 as a placeholder when the teacher did not set
            // coordinates; submitting it produces a nonsense distance error.
            if (kotlin.math.abs(latitude + 1.0) < 1e-6 &&
                kotlin.math.abs(longitude + 1.0) < 1e-6
            ) {
                return null
            }
            return LocationRequirement(
                latitude = latitude,
                longitude = longitude,
                address = value("#locationText", "input[name=locationText]"),
                rangeMeters = value("#locationRange", "input[name=locationRange]", "#range")
                    ?.toFloatOrNull(),
            )
        }

        /** `primaryAttend.status` (or `signstatus`) in {1,2,3,9} means signed. */
        fun primaryAttendStatus(html: String): Boolean? {
            val match = Regex("primaryAttend[^}]{0,400}?\"?status\"?\\s*[:=]\\s*\"?(\\d+)")
                .find(html)?.groupValues?.get(1)?.toIntOrNull() ?: return null
            return match in setOf(1, 2, 3, 9)
        }
    }

    override suspend fun loadLocationRequirement(
        target: AttendanceTarget,
        cookieHeader: String,
    ): OperationResult<LocationRequirement> = withContext(Dispatchers.IO) {
        val jar = AccountCookieJar()
        jar.replace(ChaoxingCookies.parse(cookieHeader))
        val client = clients.create(jar)
        val infoUrl = base("https://mobilelearn.chaoxing.com/v2/apis/active/getPPTActiveInfo")
            .addQueryParameter("activeId", target.activeId)
            .build()
        val info = runCatching {
            get(
                client,
                infoUrl,
                "https://mobilelearn.chaoxing.com/",
                ajax = true,
            )
        }.getOrNull()
        parseActiveInfoLocation(info)?.let { return@withContext OperationResult.Success(it) }

        // Older activities may only expose the values in the preSign shell.
        val body = runCatching { get(client, preSignUrl(target), "https://mobilelearn.chaoxing.com/") }
            .getOrNull()
            ?: return@withContext OperationResult.Failure(OperationError.NoNetwork)
        val document = org.jsoup.Jsoup.parse(body)
        val requirement = parseLocationRequirement(document) ?: parseLooseLocation(body)
        if (requirement != null) return@withContext OperationResult.Success(requirement)
        val address = extractTeacherAddress(document)
            ?: return@withContext OperationResult.Failure(OperationError.Parse)
        val geocoded = geocode(address)
            ?: return@withContext OperationResult.Failure(OperationError.TeacherLocationUnavailable)
        OperationResult.Success(geocoded.copy(address = address))
    }

    private fun extractTeacherAddress(document: org.jsoup.nodes.Document): String? =
        listOf(
            "#locationText",
            "input[name=locationText]",
            "#locationAddress",
            "input[name=locationAddress]",
        ).firstNotNullOfOrNull { selector ->
            document.selectFirst(selector)?.let { element ->
                element.attr("value").ifBlank { element.text() }.trim().takeIf { it.isNotBlank() }
            }
        }

    private fun geocode(address: String): LocationRequirement? = runCatching {
        val context = context ?: return null
        val geocoder = android.location.Geocoder(context, java.util.Locale.CHINA)
        if (!android.location.Geocoder.isPresent()) return null
        geocoder.getFromLocationName(address, 1)?.firstOrNull()?.let { location ->
            LocationRequirement(
                latitude = location.latitude,
                longitude = location.longitude,
                address = address,
                rangeMeters = null,
            )
        }
    }.getOrNull()

    internal fun parseActiveInfoLocation(body: String?): LocationRequirement? {
        if (body.isNullOrBlank()) return null
        val root = runCatching { org.json.JSONObject(body) }.getOrNull()
        if (root != null) {
            val data = coerceObject(root.opt("data")) ?: root
            val candidates = buildList {
                add(data to false)
                coerceObject(data.opt("location"))?.let { add(it to true) }
                coerceObject(data.opt("active"))?.let { add(it to true) }
                if (data !== root) add(root to false)
            }
            for ((candidate, allowGeneric) in candidates) {
                parseCandidate(candidate, allowGeneric)?.let { return it }
            }
        }
        return parseLooseLocation(body)
    }

    private fun parseCandidate(
        candidate: org.json.JSONObject,
        allowGeneric: Boolean,
    ): LocationRequirement? {
        val latitude = candidate.optString("locationLatitude").toDoubleOrNull()
            ?: candidate.optString("locationLat").toDoubleOrNull()
            ?: candidate.optDouble("locationLatitude").takeIf { !it.isNaN() }
            ?: (if (allowGeneric) candidate.optDouble("latitude").takeIf { !it.isNaN() } else null)
            ?: return null
        val longitude = candidate.optString("locationLongitude").toDoubleOrNull()
            ?: candidate.optString("locationLng").toDoubleOrNull()
            ?: candidate.optDouble("locationLongitude").takeIf { !it.isNaN() }
            ?: (if (allowGeneric) candidate.optDouble("longitude").takeIf { !it.isNaN() } else null)
            ?: return null
        if (!validCoordinate(latitude, longitude)) return null
        return LocationRequirement(
            latitude = latitude,
            longitude = longitude,
            address = candidate.optString("locationText").takeIf { it.isNotBlank() }
                ?: candidate.optString("locationAddress").takeIf { it.isNotBlank() },
            rangeMeters = candidate.optString("locationRange").toFloatOrNull()
                ?: candidate.optDouble("locationRange").takeIf { !it.isNaN() }?.toFloat(),
        )
    }

    /**
     * Some responses wrap the JSON in JavaScript or HTML. These fallbacks only
     * accept explicit location keys, never a generic `latitude` field.
     */
    private fun parseLooseLocation(body: String): LocationRequirement? {
        val latitude = LATITUDE_REGEX.find(body)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
            ?: return null
        val longitude = LONGITUDE_REGEX.find(body)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
            ?: return null
        if (!validCoordinate(latitude, longitude)) return null
        val address = LOCATION_TEXT_REGEX.find(body)?.groupValues?.getOrNull(1)
            ?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
        return LocationRequirement(latitude, longitude, address, null)
    }

    private fun validCoordinate(latitude: Double, longitude: Double): Boolean =
        latitude.isFinite() && longitude.isFinite() &&
            latitude in -90.0..90.0 && longitude in -180.0..180.0 &&
            !(kotlin.math.abs(latitude + 1.0) < 1e-6 &&
                kotlin.math.abs(longitude + 1.0) < 1e-6)

    private fun coerceObject(value: Any?): org.json.JSONObject? = when (value) {
        is org.json.JSONObject -> value
        is String -> runCatching { org.json.JSONObject(value) }.getOrNull()
        else -> null
    }

    private fun preSignUrl(target: AttendanceTarget): HttpUrl =
        base("https://mobilelearn.chaoxing.com/newsign/preSign")
            .addQueryParameter("courseId", target.courseRemoteId)
            .addQueryParameter("classId", target.classId.orEmpty())
            .addQueryParameter("activePrimaryId", target.activeId)
            .addQueryParameter("general", "1")
            .addQueryParameter("sys", "1")
            .addQueryParameter("ls", "1")
            .addQueryParameter("appType", "15")
            .addQueryParameter("tid", "")
            .addQueryParameter("uid", target.account.upstreamUid)
            .addQueryParameter("ut", "s")
            .build()

    private suspend fun preSign(
        client: OkHttpClient,
        claim: AttendanceClaim,
        account: AttendanceAccount,
        activeId: String,
    ) {
        val url = base("https://mobilelearn.chaoxing.com/newsign/preSign")
            .addQueryParameter("courseId", claim.courseRemoteId)
            .addQueryParameter("classId", claim.classId.orEmpty())
            .addQueryParameter("activePrimaryId", activeId)
            .addQueryParameter("general", "1")
            .addQueryParameter("sys", "1")
            .addQueryParameter("ls", "1")
            .addQueryParameter("appType", "15")
            .addQueryParameter("tid", "")
            .addQueryParameter("uid", account.upstreamUid)
            .addQueryParameter("ut", "s")
            .build()
        get(client, url, "https://mobilelearn.chaoxing.com/")
    }

    /**
     * kuizuo/chaoxing-sign (MIT) uses this endpoint before submitting code and
     * gesture paths; both carry the value as `signCode`.
     */
    private suspend fun checkSignCode(client: OkHttpClient, activeId: String, signCode: String) {
        val url = base("https://mobilelearn.chaoxing.com/widget/sign/pcStuSignController/checkSignCode")
            .addQueryParameter("activeId", activeId)
            .addQueryParameter("signCode", signCode)
            .build()
        val body = get(client, url, "https://mobilelearn.chaoxing.com/")
            ?: throw IOException("empty sign code response")
        val parsed = runCatching { JSONObject(body) }.getOrNull()
        val result = parsed?.optInt("result", -1) ?: -1
        if (result != 1) {
            val message = parsed?.optString("errorMsg").orEmpty().ifBlank { "签到码或手势校验失败" }
            throw SignRejected(message)
        }
    }

    /** Location submission needs the analysis/analysis2 warm-up (MIT kuizuo). */
    private suspend fun analysisChain(client: OkHttpClient, activeId: String) {
        val analysisUrl = base("https://mobilelearn.chaoxing.com/pptSign/analysis")
            .addQueryParameter("vs", "1")
            .addQueryParameter("DB_STRATEGY", "RANDOM")
            .addQueryParameter("aid", activeId)
            .build()
        val html = get(client, analysisUrl, "https://mobilelearn.chaoxing.com/") ?: return
        val marker = "code='+"
        val start = html.indexOf(marker)
        if (start < 0) return
        val valueStart = start + marker.length
        val valueEnd = html.indexOf('\'', valueStart)
        if (valueEnd <= valueStart) return
        val code = html.substring(valueStart, valueEnd)
        val analysis2 = base("https://mobilelearn.chaoxing.com/pptSign/analysis2")
            .addQueryParameter("DB_STRATEGY", "RANDOM")
            .addQueryParameter("code", code)
            .build()
        get(client, analysis2, "https://mobilelearn.chaoxing.com/")
        delay(500)
    }

    private fun generalUrl(
        claim: AttendanceClaim,
        account: AttendanceAccount,
        activeId: String,
        signCode: String?,
    ): HttpUrl {
        val builder = base(SIGN_URL)
            .addQueryParameter("activeId", activeId)
            .addQueryParameter("uid", account.upstreamUid)
            .addQueryParameter("clientip", "")
            .addQueryParameter("latitude", "-1")
            .addQueryParameter("longitude", "-1")
            .addQueryParameter("appType", "15")
            .addQueryParameter("fid", account.schoolFid)
            .addQueryParameter("name", account.displayName)
        if (signCode != null) {
            builder.addQueryParameter("signCode", signCode)
        }
        return builder.build()
    }

    private fun locationUrl(claim: AttendanceClaim, account: AttendanceAccount, activeId: String): HttpUrl {
        val payload = claim.payload as? AttendancePayload.Location
            ?: throw IllegalArgumentException("missing location payload")
        return base(SIGN_URL)
            .addQueryParameter("name", account.displayName)
            .addQueryParameter("address", payload.address.orEmpty())
            .addQueryParameter("activeId", activeId)
            .addQueryParameter("uid", account.upstreamUid)
            .addQueryParameter("clientip", "")
            .addQueryParameter("latitude", payload.latitude.toString())
            .addQueryParameter("longitude", payload.longitude.toString())
            .addQueryParameter("fid", account.schoolFid)
            .addQueryParameter("appType", "15")
            .addQueryParameter("ifTiJiao", "1")
            .addQueryParameter("validate", "")
            .build()
    }

    private fun photoUrl(account: AttendanceAccount, activeId: String, objectId: String): HttpUrl =
        base(SIGN_URL)
            .addQueryParameter("activeId", activeId)
            .addQueryParameter("uid", account.upstreamUid)
            .addQueryParameter("clientip", "")
            .addQueryParameter("useragent", "")
            .addQueryParameter("latitude", "-1")
            .addQueryParameter("longitude", "-1")
            .addQueryParameter("appType", "15")
            .addQueryParameter("fid", account.schoolFid)
            .addQueryParameter("objectId", objectId)
            .addQueryParameter("name", account.displayName)
            .build()

    private fun qrUrl(claim: AttendanceClaim, account: AttendanceAccount, activeId: String): HttpUrl {
        val raw = (claim.payload as? AttendancePayload.Qr)?.raw.orEmpty()
        val enc = Regex("[?&]enc=([^&]+)").find(raw)?.groupValues?.get(1) ?: raw
        return base(SIGN_URL)
            .addQueryParameter("enc", enc)
            .addQueryParameter("name", account.displayName)
            .addQueryParameter("activeId", activeId)
            .addQueryParameter("uid", account.upstreamUid)
            .addQueryParameter("clientip", "")
            .addQueryParameter("useragent", "")
            .addQueryParameter("latitude", "-1")
            .addQueryParameter("longitude", "-1")
            .addQueryParameter("fid", account.schoolFid)
            .addQueryParameter("appType", "15")
            .build()
    }

    private fun uploadPhoto(
        client: OkHttpClient,
        claim: AttendanceClaim,
        account: AttendanceAccount,
    ): String? {
        val path = (claim.payload as? AttendancePayload.Photo)?.path ?: return null
        val file = File(path)
        if (!file.isFile) return null
        val tokenUrl = base("https://pan-yz.chaoxing.com/api/token/uservalid").build()
        val tokenBody = get(client, tokenUrl, "https://pan-yz.chaoxing.com/") ?: return null
        val token = runCatching { JSONObject(tokenBody).optString("_token") }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: return null
        val uploadUrl = base("https://pan-yz.chaoxing.com/upload")
            .addQueryParameter("_from", "mobilelearn")
            .addQueryParameter("_token", token)
            .build()
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "file",
                "1.jpg",
                file.asRequestBody("image/jpeg".toMediaType()),
            )
            .addFormDataPart("puid", account.upstreamUid)
            .build()
        val request = Request.Builder().url(uploadUrl).post(body)
            .header("User-Agent", ChaoxingHttpClientFactory.DESKTOP_UA)
            .build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val text = response.body?.string().orEmpty()
            runCatching { JSONObject(text).optString("objectId") }.getOrNull()
                ?.takeIf { it.isNotBlank() }
        }
    }

    private fun classify(raw: String): AttendanceSubmitResult {
        val body = raw.trim()
        if (body.isEmpty()) return AttendanceSubmitResult.Ambiguous
        val lower = body.lowercase()
        return when {
            lower == "success" || body.contains("您已签到过了") -> AttendanceSubmitResult.Signed
            lower == "success2" -> AttendanceSubmitResult.Expired
            lower.contains("fail-need-qrcode") ->
                AttendanceSubmitResult.Rejected("上游要求二维码编码，请扫描活动二维码后重试")
            lower == "fail" -> AttendanceSubmitResult.Rejected("上游返回签到失败")
            lower.contains("passport2.chaoxing.com") ->
                AttendanceSubmitResult.Rejected("登录已失效，需要重新登录")
            lower.contains("请勿频繁操作") ->
                AttendanceSubmitResult.Rejected("请求过于频繁，未提交签到")
            else -> AttendanceSubmitResult.Rejected(body.take(120))
        }
    }

    private fun get(
        client: OkHttpClient,
        url: HttpUrl,
        referer: String?,
        ajax: Boolean = false,
    ): String? {
        val request = Request.Builder().url(url)
            .header("User-Agent", ChaoxingHttpClientFactory.DESKTOP_UA)
            .apply {
                if (referer != null) header("Referer", referer)
                if (ajax) {
                    header("X-Requested-With", "XMLHttpRequest")
                    header("Accept", "application/json, text/plain, */*")
                }
            }
            .build()
        return client.newCall(request).execute().use { response ->
            if (response.code == 429) throw IOException("rate limited")
            if (!response.isSuccessful) throw IOException("http ${response.code}")
            response.body?.string()
        }
    }

    private fun base(url: String): HttpUrl.Builder = url.toHttpUrl().newBuilder()

    private class SignRejected(message: String) : IOException(message)
}
