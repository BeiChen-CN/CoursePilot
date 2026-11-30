package app.coursepilot.chaoxing

import app.coursepilot.model.AcademicItem
import app.coursepilot.model.AcademicItemType
import app.coursepilot.model.Course
import app.coursepilot.model.OperationError
import app.coursepilot.model.OperationResult
import app.coursepilot.network.AccountCookieJar
import app.coursepilot.network.ChaoxingCookies
import app.coursepilot.network.ChaoxingHttpClientFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Read-only academic index. It deliberately fetches only list metadata; it
 * never opens an assignment answer page or submits anything.
 *
 * The upstream course shell rotates module tokens (`workEnc`, `examEnc`, ...)
 * on every visit, so the shell is fetched for every refresh and never cached.
 */
class ChaoxingAcademicSource(
    private val clients: ChaoxingHttpClientFactory = ChaoxingHttpClientFactory(),
) {
    data class Shell(
        val coursePageUrl: String,
        val courseId: String,
        val classId: String,
        val cpi: String?,
        val workEnc: String,
        val examEnc: String,
        val enc: String,
        val bbsid: String?,
    )

    data class Snapshot(
        val items: List<AcademicItem>,
        val loadedTypes: Set<AcademicItemType>,
    )

    suspend fun loadCourseItems(
        accountId: String,
        course: Course,
        cookieHeader: String,
    ): OperationResult<Snapshot> = withContext(Dispatchers.IO) {
        val shell = when (val result = loadShell(course, cookieHeader)) {
            is OperationResult.Success -> result.value
            is OperationResult.Failure -> return@withContext OperationResult.Failure(result.error)
        }
        val now = System.currentTimeMillis()
        val assignments = loadAssignments(accountId, shell, cookieHeader, now)
        val exams = loadExams(accountId, shell, cookieHeader, now)
        val materials = loadMaterials(accountId, shell, cookieHeader, now)
        val grades = loadGrades(accountId, shell, cookieHeader, now)
        val discussions = loadDiscussions(accountId, shell, cookieHeader, now)
        if (assignments is OperationResult.Failure && exams is OperationResult.Failure &&
            materials is OperationResult.Failure && grades is OperationResult.Failure &&
            discussions is OperationResult.Failure
        ) {
            return@withContext OperationResult.Failure(assignments.error)
        }
        val items = buildList {
            (assignments as? OperationResult.Success)?.value?.let(::addAll)
            (exams as? OperationResult.Success)?.value?.let(::addAll)
            (materials as? OperationResult.Success)?.value?.let(::addAll)
            (grades as? OperationResult.Success)?.value?.let(::addAll)
            (discussions as? OperationResult.Success)?.value?.let(::addAll)
        }
        val loadedTypes = buildSet {
            if (assignments is OperationResult.Success) add(AcademicItemType.Assignment)
            if (exams is OperationResult.Success) add(AcademicItemType.Exam)
            if (materials is OperationResult.Success) add(AcademicItemType.Material)
            if (grades is OperationResult.Success) add(AcademicItemType.Grade)
            if (discussions is OperationResult.Success) add(AcademicItemType.Discussion)
        }
        OperationResult.Success(Snapshot(items, loadedTypes))
    }

    internal suspend fun loadShell(
        course: Course,
        cookieHeader: String,
    ): OperationResult<Shell> = withContext(Dispatchers.IO) {
        val classId = course.classId?.takeIf { it.isNotBlank() }
            ?: return@withContext OperationResult.Failure(OperationError.Unsupported)
        val coursePage = "https://mooc1.chaoxing.com/visit/stucoursemiddle"
            .toHttpUrl().newBuilder()
            .addQueryParameter("courseid", course.remoteId)
            .addQueryParameter("clazzid", classId)
            .build()
            .toString()
        val page = request(cookieHeader, coursePage, referer = null, ajax = false)
            ?: return@withContext OperationResult.Failure(OperationError.NoNetwork)
        if (ChaoxingCookies.looksLoggedOut(page.body)) {
            return@withContext OperationResult.Failure(OperationError.SessionExpired)
        }
        if (page.code !in 200..299) {
            return@withContext OperationResult.Failure(OperationError.Http(page.code))
        }
        val document = Jsoup.parse(page.body)
        val hidden = hiddenInputs(document)
        val workEnc = hidden["workEnc"].orEmpty()
        val examEnc = hidden["examEnc"].orEmpty()
        if (hidden.isEmpty()) {
            return@withContext OperationResult.Failure(OperationError.Parse)
        }
        OperationResult.Success(
            Shell(
                coursePageUrl = coursePage,
                courseId = hidden["courseid"] ?: hidden["courseId"] ?: course.remoteId,
                classId = hidden["clazzid"] ?: hidden["classId"] ?: classId,
                cpi = hidden["cpi"] ?: course.cpi,
                workEnc = workEnc,
                examEnc = examEnc,
                enc = hidden["enc"].orEmpty(),
                bbsid = hidden["bbsid"],
            ),
        )
    }

    private suspend fun loadAssignments(
        accountId: String,
        shell: Shell,
        cookieHeader: String,
        now: Long,
    ): OperationResult<List<AcademicItem>> {
        if (shell.workEnc.isBlank()) return OperationResult.Failure(OperationError.Unsupported)
        val url = "https://mooc1.chaoxing.com/mooc2/work/list"
            .toHttpUrl().newBuilder()
            .addQueryParameter("courseId", shell.courseId)
            .addQueryParameter("classId", shell.classId)
            .addQueryParameter("cpi", shell.cpi.orEmpty())
            .addQueryParameter("enc", shell.workEnc)
            .build()
            .toString()
        val response = request(cookieHeader, url, referer = shell.coursePageUrl, ajax = true)
            ?: return OperationResult.Failure(OperationError.NoNetwork)
        if (ChaoxingCookies.looksLoggedOut(response.body)) {
            return OperationResult.Failure(OperationError.SessionExpired)
        }
        if (response.code !in 200..299) {
            return OperationResult.Failure(OperationError.Http(response.code))
        }
        return parseList(
            html = response.body,
            type = AcademicItemType.Assignment,
            accountId = accountId,
            courseId = shell.courseId,
            now = now,
        )
    }

    private suspend fun loadExams(
        accountId: String,
        shell: Shell,
        cookieHeader: String,
        now: Long,
    ): OperationResult<List<AcademicItem>> {
        if (shell.examEnc.isBlank()) return OperationResult.Failure(OperationError.Unsupported)
        val url = "https://mooc1.chaoxing.com/exam-ans/mooc2/exam/exam-list"
            .toHttpUrl().newBuilder()
            .addQueryParameter("courseId", shell.courseId)
            .addQueryParameter("classId", shell.classId)
            .addQueryParameter("cpi", shell.cpi.orEmpty())
            .addQueryParameter("enc", shell.examEnc)
            .build()
            .toString()
        val response = request(cookieHeader, url, referer = shell.coursePageUrl, ajax = true)
            ?: return OperationResult.Failure(OperationError.NoNetwork)
        if (ChaoxingCookies.looksLoggedOut(response.body)) {
            return OperationResult.Failure(OperationError.SessionExpired)
        }
        if (response.code !in 200..299) {
            return OperationResult.Failure(OperationError.Http(response.code))
        }
        return parseList(
            html = response.body,
            type = AcademicItemType.Exam,
            accountId = accountId,
            courseId = shell.courseId,
            now = now,
        )
    }

    private suspend fun loadMaterials(
        accountId: String,
        shell: Shell,
        cookieHeader: String,
        now: Long,
    ): OperationResult<List<AcademicItem>> {
        val url = "https://mooc2-ans.chaoxing.com/mooc2-ans/coursedata/stu-datalist"
            .toHttpUrl().newBuilder()
            .addQueryParameter("courseId", shell.courseId)
            .addQueryParameter("clazzid", shell.classId)
            .apply { shell.cpi?.let { addQueryParameter("cpi", it) } }
            .build().toString()
        return loadPage(cookieHeader, url, shell.coursePageUrl) { document ->
            val items = document.select("a[href]").mapNotNull { link ->
                val href = link.attr("href")
                val title = link.text().trim()
                if (title.isBlank() || href.isBlank() || !looksLikeMaterial(href, title)) {
                    return@mapNotNull null
                }
                val remoteId = queryId(href, "id", "fileId", "objectId", "resId", "resourceId")
                    ?: stableId("${shell.courseId}|$href")
                AcademicItem(
                    id = "$accountId|${shell.courseId}|${AcademicItemType.Material.name}|$remoteId",
                    accountId = accountId,
                    courseRemoteId = shell.courseId,
                    type = AcademicItemType.Material,
                    remoteId = remoteId,
                    title = title,
                    sizeLabel = SIZE_REGEX.find(link.parent()?.text().orEmpty())?.value,
                    cachedAt = now,
                )
            }.distinctBy { it.remoteId }
            items
        }
    }

    private suspend fun loadGrades(
        accountId: String,
        shell: Shell,
        cookieHeader: String,
        now: Long,
    ): OperationResult<List<AcademicItem>> {
        val url = "https://stat2-ans.chaoxing.com/stat2/overall-score/stu-score"
            .toHttpUrl().newBuilder()
            .addQueryParameter("courseid", shell.courseId)
            .addQueryParameter("clazzid", shell.classId)
            .apply { shell.cpi?.let { addQueryParameter("cpi", it) } }
            .addQueryParameter("ut", "s")
            .build().toString()
        return loadPage(cookieHeader, url, shell.coursePageUrl) { document ->
            document.select("table tr").mapNotNull { row ->
                val cells = row.select("td").map { it.text().trim() }.filter { it.isNotBlank() }
                if (cells.size < 2) return@mapNotNull null
                val scoreIndex = cells.indexOfLast { SCORE_REGEX.matches(it) }
                if (scoreIndex < 0) return@mapNotNull null
                val title = cells.first()
                val remoteId = stableId("${shell.courseId}|grade|$title")
                AcademicItem(
                    id = "$accountId|${shell.courseId}|${AcademicItemType.Grade.name}|$remoteId",
                    accountId = accountId,
                    courseRemoteId = shell.courseId,
                    type = AcademicItemType.Grade,
                    remoteId = remoteId,
                    title = title,
                    score = cells[scoreIndex],
                    weight = cells.firstOrNull { it.endsWith("%") || it.contains("权重") },
                    cachedAt = now,
                )
            }.distinctBy { it.remoteId }
        }
    }

    private suspend fun loadDiscussions(
        accountId: String,
        shell: Shell,
        cookieHeader: String,
        now: Long,
    ): OperationResult<List<AcademicItem>> {
        val bbsid = shell.bbsid?.takeIf { it.isNotBlank() }
            ?: return OperationResult.Failure(OperationError.Unsupported)
        val url = "https://groupweb.chaoxing.com/course/topic/topicList"
            .toHttpUrl().newBuilder()
            .addQueryParameter("courseId", shell.courseId)
            .addQueryParameter("clazzid", shell.classId)
            .addQueryParameter("bbsid", bbsid)
            .apply { shell.cpi?.let { addQueryParameter("cpi", it) } }
            .apply { if (shell.enc.isNotBlank()) addQueryParameter("enc", shell.enc) }
            .build().toString()
        return loadPage(cookieHeader, url, shell.coursePageUrl) { document ->
            document.select("a[href*=topic], a[href*=detail]").mapNotNull { link ->
                val title = link.text().trim()
                val href = link.attr("href")
                if (title.isBlank() || href.isBlank()) return@mapNotNull null
                val remoteId = queryId(href, "topicId", "id") ?: stableId("${shell.courseId}|$href")
                val container = link.parents().firstOrNull {
                    it.tagName() == "li" || it.tagName() == "tr"
                }
                val text = container?.text().orEmpty()
                AcademicItem(
                    id = "$accountId|${shell.courseId}|${AcademicItemType.Discussion.name}|$remoteId",
                    accountId = accountId,
                    courseRemoteId = shell.courseId,
                    type = AcademicItemType.Discussion,
                    remoteId = remoteId,
                    title = title,
                    author = AUTHOR_REGEX.find(text)?.groupValues?.getOrNull(1)?.trim(),
                    replies = REPLIES_REGEX.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull(),
                    cachedAt = now,
                )
            }.distinctBy { it.remoteId }
        }
    }

    private inline fun loadPage(
        cookieHeader: String,
        url: String,
        referer: String,
        crossinline parse: (Document) -> List<AcademicItem>,
    ): OperationResult<List<AcademicItem>> {
        // Network work is already on Dispatchers.IO from loadCourseItems.
        val response = request(cookieHeader, url, referer, ajax = true)
            ?: return OperationResult.Failure(OperationError.NoNetwork)
        if (ChaoxingCookies.looksLoggedOut(response.body)) {
            return OperationResult.Failure(OperationError.SessionExpired)
        }
        if (response.code !in 200..299) {
            return OperationResult.Failure(OperationError.Http(response.code))
        }
        val document = runCatching { Jsoup.parse(response.body) }.getOrNull()
            ?: return OperationResult.Failure(OperationError.Parse)
        val items = runCatching { parse(document) }.getOrNull()
            ?: return OperationResult.Failure(OperationError.Parse)
        if (items.isNotEmpty()) return OperationResult.Success(items)
        val empty = response.body.contains("暂无") || response.body.contains("没有") ||
            response.body.contains("无数据")
        return if (empty) OperationResult.Success(emptyList())
        else OperationResult.Failure(OperationError.Parse)
    }

    private fun looksLikeMaterial(href: String, title: String): Boolean {
        val lower = href.lowercase()
        return lower.contains("download") || lower.contains("ananas") ||
            lower.contains("doc") || lower.contains("pdf") || lower.contains("ppt") ||
            title.contains("资料") || title.endsWith(".pdf") || title.endsWith(".pptx") ||
            title.endsWith(".docx") || title.endsWith(".zip")
    }

    private fun queryId(href: String, vararg names: String): String? {
        val url = runCatching { href.toHttpUrl() }.getOrNull() ?: return null
        return names.firstNotNullOfOrNull { url.queryParameter(it)?.takeIf(String::isNotBlank) }
    }

    private fun stableId(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray())
            .joinToString("") { "%02x".format(it) }
            .take(24)

    internal fun parseList(
        html: String,
        type: AcademicItemType,
        accountId: String,
        courseId: String,
        now: Long,
    ): OperationResult<List<AcademicItem>> {
        if (html.isBlank()) return OperationResult.Failure(OperationError.Parse)
        val document = Jsoup.parse(html)
        val rows = document.select("li[aria-label], li[data], div.work-item, div.card-item")
        val items = rows.mapNotNull { row ->
            val label = row.attr("aria-label").trim()
            val dataUrl = row.attr("data").trim()
            val nameFromLabel = label.substringBefore(';').substringBefore('；').trim()
            val name = nameFromLabel.ifBlank {
                row.selectFirst("p.overHidden2, .work-name, .card-title")?.text()?.trim().orEmpty()
            }
            if (name.isBlank()) return@mapNotNull null
            val status = label.substringAfter(';', "").substringAfter('；', "").trim().ifBlank {
                row.selectFirst("p.status, .status, .work-status")?.text()?.trim().orEmpty()
            }
            val remoteId = remoteId(dataUrl, name)
            val text = "$label ${row.text()}"
            val due = parseTime(text)
            val start = parseTime(text, "开始时间") ?: parseTime(text, "开始")
            AcademicItem(
                id = "$accountId|$courseId|${type.name}|$remoteId",
                accountId = accountId,
                courseRemoteId = courseId,
                type = type,
                remoteId = remoteId,
                title = name,
                subtitle = status.takeIf { it.isNotBlank() },
                dueAt = due,
                submitted = status.contains("已完成") || status.contains("已提交") ||
                    status.contains("待批阅"),
                startsAt = start,
                completed = status.contains("已完成"),
                cachedAt = now,
            )
        }
        if (items.isNotEmpty()) return OperationResult.Success(items)
        val emptyMarker = html.contains("暂无") || html.contains("没有") || html.contains("无数据")
        return if (emptyMarker) OperationResult.Success(emptyList())
        else OperationResult.Failure(OperationError.Parse)
    }

    private fun hiddenInputs(document: Document): Map<String, String> {
        val result = linkedMapOf<String, String>()
        document.select("input[type=hidden]").forEach { input ->
            val name = input.attr("name").ifBlank { input.id() }
            val value = input.attr("value")
            if (name.isNotBlank() && value.isNotBlank()) result[name] = value
        }
        return result
    }

    private fun remoteId(dataUrl: String, title: String): String {
        if (dataUrl.isNotBlank()) {
            val parsed = runCatching { dataUrl.toHttpUrl() }.getOrNull()
            val id = parsed?.queryParameter("workId")
                ?: parsed?.queryParameter("examId")
                ?: parsed?.queryParameter("id")
            if (!id.isNullOrBlank()) return id
        }
        return MessageDigest.getInstance("SHA-256")
            .digest("$title|$dataUrl".toByteArray())
            .joinToString("") { "%02x".format(it) }
            .take(24)
    }

    private fun parseTime(text: String, label: String? = null): Long? {
        val segment = if (label == null) text else {
            val index = text.indexOf(label)
            if (index < 0) return null
            text.substring(index, (index + 40).coerceAtMost(text.length))
        }
        return DATE_PATTERNS.firstNotNullOfOrNull { pattern ->
            pattern.find(segment)?.groupValues?.getOrNull(1)?.let(::parseDate)
        }
    }

    private fun parseDate(value: String): Long? {
        val normalized = value.trim().replace('年', '-').replace('月', '-').replace("日", "")
        return FORMATS.firstNotNullOfOrNull { format ->
            runCatching { format.parse(normalized)?.time }.getOrNull()
        }
    }

    private fun request(
        cookieHeader: String,
        url: String,
        referer: String?,
        ajax: Boolean,
    ): Response? {
        val jar = AccountCookieJar()
        jar.replace(ChaoxingCookies.parse(cookieHeader))
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", ChaoxingHttpClientFactory.DESKTOP_UA)
        if (referer != null) builder.header("Referer", referer)
        if (ajax) builder.header("X-Requested-With", "XMLHttpRequest")
        return runCatching {
            clients.create(jar).newCall(builder.build()).execute().use { response ->
                Response(response.code, response.body?.string().orEmpty())
            }
        }.getOrNull()
    }

    private data class Response(val code: Int, val body: String)

    private companion object {
        val FORMATS = listOf(
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US),
            SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US),
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US),
            SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.US),
        ).onEach { it.timeZone = TimeZone.getTimeZone("Asia/Shanghai") }

        val DATE_PATTERNS = listOf(
            Regex("(\\d{4}[-/年]\\d{1,2}[-/月]\\d{1,2}日?\\s+\\d{1,2}:\\d{2})"),
            Regex("(\\d{4}[-/]\\d{1,2}[-/]\\d{1,2})"),
        )
        val SIZE_REGEX = Regex("\\d+(?:\\.\\d+)?\\s*(?:KB|MB|GB|K|M|G)", RegexOption.IGNORE_CASE)
        val SCORE_REGEX = Regex("\\d+(?:\\.\\d+)?(?:\\s*分|%)?")
        val AUTHOR_REGEX = Regex("(?:作者|发帖人|教师)[:：]\\s*([^\\s|]+)")
        val REPLIES_REGEX = Regex("(\\d+)\\s*(?:条)?回复")
    }
}
