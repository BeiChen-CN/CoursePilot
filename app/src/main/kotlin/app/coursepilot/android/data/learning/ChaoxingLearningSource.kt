package app.coursepilot.android.data.learning

import app.coursepilot.model.LearningTask
import app.coursepilot.model.LearningTaskType
import app.coursepilot.model.OperationError
import app.coursepilot.model.OperationResult
import app.coursepilot.network.AccountCookieJar
import app.coursepilot.network.ChaoxingCookies
import app.coursepilot.network.ChaoxingHttpClientFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.IOException
import java.security.MessageDigest

/**
 * Learning protocol facts sourced from GPL-3.0 projects (reference only, no
 * code copied): `mooc-ans/knowledge/cards` -> mArg attachments,
 * `ananas/status` -> dtoken, `mooc-ans/multimedia/log/a/{cpi}/{dtoken}`,
 * `ananas/job/readv2` for reading.
 */
class ChaoxingLearningSource(
    private val clients: ChaoxingHttpClientFactory = ChaoxingHttpClientFactory(),
) : LearningSource {

    override suspend fun loadPoints(
        account: LearningAccount,
        cookieHeader: String,
        courseId: String,
        classId: String,
        cpi: String?,
    ): OperationResult<List<LearningPoint>> = withContext(Dispatchers.IO) {
        val client = client(cookieHeader)
        val pageUrl = "https://mooc2-ans.chaoxing.com/mooc2-ans/mycourse/studentcourse"
            .toHttpUrl().newBuilder()
            .addQueryParameter("courseid", courseId)
            .addQueryParameter("clazzid", classId)
            .apply { if (!cpi.isNullOrBlank()) addQueryParameter("cpi", cpi) }
            .addQueryParameter("ut", "s")
            .build()
        val page = runCatching { get(client, pageUrl, "https://mooc2-ans.chaoxing.com/") }
            .getOrNull() ?: return@withContext OperationResult.Failure(OperationError.NoNetwork)
        if (ChaoxingCookies.looksLoggedOut(page.body)) {
            return@withContext OperationResult.Failure(OperationError.SessionExpired)
        }
        if (page.code !in 200..299) {
            return@withContext OperationResult.Failure(OperationError.Http(page.code))
        }
        val document = Jsoup.parse(page.body)
        var chapters = parseChapters(document, page.body)
        if (chapters.isEmpty()) {
            val frame = document.selectFirst(
                "iframe#frame_content-zj, iframe#frame_content, iframe[src*=studentcourse], iframe[src*=chapter]",
            )
            val frameSrc = frame?.attr("src").orEmpty()
            if (frameSrc.isNotBlank()) {
                val frameUrl = runCatching {
                    if (frameSrc.startsWith("http")) frameSrc.toHttpUrl()
                    else pageUrl.resolve(frameSrc) ?: return@runCatching null
                }.getOrNull()
                if (frameUrl != null) {
                    val framePage = runCatching {
                        get(client, frameUrl, pageUrl.toString())
                    }.getOrNull()
                    if (framePage != null && ChaoxingCookies.looksLoggedOut(framePage.body)) {
                        return@withContext OperationResult.Failure(OperationError.SessionExpired)
                    }
                    if (framePage != null) {
                        chapters = parseChapters(Jsoup.parse(framePage.body), framePage.body)
                    }
                }
            }
        }
        if (chapters.isEmpty()) {
            return@withContext OperationResult.Failure(OperationError.Parse)
        }
        val points = linkedMapOf<String, LearningPoint>()
        for (chapter in chapters.take(MAX_CHAPTERS)) {
            val chapterId = chapter.id
            val chapterTitle = chapter.title
            for (num in 0..MAX_CARD_TABS) {
                val cardsUrl = "https://mooc1.chaoxing.com/mooc-ans/knowledge/cards"
                    .toHttpUrl().newBuilder()
                    .addQueryParameter("clazzid", classId)
                    .addQueryParameter("courseid", courseId)
                    .addQueryParameter("knowledgeid", chapterId)
                    .addQueryParameter("ut", "s")
                    .apply { if (!cpi.isNullOrBlank()) addQueryParameter("cpi", cpi) }
                    .addQueryParameter("v", "2025-0424-1038-3")
                    .addQueryParameter("mooc2", "1")
                    .addQueryParameter("num", num.toString())
                    .build()
                val cards = runCatching { get(client, cardsUrl, pageUrl.toString()) }
                    .getOrNull() ?: continue
                if (ChaoxingCookies.looksLoggedOut(cards.body)) {
                    return@withContext OperationResult.Failure(OperationError.SessionExpired)
                }
                val parsed = parseCards(cards.body, chapterId, chapterTitle) ?: continue
                parsed.forEach { point ->
                    val tagged = point.copy(courseRemoteId = courseId)
                    points.putIfAbsent("${tagged.type}:${tagged.remoteId}", tagged)
                }
            }
        }
        if (points.isEmpty()) OperationResult.Failure(OperationError.Parse)
        else OperationResult.Success(points.values.toList())
    }

    override suspend fun heartbeat(
        task: LearningTask,
        account: LearningAccount,
        cookieHeader: String,
        positionSeconds: Int,
    ): OperationResult<HeartbeatResult> = withContext(Dispatchers.IO) {
        val objectId = task.objectId ?: return@withContext OperationResult.Failure(OperationError.Parse)
        val jobId = task.jobId ?: return@withContext OperationResult.Failure(OperationError.Parse)
        val cpi = task.cpi ?: return@withContext OperationResult.Failure(OperationError.Parse)
        val clazzId = task.clazzId ?: return@withContext OperationResult.Failure(OperationError.Parse)
        val client = client(cookieHeader)
        val statusUrl = "https://mooc1.chaoxing.com/ananas/status/$objectId"
            .toHttpUrl().newBuilder()
            .addQueryParameter("k", account.schoolFid)
            .addQueryParameter("flag", "normal")
            .build()
        val status = runCatching { get(client, statusUrl, "https://mooc1.chaoxing.com/") }
            .getOrNull() ?: return@withContext OperationResult.Failure(OperationError.NoNetwork)
        if (status.code == 403) return@withContext OperationResult.Success(HeartbeatResult.SessionExpired)
        if (status.code !in 200..299) {
            return@withContext OperationResult.Failure(OperationError.Http(status.code))
        }
        val statusJson = runCatching { JSONObject(status.body) }.getOrNull()
            ?: return@withContext OperationResult.Failure(OperationError.Parse)
        val dtoken = statusJson.optString("dtoken")
            .takeIf { it.isNotBlank() }
            ?: return@withContext OperationResult.Failure(OperationError.Parse)
        val duration = task.durationSeconds
            ?: statusJson.optInt("duration", 0).takeIf { it > 0 }
            ?: return@withContext OperationResult.Failure(OperationError.Parse)
        val playingTime = positionSeconds.coerceIn(0, duration)
        val enc = heartbeatEnc(
            clazzId = clazzId,
            userId = account.upstreamUid,
            jobId = jobId,
            objectId = objectId,
            playingTimeSeconds = playingTime,
            durationSeconds = duration,
        )
        val url = "https://mooc1.chaoxing.com/mooc-ans/multimedia/log/a/$cpi/$dtoken"
            .toHttpUrl().newBuilder()
            .addQueryParameter("clazzId", clazzId)
            .addQueryParameter("playingTime", playingTime.toString())
            .addQueryParameter("duration", duration.toString())
            .addQueryParameter("clipTime", "0_$duration")
            .addQueryParameter("objectId", objectId)
            .addQueryParameter("otherInfo", task.otherInfo)
            .addQueryParameter("courseId", task.courseRemoteId)
            .addQueryParameter("jobid", jobId)
            .addQueryParameter("userid", account.upstreamUid)
            .addQueryParameter("isdrag", "3")
            .addQueryParameter("view", "pc")
            .addQueryParameter("enc", enc)
            .addQueryParameter("dtype", if (task.type == LearningTaskType.Audio) "Audio" else "Video")
            .addQueryParameter("rt", (task.rt ?: 0.9f).toString())
            .addQueryParameter("_t", System.currentTimeMillis().toString())
            .apply {
                task.attDuration?.let { addQueryParameter("attDuration", it.toString()) }
                task.attDurationEnc?.let { addQueryParameter("attDurationEnc", it) }
                task.videoFaceEnc?.let { addQueryParameter("videoFaceCaptureEnc", it) }
            }
            .build()
        val response = runCatching { get(client, url, "https://mooc1.chaoxing.com/") }
            .getOrNull() ?: return@withContext OperationResult.Failure(OperationError.NoNetwork)
        when {
            response.code == 403 -> OperationResult.Success(HeartbeatResult.SessionExpired)
            response.code !in 200..299 -> OperationResult.Failure(OperationError.Http(response.code))
            response.body.contains("验证码") || response.body.contains("validate") ->
                OperationResult.Success(HeartbeatResult.Blocked("上游要求验证码，学习已暂停"))
            else -> {
                val json = runCatching { JSONObject(response.body) }.getOrNull()
                    ?: return@withContext OperationResult.Failure(OperationError.Parse)
                json.optString("error").takeIf { it.isNotBlank() }?.let {
                    return@withContext OperationResult.Success(HeartbeatResult.Rejected(it))
                }
                if (json.optBoolean("isPassed", false)) {
                    OperationResult.Success(HeartbeatResult.Completed)
                } else {
                    OperationResult.Success(HeartbeatResult.Progressed)
                }
            }
        }
    }

    override suspend fun completeReading(
        task: LearningTask,
        account: LearningAccount,
        cookieHeader: String,
    ): OperationResult<ReadingResult> = withContext(Dispatchers.IO) {
        val jobId = task.jobId ?: return@withContext OperationResult.Failure(OperationError.Parse)
        val knowledgeId = task.chapterId
            ?: return@withContext OperationResult.Failure(OperationError.Parse)
        val client = client(cookieHeader)
        val url = "https://mooc1.chaoxing.com/ananas/job/readv2"
            .toHttpUrl().newBuilder()
            .addQueryParameter("jobid", jobId)
            .addQueryParameter("knowledgeid", knowledgeId)
            .apply { task.jtoken?.takeIf { it.isNotBlank() }?.let { addQueryParameter("jtoken", it) } }
            .addQueryParameter("courseid", task.courseRemoteId)
            .addQueryParameter("clazzid", task.clazzId.orEmpty())
            .build()
        val response = runCatching { get(client, url, "https://mooc1.chaoxing.com/") }
            .getOrNull() ?: return@withContext OperationResult.Failure(OperationError.NoNetwork)
        when {
            response.code == 403 -> OperationResult.Success(ReadingResult.SessionExpired)
            response.code !in 200..299 -> OperationResult.Failure(OperationError.Http(response.code))
            response.body.contains("验证码") || response.body.contains("validate") ->
                OperationResult.Success(ReadingResult.Blocked("上游要求验证码，阅读已暂停"))
            else -> {
                val json = runCatching { JSONObject(response.body) }.getOrNull()
                val message = json?.optString("msg").orEmpty()
                if (json == null) {
                    OperationResult.Success(ReadingResult.Rejected(response.body.take(120)))
                } else if (message.contains("失败") || json.has("error")) {
                    OperationResult.Success(ReadingResult.Rejected(message.ifBlank { "阅读接口返回失败" }))
                } else {
                    OperationResult.Success(ReadingResult.Completed)
                }
            }
        }
    }

    override suspend fun completeDocument(
        task: LearningTask,
        account: LearningAccount,
        cookieHeader: String,
    ): OperationResult<ReadingResult> = withContext(Dispatchers.IO) {
        val jobId = task.jobId ?: return@withContext OperationResult.Failure(OperationError.Parse)
        val knowledgeId = task.chapterId
            ?: return@withContext OperationResult.Failure(OperationError.Parse)
        val client = client(cookieHeader)
        val url = "https://mooc1.chaoxing.com/ananas/job/document"
            .toHttpUrl().newBuilder()
            .addQueryParameter("jobid", jobId)
            .addQueryParameter("knowledgeid", knowledgeId)
            .addQueryParameter("courseid", task.courseRemoteId)
            .addQueryParameter("clazzid", task.clazzId.orEmpty())
            .apply { task.jtoken?.takeIf { it.isNotBlank() }?.let { addQueryParameter("jtoken", it) } }
            .addQueryParameter("_dc", System.currentTimeMillis().toString())
            .build()
        val response = runCatching { get(client, url, "https://mooc1.chaoxing.com/") }
            .getOrNull() ?: return@withContext OperationResult.Failure(OperationError.NoNetwork)
        when {
            response.code == 403 -> OperationResult.Success(ReadingResult.SessionExpired)
            response.code !in 200..299 -> OperationResult.Failure(OperationError.Http(response.code))
            response.body.contains("验证码") || response.body.contains("validate") ->
                OperationResult.Success(ReadingResult.Blocked("上游要求验证码，文档任务已暂停"))
            else -> OperationResult.Success(ReadingResult.Completed)
        }
    }

    private fun parseChapters(document: org.jsoup.nodes.Document, body: String): List<ChapterRef> {
        val result = linkedMapOf<String, ChapterRef>()
        fun add(id: String?, title: String?) {
            val clean = id?.trim()?.takeIf { it.matches(CHAPTER_ID_NUM) } ?: return
            result.putIfAbsent(clean, ChapterRef(clean, title?.trim()?.takeIf { it.isNotBlank() }))
        }
        document.select("div.chapter_unit li").forEach { item ->
            val div = item.selectFirst("div[id^=cur]") ?: item.selectFirst("div[id]")
            val id = div?.id()?.let { CHAPTER_ID.find(it)?.groupValues?.getOrNull(1) }
            add(id, item.selectFirst("a.clicktitle")?.text())
        }
        document.select("div[id^=cur]").forEach { div ->
            add(CHAPTER_ID.find(div.id())?.groupValues?.getOrNull(1), div.selectFirst("a.clicktitle")?.text())
        }
        CHAPTER_HTML.findAll(body).forEach { match ->
            add(match.groupValues.getOrNull(1), null)
        }
        return result.values.toList()
    }

    private data class ChapterRef(val id: String, val title: String?)

    private fun parseCards(body: String, chapterId: String, chapterTitle: String?): List<LearningPoint>? {
        val match = MARG.find(body) ?: MARG.find(body.replace(" ", "")) ?: return null
        val root = runCatching { JSONObject(match.groupValues[1]) }.getOrNull() ?: return null
        val defaults = root.optJSONObject("defaults")
        val knowledgeId = defaults?.optString("knowledgeid").orEmpty().ifBlank { chapterId }
        val attachments = root.optJSONArray("attachments") ?: return null
        val points = mutableListOf<LearningPoint>()
        for (index in 0 until attachments.length()) {
            val att = attachments.optJSONObject(index) ?: continue
            val property = att.optJSONObject("property")
            val rawType = att.optString("type")
            val objectId = att.optString("objectId").ifBlank {
                property?.optString("objectid").orEmpty()
            }
            val jobId = att.optString("jobid").ifBlank {
                property?.optString("jobid").orEmpty()
            }
            val isPassed = att.optBoolean("isPassed", false) || property?.optBoolean("read", false) == true
            val title = property?.optString("name").orEmpty()
                .ifBlank { property?.optString("title").orEmpty() }
                .ifBlank { att.optString("name").orEmpty() }
                .ifBlank { chapterTitle ?: "任务点" }
            val type = when {
                rawType == "audio" -> LearningTaskType.Audio
                rawType == "video" && AUDIO_EXTENSIONS.any {
                    property?.optString("type").orEmpty().contains(it, ignoreCase = true)
                } -> LearningTaskType.Audio
                rawType == "video" -> LearningTaskType.Video
                rawType == "read" -> LearningTaskType.Reading
                rawType == "document" || rawType.contains("document", ignoreCase = true) ->
                    LearningTaskType.Document
                rawType.contains("live", ignoreCase = true) ||
                    property?.optString("liveId").orEmpty().isNotBlank() -> LearningTaskType.Live
                rawType == "workid" || rawType == "work" -> LearningTaskType.Quiz
                else -> continue
            }
            val remoteId = when (type) {
                LearningTaskType.Video -> jobId.ifBlank { objectId }
                LearningTaskType.Reading -> jobId.ifBlank { property?.optString("id").orEmpty() }
                else -> jobId.ifBlank { objectId }
            }.ifBlank { "chapter-$knowledgeId-$index" }
            points += LearningPoint(
                remoteId = remoteId,
                title = title,
                type = type,
                completed = isPassed,
                durationSeconds = property?.optInt("attDuration", 0)?.takeIf { it > 0 }
                    ?: att.optInt("attDuration", 0).takeIf { it > 0 },
                objectId = objectId.takeIf { it.isNotBlank() },
                jobId = jobId.takeIf { it.isNotBlank() },
                chapterId = knowledgeId,
                enc = att.optString("enc").takeIf { it.isNotBlank() },
                otherInfo = att.optString("otherInfo").substringBefore("&").takeIf { it.isNotBlank() },
                rt = property?.optDouble("rt", 0.9)?.toFloat()
                    ?: att.optDouble("rt", 0.9).toFloat(),
                attDuration = att.optInt("attDuration", 0).takeIf { it > 0 },
                attDurationEnc = att.optString("attDurationEnc").takeIf { it.isNotBlank() },
                videoFaceEnc = att.optString("videoFaceCaptureEnc").takeIf { it.isNotBlank() },
                jtoken = att.optString("jtoken").takeIf { it.isNotBlank() }
                    ?: defaults?.optString("jtoken")?.takeIf { it.isNotBlank() },
            )
        }
        return points
    }

    private fun heartbeatEnc(
        clazzId: String,
        userId: String,
        jobId: String,
        objectId: String,
        playingTimeSeconds: Int,
        durationSeconds: Int,
    ): String {
        val raw = "[$clazzId][$userId][$jobId][$objectId]" +
            "[${playingTimeSeconds * 1000L}][d_yHJ!\$pdA~5]" +
            "[${durationSeconds * 1000L}][0_$durationSeconds]"
        return MessageDigest.getInstance("MD5")
            .digest(raw.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    private fun client(cookieHeader: String): OkHttpClient {
        val jar = AccountCookieJar()
        jar.replace(ChaoxingCookies.parse(cookieHeader))
        return clients.create(jar)
    }

    private data class ResponseBody(val code: Int, val body: String)

    private fun get(client: OkHttpClient, url: HttpUrl, referer: String): ResponseBody {
        val request = Request.Builder().url(url)
            .header("User-Agent", ChaoxingHttpClientFactory.DESKTOP_UA)
            .header("Referer", referer)
            .build()
        client.newCall(request).execute().use { response ->
            return ResponseBody(response.code, response.body?.string().orEmpty())
        }
    }

    companion object {
        fun parseCardsForTest(
            body: String,
            chapterId: String,
            chapterTitle: String? = null,
        ): List<LearningPoint>? = ChaoxingLearningSource().parseCards(body, chapterId, chapterTitle)

        private const val MAX_CHAPTERS = 30
        private const val MAX_CARD_TABS = 2
        private val CHAPTER_ID = Regex("^cur(\\d{1,20})$")
        private val CHAPTER_ID_NUM = Regex("\\d{1,20}")
        private val CHAPTER_HTML = Regex("""id=["']?cur(\d{1,20})""", RegexOption.IGNORE_CASE)
        private val MARG = Regex("mArg=(\\{.*?\\});", RegexOption.DOT_MATCHES_ALL)
        private val AUDIO_EXTENSIONS = listOf(".mp3", ".m4a", ".aac", ".wav", ".ogg")
    }
}
