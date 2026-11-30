package app.coursepilot.android.data

import app.coursepilot.database.AcademicItemEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Minimal RFC 5545 export for assignment/exam dates; no calendar permission. */
object CalendarIcs {
    fun build(
        items: List<AcademicItemEntity>,
        accountLabels: Map<String, String>,
        now: Long = System.currentTimeMillis(),
    ): String {
        val stamp = utc(now)
        return buildString {
            append("BEGIN:VCALENDAR\r\n")
            append("VERSION:2.0\r\n")
            append("PRODID:-//CoursePilot//Course Calendar//CN\r\n")
            append("CALSCALE:GREGORIAN\r\n")
            append("METHOD:PUBLISH\r\n")
            append("X-WR-CALNAME:CoursePilot\r\n")
            items.forEach { item ->
                val start = item.startsAt ?: item.dueAt ?: return@forEach
                val end = item.dueAt?.takeIf { it > start }
                    ?: item.durationMinutes?.let { start + it * 60_000L }
                    ?: start + 30 * 60_000L
                append("BEGIN:VEVENT\r\n")
                append("UID:").append(escape("${item.accountId}-${item.id}@coursepilot")).append("\r\n")
                append("DTSTAMP:").append(stamp).append("\r\n")
                append("DTSTART:").append(utc(start)).append("\r\n")
                append("DTEND:").append(utc(end)).append("\r\n")
                val type = if (item.type == "Exam") "考试" else "作业"
                append("SUMMARY:").append(escape("[$type] ${item.title}")).append("\r\n")
                val details = buildString {
                    accountLabels[item.accountId]?.let { append("账号：").append(it).append('\n') }
                    item.subtitle?.takeIf { it.isNotBlank() }?.let { append(it).append('\n') }
                    append("课程 ID：").append(item.courseRemoteId)
                }
                append("DESCRIPTION:").append(escape(details)).append("\r\n")
                append("END:VEVENT\r\n")
            }
            append("END:VCALENDAR\r\n")
        }
    }

    internal fun escape(value: String): String = value
        .replace("\\", "\\\\")
        .replace(";", "\\;")
        .replace(",", "\\,")
        .replace("\r\n", "\\n")
        .replace("\n", "\\n")

    internal fun utc(time: Long): String {
        val format = SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US)
        format.timeZone = TimeZone.getTimeZone("UTC")
        return format.format(Date(time))
    }
}
