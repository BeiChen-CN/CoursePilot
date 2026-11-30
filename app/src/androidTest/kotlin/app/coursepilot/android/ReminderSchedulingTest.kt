package app.coursepilot.android

import android.app.Instrumentation
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.coursepilot.android.data.AppGraph
import app.coursepilot.database.AcademicItemEntity
import app.coursepilot.database.AccountEntity
import app.coursepilot.model.MessageType
import app.coursepilot.model.ReminderPlanner
import java.io.FileInputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Exercises the real database and AlarmManager, not fakes: reminders must be
 * visible to the platform scheduler and must be replaced when a due date
 * changes.
 */
@RunWith(AndroidJUnit4::class)
class ReminderSchedulingTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val graph = AppGraph.get(context)
    private val accountId = "instrumentation-reminder-account"
    private val hour = 60L * 60L * 1000L

    @Before
    fun setUp() = runBlocking {
        cleanup()
        graph.database.accountDao().upsert(
            AccountEntity(
                id = accountId,
                schoolFid = "instrumentation",
                upstreamUid = "reminder",
                displayName = "提醒测试",
                schoolName = "本机",
                sessionState = "Active",
                createdAt = 1,
            ),
        )
    }

    @After
    fun tearDown() = runBlocking {
        graph.reminders.cancelForAccount(accountId)
        graph.database.messageDao().deleteForAccount(accountId)
        graph.database.academicDao().deleteForAccount(accountId)
        graph.database.accountDao().delete(accountId)
    }

    private suspend fun cleanup() {
        graph.reminders.cancelForAccount(accountId)
        graph.database.messageDao().deleteForAccount(accountId)
        graph.database.academicDao().deleteForAccount(accountId)
        graph.database.accountDao().delete(accountId)
    }

    private suspend fun insertAssignment(dueAt: Long?, submitted: Boolean = false) {        graph.database.academicDao().insertAll(
            listOf(
                AcademicItemEntity(
                    id = "$accountId|c1|Assignment|hw1",
                    accountId = accountId,
                    courseRemoteId = "c1",
                    type = "Assignment",
                    remoteId = "hw1",
                    title = "集成测试作业",
                    dueAt = dueAt,
                    submitted = submitted,
                    cachedAt = System.currentTimeMillis(),
                ),
            ),
        )
    }

    @Test
    fun dueDateIsScheduledWithPlatformAndReplacedOnChange() = runBlocking {
        insertAssignment(System.currentTimeMillis() + 100 * hour)
        graph.reminders.rebuildAll()

        val first = graph.database.reminderDao().all().filter { it.accountId == accountId }
        assertEquals(3, first.size)
        assertEquals(listOf(72 * 60, 24 * 60, 2 * 60), first.map { it.offsetMinutes }.sortedDescending())
        assertPlatformHasAlarms()

        graph.reminders.rebuildAll()
        assertEquals(3, graph.database.reminderDao().all().count { it.accountId == accountId })

        val dueAt = System.currentTimeMillis() + 130 * hour
        insertAssignment(dueAt)
        graph.reminders.rebuildAll()

        val second = graph.database.reminderDao().all().filter { it.accountId == accountId }
        assertEquals(3, second.size)
        assertTrue(first.map { it.id }.toSet().intersect(second.map { it.id }.toSet()).isEmpty())
        second.forEach { assertEquals(dueAt, it.dueAt) }
        assertPlatformHasAlarms()
    }

    @Test
    fun submittedAssignmentCancelsItsReminders() = runBlocking {
        insertAssignment(System.currentTimeMillis() + 100 * hour)
        graph.reminders.rebuildAll()
        assertEquals(3, graph.database.reminderDao().all().count { it.accountId == accountId })

        insertAssignment(System.currentTimeMillis() + 100 * hour, submitted = true)
        graph.reminders.rebuildAll()
        assertTrue(graph.database.reminderDao().all().none { it.accountId == accountId })
    }

    @Test
    fun firedReminderPostsOneMessageAndIgnoresDuplicates() = runBlocking {
        val dueAt = System.currentTimeMillis() + 100 * hour
        insertAssignment(dueAt)
        graph.reminders.rebuildAll()
        val reminder = graph.database.reminderDao().all()
            .first { it.accountId == accountId && it.offsetMinutes == 2 * 60 }

        graph.reminders.handleAlarm(reminder.id)
        graph.reminders.handleAlarm(reminder.id)

        val messages = graph.messages.observeAll().first()
            .filter { it.accountId == accountId && it.type == MessageType.Deadline }
        assertEquals(1, messages.size)
        assertEquals(
            ReminderPlanner.identity(reminder.itemKey, reminder.dueVersion, reminder.offsetMinutes),
            reminder.id,
        )
    }

    private fun assertPlatformHasAlarms() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val dump = shell(instrumentation, "dumpsys alarm")
        assertTrue(
            "AlarmManager has no entry for the test package",
            dump.contains(context.packageName),
        )
    }

    private fun shell(instrumentation: Instrumentation, command: String): String {
        val descriptor = instrumentation.uiAutomation.executeShellCommand(command)
        return FileInputStream(descriptor.fileDescriptor).bufferedReader().use { it.readText() }
    }
}
