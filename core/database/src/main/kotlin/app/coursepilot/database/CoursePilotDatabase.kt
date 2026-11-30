package app.coursepilot.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        AccountEntity::class,
        CourseEntity::class,
        AcademicItemEntity::class,
        MessageEntity::class,
        ReminderEntity::class,
        StatEventEntity::class,
        AttendanceEventEntity::class,
        LearningTaskEntity::class,
        LearningRunEntity::class,
        LearningLockEntity::class,
    ],
    version = 4,
    exportSchema = true,
)
abstract class CoursePilotDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao
    abstract fun courseDao(): CourseDao
    abstract fun academicDao(): AcademicDao
    abstract fun messageDao(): MessageDao
    abstract fun reminderDao(): ReminderDao
    abstract fun attendanceDao(): AttendanceDao
    abstract fun learningDao(): LearningDao
    abstract fun statDao(): StatDao

    companion object {
        /**
         * M5 adds the account validation marker, course metadata, and the
         * academic/message/reminder/statistics tables. No existing row is
         * rewritten or dropped.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `cpi` TEXT")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `learning_tasks` (
                        `id` TEXT NOT NULL,
                        `account_id` TEXT NOT NULL,
                        `account_label` TEXT,
                        `course_remote_id` TEXT NOT NULL,
                        `course_name` TEXT NOT NULL,
                        `remote_id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `position` INTEGER NOT NULL,
                        `state` TEXT NOT NULL,
                        `progress_percent` INTEGER,
                        `duration_seconds` INTEGER,
                        `checkpoint_seconds` INTEGER NOT NULL,
                        `speed` REAL NOT NULL,
                        `blocked_reason` TEXT,
                        `error_message` TEXT,
                        `object_id` TEXT,
                        `job_id` TEXT,
                        `chapter_id` TEXT,
                        `enc` TEXT,
                        `clazz_id` TEXT,
                        `cpi` TEXT,
                        `other_info` TEXT,
                        `rt` REAL,
                        `att_duration` INTEGER,
                        `att_duration_enc` TEXT,
                        `video_face_enc` TEXT,
                        `jtoken` TEXT,
                        `created_at` INTEGER NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS " +
                        "`index_learning_tasks_account_id_course_remote_id_remote_id_type` " +
                        "ON `learning_tasks` (`account_id`, `course_remote_id`, `remote_id`, `type`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_learning_tasks_account_id_state` " +
                        "ON `learning_tasks` (`account_id`, `state`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_learning_tasks_position` " +
                        "ON `learning_tasks` (`position`)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `learning_runs` (
                        `id` TEXT NOT NULL,
                        `task_id` TEXT NOT NULL,
                        `account_id` TEXT NOT NULL,
                        `course_name` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `state` TEXT NOT NULL,
                        `elapsed_seconds` INTEGER NOT NULL,
                        `checkpoint_seconds` INTEGER NOT NULL,
                        `started_at` INTEGER NOT NULL,
                        `ended_at` INTEGER,
                        `reason` TEXT,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_learning_runs_task_id` " +
                        "ON `learning_runs` (`task_id`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_learning_runs_started_at` " +
                        "ON `learning_runs` (`started_at`)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `learning_lock` (
                        `id` INTEGER NOT NULL,
                        `running_task_id` TEXT,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `attendance_events` ADD COLUMN `course_remote_id` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `attendance_events` ADD COLUMN `class_id` TEXT")
                db.execSQL("ALTER TABLE `attendance_events` ADD COLUMN `account_label` TEXT")
                db.execSQL("ALTER TABLE `attendance_events` ADD COLUMN `kind` TEXT NOT NULL DEFAULT 'Normal'")
                db.execSQL("ALTER TABLE `attendance_events` ADD COLUMN `submitted_at` INTEGER")
                db.execSQL("ALTER TABLE `attendance_events` ADD COLUMN `result_message` TEXT")
                db.execSQL("ALTER TABLE `attendance_events` ADD COLUMN `latitude` REAL")
                db.execSQL("ALTER TABLE `attendance_events` ADD COLUMN `longitude` REAL")
                db.execSQL("ALTER TABLE `attendance_events` ADD COLUMN `accuracy` REAL")
                db.execSQL("ALTER TABLE `attendance_events` ADD COLUMN `address` TEXT")
                db.execSQL("ALTER TABLE `attendance_events` ADD COLUMN `photo_path` TEXT")
                db.execSQL("ALTER TABLE `attendance_events` ADD COLUMN `gesture` TEXT")
                db.execSQL("ALTER TABLE `attendance_events` ADD COLUMN `confirmation_id` TEXT")
                db.execSQL("ALTER TABLE `attendance_events` ADD COLUMN `attempt` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `attendance_events` ADD COLUMN `requery_attempts` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `attendance_events` ADD COLUMN `delivery_key` TEXT")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS " +
                        "`index_attendance_events_account_id_fingerprint` " +
                        "ON `attendance_events` (`account_id`, `fingerprint`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_attendance_events_account_id_state` " +
                        "ON `attendance_events` (`account_id`, `state`)",
                )
            }
        }

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `accounts` ADD COLUMN `last_validated_at` INTEGER")
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `teacher` TEXT")
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `progress_percent` INTEGER")
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `class_id` TEXT")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `academic_items` (
                        `id` TEXT NOT NULL,
                        `account_id` TEXT NOT NULL,
                        `course_remote_id` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `remote_id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `subtitle` TEXT,
                        `due_at` INTEGER,
                        `submitted` INTEGER NOT NULL,
                        `starts_at` INTEGER,
                        `duration_minutes` INTEGER,
                        `completed` INTEGER NOT NULL,
                        `progress_percent` INTEGER,
                        `score` TEXT,
                        `weight` TEXT,
                        `author` TEXT,
                        `replies` INTEGER,
                        `size_label` TEXT,
                        `cached_at` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS " +
                        "`index_academic_items_account_id_course_remote_id_type_remote_id` " +
                        "ON `academic_items` (`account_id`, `course_remote_id`, `type`, `remote_id`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_academic_items_account_id` " +
                        "ON `academic_items` (`account_id`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_academic_items_due_at` " +
                        "ON `academic_items` (`due_at`)",
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `messages` (
                        `id` TEXT NOT NULL,
                        `delivery_key` TEXT NOT NULL,
                        `account_id` TEXT,
                        `account_label` TEXT,
                        `type` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `body` TEXT NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        `read` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_messages_delivery_key` " +
                        "ON `messages` (`delivery_key`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_messages_account_id` " +
                        "ON `messages` (`account_id`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_messages_created_at` " +
                        "ON `messages` (`created_at`)",
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `reminders` (
                        `id` TEXT NOT NULL,
                        `account_id` TEXT NOT NULL,
                        `item_key` TEXT NOT NULL,
                        `due_version` INTEGER NOT NULL,
                        `offset_minutes` INTEGER NOT NULL,
                        `trigger_at` INTEGER NOT NULL,
                        `due_at` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `scheduled_at` INTEGER NOT NULL,
                        `state` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS " +
                        "`index_reminders_item_key_due_version_offset_minutes` " +
                        "ON `reminders` (`item_key`, `due_version`, `offset_minutes`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_reminders_account_id` " +
                        "ON `reminders` (`account_id`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_reminders_trigger_at` " +
                        "ON `reminders` (`trigger_at`)",
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `stat_events` (
                        `id` TEXT NOT NULL,
                        `account_id` TEXT,
                        `kind` TEXT NOT NULL,
                        `value` INTEGER NOT NULL,
                        `occurred_at` INTEGER NOT NULL,
                        `dedupe_key` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_stat_events_dedupe_key` " +
                        "ON `stat_events` (`dedupe_key`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_stat_events_account_id` " +
                        "ON `stat_events` (`account_id`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_stat_events_occurred_at` " +
                        "ON `stat_events` (`occurred_at`)",
                )
            }
        }
    }
}
