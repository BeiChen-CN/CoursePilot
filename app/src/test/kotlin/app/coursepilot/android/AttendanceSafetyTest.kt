package app.coursepilot.android

import app.coursepilot.android.data.attendance.AttendancePollPolicy
import app.coursepilot.android.ui.buildCourseIcs
import app.coursepilot.model.AttendanceFingerprint
import app.coursepilot.model.AttendanceKind
import app.coursepilot.model.AttendancePayload
import app.coursepilot.model.AttendancePayloadRules
import app.coursepilot.model.AttendanceState
import app.coursepilot.model.AttendanceStateMachine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AttendanceSafetyTest {

    @Test
    fun `state machine allows only the documented transitions`() {
        val allowed = setOf(
            AttendanceState.Discovered to AttendanceState.AwaitingConfirmation,
            AttendanceState.Discovered to AttendanceState.Expired,
            AttendanceState.AwaitingConfirmation to AttendanceState.Submitting,
            AttendanceState.AwaitingConfirmation to AttendanceState.Expired,
            AttendanceState.Submitting to AttendanceState.Succeeded,
            AttendanceState.Submitting to AttendanceState.Failed,
            AttendanceState.Submitting to AttendanceState.Expired,
            AttendanceState.Submitting to AttendanceState.Unknown,
            AttendanceState.Unknown to AttendanceState.Succeeded,
            AttendanceState.Unknown to AttendanceState.Failed,
            AttendanceState.Unknown to AttendanceState.AwaitingConfirmation,
            AttendanceState.Unknown to AttendanceState.Expired,
        )
        for (from in AttendanceState.entries) {
            for (to in AttendanceState.entries) {
                assertEquals(
                    "$from -> $to",
                    (from to to) in allowed,
                    AttendanceStateMachine.canTransition(from, to),
                )
            }
        }
        AttendanceStateMachine.terminal.forEach { terminal ->
            AttendanceState.entries.forEach { target ->
                assertFalse("$terminal must be terminal", AttendanceStateMachine.canTransition(terminal, target))
            }
        }
    }

    @Test
    fun `payload validation rejects incomplete or mismatched data`() {
        assertNull(AttendancePayloadRules.validate(AttendanceKind.Normal, AttendancePayload.Normal))
        assertEquals("请输入签到码", AttendancePayloadRules.validate(
            AttendanceKind.Code,
            AttendancePayload.Code(" "),
        ))
        assertEquals("手势至少连接 4 个点", AttendancePayloadRules.validate(
            AttendanceKind.Gesture,
            AttendancePayload.Gesture("123"),
        ))
        assertEquals("手势不能重复经过同一点", AttendancePayloadRules.validate(
            AttendanceKind.Gesture,
            AttendancePayload.Gesture("1231"),
        ))
        assertEquals("定位结果无效", AttendancePayloadRules.validate(
            AttendanceKind.Location,
            AttendancePayload.Location(0.0, 0.0, 10f, null),
        ))
        assertEquals("请先拍摄照片", AttendancePayloadRules.validate(
            AttendanceKind.Photo,
            AttendancePayload.Photo(""),
        ))
        assertEquals("请扫描或输入二维码内容", AttendancePayloadRules.validate(
            AttendanceKind.Qr,
            AttendancePayload.Qr(""),
        ))
        assertEquals(
            "签到信息类型与活动不匹配",
            AttendancePayloadRules.validate(AttendanceKind.Code, AttendancePayload.Normal),
        )
    }

    @Test
    fun `fingerprint is stable for the same five fields and changes with each field`() {
        val start = 1_700_000_000_000L
        val base = AttendanceFingerprint.of(AttendanceKind.Normal, "c1", "a1", start, "张老师")
        assertEquals(base, AttendanceFingerprint.of(AttendanceKind.Normal, "c1", "a1", start + 60_000, "张老师"))
        assertNotEquals(base, AttendanceFingerprint.of(AttendanceKind.Code, "c1", "a1", start, "张老师"))
        assertNotEquals(base, AttendanceFingerprint.of(AttendanceKind.Normal, "c2", "a1", start, "张老师"))
        assertNotEquals(base, AttendanceFingerprint.of(AttendanceKind.Normal, "c1", "a2", start, "张老师"))
        assertNotEquals(base, AttendanceFingerprint.of(AttendanceKind.Normal, "c1", "a1", start + 300_000, "张老师"))
        assertNotEquals(base, AttendanceFingerprint.of(AttendanceKind.Normal, "c1", "a1", start, "李老师"))
    }

    @Test
    fun `poll interval uses active and idle windows with jitter`() {
        val policy = AttendancePollPolicy()
        assertEquals(20_000, policy.interval(active = true, random = 0.0))
        assertEquals(25_000, policy.interval(active = true, random = 1.0))
        assertEquals(60_000, policy.interval(active = false, random = 0.0))
        assertEquals(70_000, policy.interval(active = false, random = 1.0))
    }

    @Test
    fun `backoff grows exponentially and caps at ten minutes`() {
        val policy = AttendancePollPolicy()
        assertEquals(30_000, policy.backoff(1, 0.0))
        assertEquals(60_000, policy.backoff(2, 0.0))
        assertEquals(120_000, policy.backoff(3, 0.0))
        assertTrue(policy.backoff(12, 1.0) <= policy.maxBackoffMs)
        assertTrue(policy.backoff(5, 0.5) > policy.backoff(4, 0.5))
    }

    @Test
    fun `ics export contains valid due events`() {
        val course = app.coursepilot.model.Course("c1", "课程; 一", "教师", 50, "class1")
        val item = app.coursepilot.model.AcademicItem(
            id = "a1",
            accountId = "acc",
            courseRemoteId = "c1",
            type = app.coursepilot.model.AcademicItemType.Assignment,
            remoteId = "hw1",
            title = "作业, 一",
            dueAt = 1_700_000_000_000L,
            cachedAt = 0,
        )
        val ics = buildCourseIcs(course, listOf(item))
        assertTrue(ics.startsWith("BEGIN:VCALENDAR"))
        assertTrue(ics.contains("BEGIN:VEVENT"))
        assertTrue(ics.contains("SUMMARY:作业\\, 一"))
        assertTrue(ics.contains("DTSTART:"))
        assertTrue(ics.trimEnd().endsWith("END:VCALENDAR"))
        assertFalse(ics.contains("WRITE_CALENDAR"))
    }

    @Test
    fun `teacher location is parsed from preSign html`() {
        val html = """
            <input id="locationText" value="教学楼 A101">
            <input id="locationLatitude" value="39.9089">
            <input id="locationLongitude" value="116.3970">
            <input id="locationRange" value="200">
        """.trimIndent()
        val requirement = app.coursepilot.android.data.attendance.ChaoxingAttendanceSubmitter
            .parseLocationRequirementHtml(html)
        assertEquals(39.9089, requirement?.latitude ?: 0.0, 0.00001)
        assertEquals(116.3970, requirement?.longitude ?: 0.0, 0.00001)
        assertEquals("教学楼 A101", requirement?.address)
        assertEquals(200f, requirement?.rangeMeters ?: 0f)
        assertNull(
            app.coursepilot.android.data.attendance.ChaoxingAttendanceSubmitter
                .parseLocationRequirementHtml("<html>not a location</html>"),
        )
    }

    @Test
    fun `signed status only accepts the documented set`() {
        val parser = app.coursepilot.android.data.attendance.ChaoxingAttendanceSubmitter
        assertTrue(parser.primaryAttendStatus("""{"primaryAttend":{"status":1}}""") == true)
        assertTrue(parser.primaryAttendStatus("""{"primaryAttend":{"status":9}}""") == true)
        assertTrue(parser.primaryAttendStatus("""{"primaryAttend":{"status":0}}""") == false)
        assertTrue(parser.primaryAttendStatus("<html>no status</html>") == null)
    }
}
