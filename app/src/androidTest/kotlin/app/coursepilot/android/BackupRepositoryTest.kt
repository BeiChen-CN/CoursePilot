package app.coursepilot.android

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.coursepilot.android.data.ActiveAccountStore
import app.coursepilot.android.data.BackupRepository
import app.coursepilot.android.data.ReminderMaintenance
import app.coursepilot.android.data.SettingsStore
import app.coursepilot.database.AccountEntity
import app.coursepilot.database.AttendanceEventEntity
import app.coursepilot.database.CourseEntity
import app.coursepilot.database.CoursePilotDatabase
import app.coursepilot.database.LearningTaskEntity
import app.coursepilot.database.MessageEntity
import app.coursepilot.database.StatEventEntity
import app.coursepilot.model.SessionState
import app.coursepilot.security.BackupCrypto
import app.coursepilot.security.SessionStore
import app.coursepilot.android.ui.AppSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupRepositoryTest {
    private lateinit var db: CoursePilotDatabase
    private lateinit var sessions: FakeSessions
    private lateinit var settings: FakeSettings
    private lateinit var reminders: FakeReminders
    private lateinit var repository: BackupRepository
    private val password = "correct horse battery"

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            CoursePilotDatabase::class.java,
        ).allowMainThreadQueries().build()
        sessions = FakeSessions()
        settings = FakeSettings()
        reminders = FakeReminders()
        repository = BackupRepository(
            db = db,
            settings = settings,
            sessions = sessions,
            reminders = reminders,
            crypto = BackupCrypto(argon2Iterations = 2, argon2MemoryKiB = 8 * 1024, argon2Parallelism = 1),
        )
        seed()
    }

    @After
    fun tearDown() = db.close()

    private suspend fun seed() {
        db.accountDao().upsert(AccountEntity("a1", "1000", "u1", "甲", "学校", "Active", 1))
        sessions.files["a1"] = listOf("cookie=secret")
        db.courseDao().insertAll(
            listOf(CourseEntity("a1|c1|class1", "a1", "c1", "course", "课程", cachedAt = 1)),
        )
        db.learningDao().insert(
            LearningTaskEntity(
                id = "t1", accountId = "a1", courseRemoteId = "c1", courseName = "课程",
                remoteId = "job1", title = "任务", type = "Video", position = 0,
                state = "Queued", durationSeconds = null, createdAt = 1, updatedAt = 1,
            ),
        )
        db.messageDao().insert(
            MessageEntity(
                id = "m1", deliveryKey = "d1", accountId = "a1", accountLabel = "甲",
                type = "Service", title = "标题", body = "内容", createdAt = 1, read = false,
            ),
        )
        db.attendanceDao().insert(
            listOf(
                AttendanceEventEntity(
                    id = "e1", accountId = "a1", upstreamEventId = "act1",
                    fingerprint = "fp1", courseName = "课程", title = "签到",
                    state = "Succeeded", discoveredAt = 1, expiresAt = null,
                    photoPath = "/private/photo.jpg",
                    gesture = "0-1-2-5-8",
                    confirmationId = "confirm-secret",
                ),
            ),
        )
        db.statDao().insert(StatEventEntity("s1", "a1", "study_minutes", 5, 1, "d1"))
    }

    @Test
    fun createThenRestoreReplacesDataAndClearsSessions() = runBlocking {
        val (created, counts) = repository.create(password)
        assertEquals(1, counts.accounts)
        assertEquals(1, counts.courses)
        assertEquals(1, counts.tasks)
        assertTrue(created.recoveryCode.startsWith("CP-"))
        assertEquals(1, repository.preview(created.bytes).version)
        val preview = repository.previewRestore(created.bytes, password, useRecoveryCode = false)
        assertEquals(counts, preview.counts)
        val payloadText = String(created.bytes)
        assertFalse(payloadText.contains("cookie=secret"))
        assertFalse(payloadText.contains("\"cookies\""))
        assertFalse(payloadText.contains("0-1-2-5-8"))
        assertFalse(payloadText.contains("confirm-secret"))

        db.courseDao().insertAll(
            listOf(CourseEntity("a1|extra|class9", "a1", "extra", "course", "多余课程", cachedAt = 2)),
        )
        val restored = repository.restore(created.bytes, created.recoveryCode, useRecoveryCode = true)
        assertEquals(counts, restored)
        assertTrue(db.courseDao().forAccount("a1").none { it.remoteId == "extra" })
        assertEquals(SessionState.Missing.name, db.accountDao().byId("a1")?.sessionState)
        assertTrue(sessions.files.isEmpty())
        assertTrue(reminders.cancelled && reminders.rebuilt)
        assertNull(db.courseDao().forAccount("a1").single().progressPercent)
        assertNull(db.learningDao().byId("t1")?.durationSeconds)
        assertNull(db.learningDao().byId("t1")?.rt)
        assertNull(db.attendanceDao().byId("e1")?.expiresAt)
        assertNull(db.attendanceDao().byId("e1")?.latitude)
        assertNull(settings.state.value.accentColor)
    }

    @Test
    fun wrongPasswordDoesNotModifyDatabase() = runBlocking {
        val (created, _) = repository.create(password)
        db.statDao().insert(StatEventEntity("keep", "a1", "study_minutes", 1, 2, "keep"))
        assertThrows(Exception::class.java) {
            runBlocking { repository.restore(created.bytes, "wrong password value", useRecoveryCode = false) }
        }
        assertTrue(db.statDao().allForBackup().any { it.id == "keep" })
        assertEquals("Active", db.accountDao().byId("a1")?.sessionState)
    }

    @Test
    fun higherSchemaIsRejectedBeforeWriting() = runBlocking {
        val payload = org.json.JSONObject()
            .put("format", "CoursePilotBackupPayload")
            .put("schemaVersion", 99)
            .put("accounts", org.json.JSONArray())
            .toString()
            .toByteArray()
        val created = BackupCrypto(
            argon2Iterations = 2,
            argon2MemoryKiB = 8 * 1024,
            argon2Parallelism = 1,
        ).create(password, payload)
        db.statDao().insert(StatEventEntity("keep", "a1", "study_minutes", 1, 2, "keep"))
        assertThrows(Exception::class.java) {
            runBlocking { repository.previewRestore(created.bytes, password, useRecoveryCode = false) }
        }
        assertThrows(Exception::class.java) {
            runBlocking { repository.restore(created.bytes, password, useRecoveryCode = false) }
        }
        assertTrue(db.statDao().allForBackup().any { it.id == "keep" })
        assertTrue(db.courseDao().forAccount("a1").any { it.remoteId == "c1" })
    }

    private class FakeSessions : SessionStore {
        val files = mutableMapOf<String, List<String>>()
        override suspend fun save(accountId: String, cookies: List<String>) {
            files[accountId] = cookies
        }

        override suspend fun load(accountId: String): List<String> = files[accountId].orEmpty()
        override suspend fun delete(accountId: String) {
            files.remove(accountId)
        }

        override suspend fun clearAll() {
            files.clear()
        }
    }

    private class FakeSettings : SettingsStore {
        val state = MutableStateFlow(AppSettings())
        val active = MutableStateFlow<String?>("a1")
        override val settings: Flow<AppSettings> = state
        override val activeAccountId: Flow<String?> = active
        override suspend fun update(settings: AppSettings) {
            state.value = settings
        }

        override suspend fun setActiveAccountId(accountId: String?) {
            active.value = accountId
        }
    }

    private class FakeReminders : ReminderMaintenance {
        var cancelled = false
        var rebuilt = false
        override suspend fun cancelAll() {
            cancelled = true
        }

        override suspend fun rebuildAll() {
            rebuilt = true
        }
    }
}
