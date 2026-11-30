package app.coursepilot.android

import app.coursepilot.model.AcademicItem
import app.coursepilot.model.AcademicItemType
import app.coursepilot.model.AccountPolicy
import app.coursepilot.model.ReminderPlanner
import app.coursepilot.chaoxing.ChaoxingCourseSource
import app.coursepilot.model.OperationError
import app.coursepilot.model.OperationResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderPlannerTest {

    private val hour = 60L * 60L * 1000L
    private val now = 1_700_000_000_000L

    private fun assignment(dueAt: Long?, submitted: Boolean = false) = AcademicItem(
        id = "acc|course|Assignment|hw1",
        accountId = "acc",
        courseRemoteId = "course",
        type = AcademicItemType.Assignment,
        remoteId = "hw1",
        title = "第一次作业",
        dueAt = dueAt,
        submitted = submitted,
        cachedAt = now,
    )

    @Test
    fun `plans all three offsets for a distant due date`() {
        val due = now + 100 * hour
        val plan = ReminderPlanner.plan(assignment(due), now)

        assertEquals(3, plan.size)
        assertEquals(listOf(72 * 60, 24 * 60, 2 * 60), plan.map { it.offsetMinutes })
        assertEquals(due - 72 * hour, plan[0].triggerAt)
        assertEquals(due - 24 * hour, plan[1].triggerAt)
        assertEquals(due - 2 * hour, plan[2].triggerAt)
        assertEquals(3, plan.map { it.id }.toSet().size)
    }

    @Test
    fun `skips offsets that already passed`() {
        val due = now + 30 * hour
        val plan = ReminderPlanner.plan(assignment(due), now)

        assertEquals(listOf(24 * 60, 2 * 60), plan.map { it.offsetMinutes })
    }

    @Test
    fun `submitted or expired items produce no reminders`() {
        assertTrue(ReminderPlanner.plan(assignment(now + 100 * hour, submitted = true), now).isEmpty())
        assertTrue(ReminderPlanner.plan(assignment(now - hour), now).isEmpty())
        assertTrue(ReminderPlanner.plan(assignment(null), now).isEmpty())
        assertTrue(ReminderPlanner.plan(assignment(now + 100 * hour).copy(type = AcademicItemType.Material), now).isEmpty())
    }

    @Test
    fun `changing the due date changes every reminder identity`() {
        val first = ReminderPlanner.plan(assignment(now + 100 * hour), now).map { it.id }.toSet()
        val second = ReminderPlanner.plan(assignment(now + 120 * hour), now).map { it.id }.toSet()

        assertTrue(first.intersect(second).isEmpty())
    }

    @Test
    fun `repeat planning is stable`() {
        val due = now + 100 * hour
        assertEquals(
            ReminderPlanner.plan(assignment(due), now).map { it.id },
            ReminderPlanner.plan(assignment(due), now).map { it.id },
        )
    }

    @Test
    fun `account policy limits to five unique accounts`() {
        val keys = (1..5).map { AccountPolicy.key("1000", "u$it") }.toSet()
        assertEquals(
            AccountPolicy.Decision.Create,
            AccountPolicy.decide(4, keys.take(4).toSet(), AccountPolicy.key("1000", "u5")),
        )
        assertEquals(
            AccountPolicy.Decision.Replace,
            AccountPolicy.decide(5, keys, AccountPolicy.key("1000", "u3")),
        )
        assertEquals(
            AccountPolicy.Decision.LimitReached,
            AccountPolicy.decide(5, keys, AccountPolicy.key("1000", "u6")),
        )
    }

    @Test
    fun `course list without courses is not a parse failure`() {
        val empty = ChaoxingCourseSource.parseCourses("""{"channelList": [], "msg": "ok"}""")
        assertTrue(empty is OperationResult.Success && empty.value.isEmpty())

        val malformed = ChaoxingCourseSource.parseCourses("<html>维护中</html>")
        assertTrue(malformed is OperationResult.Failure && malformed.error == OperationError.Parse)
    }

    @Test
    fun `course list parses ids and titles`() {
        val html = """
            <div id="course_123_456" title="高等数学"></div>
            <div id="course_789_012" title="大学英语"></div>
        """.trimIndent()
        val result = ChaoxingCourseSource.parseCourses(html)

        assertTrue(result is OperationResult.Success)
        val courses = (result as OperationResult.Success).value
        assertEquals(listOf("123", "789"), courses.map { it.remoteId })
        assertEquals(listOf("456", "012"), courses.map { it.classId })
        assertEquals("高等数学", courses.first().name)
    }
}
