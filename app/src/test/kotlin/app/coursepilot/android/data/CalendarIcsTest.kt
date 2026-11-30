package app.coursepilot.android.data

import app.coursepilot.database.AcademicItemEntity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarIcsTest {
    @Test
    fun exportsAssignmentsAndExamsWithEscapedText() {
        val items = listOf(
            AcademicItemEntity(
                id = "a,1", accountId = "acc", courseRemoteId = "c1", type = "Assignment",
                remoteId = "r1", title = "作业;一", dueAt = 1_800_000_000_000, cachedAt = 1,
            ),
            AcademicItemEntity(
                id = "e1", accountId = "acc", courseRemoteId = "c1", type = "Exam",
                remoteId = "r2", title = "考试", startsAt = 1_800_000_100_000,
                dueAt = 1_800_000_200_000, cachedAt = 1,
            ),
        )
        val ics = CalendarIcs.build(items, mapOf("acc" to "甲"), now = 1_700_000_000_000)
        assertTrue(ics.startsWith("BEGIN:VCALENDAR\r\n"))
        assertTrue(ics.contains("BEGIN:VEVENT\r\n"))
        assertTrue(ics.contains("SUMMARY:[作业] 作业\\;一"))
        assertTrue(ics.contains("SUMMARY:[考试] 考试"))
        assertTrue(ics.contains("DTSTART:20270115T080000Z"))
        assertTrue(ics.trimEnd().endsWith("END:VCALENDAR"))
        assertFalse(ics.contains("\n\n"))
    }
}
