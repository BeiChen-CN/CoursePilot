package app.coursepilot.chaoxing

import app.coursepilot.model.AcademicItemType
import app.coursepilot.model.OperationResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChaoxingAcademicSourceTest {
    private val source = ChaoxingAcademicSource()

    @Test
    fun parsesAssignmentListWithStatusAndDeadline() {
        val html = """
            <ul>
              <li data="https://mooc1.chaoxing.com/mooc-ans/mooc2/work/task?workId=111&answerId=9"
                  aria-label="第一次作业 ; 未交 ; 截止时间 2026-10-30 23:59">
                <p class="overHidden2 fl">第一次作业</p>
                <p class="status fl">未交</p>
              </li>
              <li data="https://mooc1.chaoxing.com/mooc-ans/mooc2/work/task?workId=222"
                  aria-label="第二次作业 ; 已完成">
                <p class="overHidden2 fl">第二次作业</p>
                <p class="status fl">已完成</p>
              </li>
            </ul>
        """.trimIndent()
        val result = source.parseList(
            html = html,
            type = AcademicItemType.Assignment,
            accountId = "acc",
            courseId = "c1",
            now = 1_700_000_000_000,
        )
        val items = (result as OperationResult.Success).value
        assertEquals(2, items.size)
        assertEquals("111", items[0].remoteId)
        assertFalse(items[0].submitted)
        assertNotNull(items[0].dueAt)
        assertTrue(items[1].submitted)
        assertNull(items[1].dueAt)
    }

    @Test
    fun parsesExamListAndKeepsRemoteId() {
        val html = """
            <li data="https://mooc1.chaoxing.com/exam-ans/mooc2/exam/exam-list?examId=900"
                aria-label="期末考试 ; 未完成 ; 开始时间 2026-11-01 09:00">
                <p class="overHidden2 fl">期末考试</p>
            </li>
        """.trimIndent()
        val result = source.parseList(
            html = html,
            type = AcademicItemType.Exam,
            accountId = "acc",
            courseId = "c1",
            now = 1_700_000_000_000,
        )
        val item = (result as OperationResult.Success).value.single()
        assertEquals("900", item.remoteId)
        assertEquals(AcademicItemType.Exam, item.type)
        assertNotNull(item.startsAt)
        assertFalse(item.completed)
    }

    @Test
    fun explicitEmptyListIsSuccessButUnexpectedHtmlIsParseFailure() {
        val empty = source.parseList(
            html = "<div>暂无作业</div>",
            type = AcademicItemType.Assignment,
            accountId = "acc",
            courseId = "c1",
            now = 1,
        )
        assertTrue(empty is OperationResult.Success && empty.value.isEmpty())

        val broken = source.parseList(
            html = "<html><body>unexpected</body></html>",
            type = AcademicItemType.Assignment,
            accountId = "acc",
            courseId = "c1",
            now = 1,
        )
        assertTrue(broken is OperationResult.Failure)
    }
}
