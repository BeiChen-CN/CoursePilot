package app.coursepilot.android

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.coursepilot.database.CoursePilotDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        CoursePilotDatabase::class.java,
    )

    @Test
    fun migrate1To2KeepsAccountsAndAddsM5Tables() {
        helper.createDatabase(DB_NAME, 1).apply {
            execSQL(
                "INSERT INTO accounts (id, school_fid, upstream_uid, display_name, school_name, session_state, created_at) " +
                    "VALUES ('a1', '1000', 'u1', '旧账号', '学校', 'Active', 10)",
            )
            execSQL(
                "INSERT INTO courses (id, account_id, remote_id, type, name, cached_at) " +
                    "VALUES ('a1|101|201', 'a1', '101', 'course', '旧课程', 20)",
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(
            DB_NAME,
            2,
            true,
            CoursePilotDatabase.MIGRATION_1_2,
        )

        migrated.query("SELECT display_name, last_validated_at FROM accounts").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("旧账号", cursor.getString(0))
            assertTrue(cursor.isNull(1))
        }
        migrated.query("SELECT name, teacher, progress_percent, class_id FROM courses").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("旧课程", cursor.getString(0))
            assertTrue(cursor.isNull(1))
        }
        listOf("academic_items", "messages", "reminders", "stat_events").forEach { table ->
            migrated.query("SELECT COUNT(*) FROM $table").use { cursor ->
                assertTrue("missing table $table", cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }
        }
        migrated.close()
    }

    @Test
    fun migrate2To3AddsAttendancePayloadAndGuards() {
        helper.createDatabase(DB_NAME_V3, 2).apply {
            execSQL(
                "INSERT INTO accounts (id, school_fid, upstream_uid, display_name, school_name, session_state, created_at) " +
                    "VALUES ('a1', '1000', 'u1', '旧账号', '学校', 'Active', 10)",
            )
            execSQL(
                "INSERT INTO attendance_events (id, account_id, upstream_event_id, fingerprint, course_name, title, state, discovered_at, expires_at) " +
                    "VALUES ('e1', 'a1', 'act1', 'fp1', '旧课程', '旧签到', 'Succeeded', 20, NULL)",
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(
            DB_NAME_V3,
            3,
            true,
            CoursePilotDatabase.MIGRATION_2_3,
        )
        migrated.query(
            "SELECT kind, attempt, requery_attempts, confirmation_id FROM attendance_events WHERE id = 'e1'",
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Normal", cursor.getString(0))
            assertEquals(0, cursor.getInt(1))
            assertEquals(0, cursor.getInt(2))
            assertTrue(cursor.isNull(3))
        }
        migrated.close()
    }

    @Test
    fun migrate3To4AddsLearningTablesAndCpi() {
        helper.createDatabase("migration-test-v4.db", 3).apply {
            execSQL(
                "INSERT INTO courses (id, account_id, remote_id, type, name, cached_at) " +
                    "VALUES ('c1', 'a1', '101', 'course', '课程', 1)",
            )
            close()
        }
        val migrated = helper.runMigrationsAndValidate(
            "migration-test-v4.db",
            4,
            true,
            CoursePilotDatabase.MIGRATION_3_4,
        )
        migrated.query("SELECT cpi FROM courses WHERE id = 'c1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertTrue(cursor.isNull(0))
        }
        listOf("learning_tasks", "learning_runs", "learning_lock").forEach { table ->
            migrated.query("SELECT COUNT(*) FROM $table").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }
        }
        migrated.close()
    }

    private companion object {
        const val DB_NAME = "migration-test.db"
        const val DB_NAME_V3 = "migration-test-v3.db"
    }
}
