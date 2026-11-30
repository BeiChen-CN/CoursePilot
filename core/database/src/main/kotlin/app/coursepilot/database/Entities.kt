package app.coursepilot.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "accounts",
    indices = [Index(value = ["school_fid", "upstream_uid"], unique = true)],
)
data class AccountEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "school_fid") val schoolFid: String,
    @ColumnInfo(name = "upstream_uid") val upstreamUid: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "school_name") val schoolName: String,
    @ColumnInfo(name = "session_state") val sessionState: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "last_validated_at") val lastValidatedAt: Long? = null,
)

@Entity(
    tableName = "courses",
    indices = [Index(value = ["account_id", "remote_id", "type"], unique = true)],
)
data class CourseEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "account_id") val accountId: String,
    @ColumnInfo(name = "remote_id") val remoteId: String,
    val type: String,
    val name: String,
    val teacher: String? = null,
    @ColumnInfo(name = "progress_percent") val progressPercent: Int? = null,
    @ColumnInfo(name = "class_id") val classId: String? = null,
    val cpi: String? = null,
    @ColumnInfo(name = "cached_at") val cachedAt: Long,
)

@Entity(
    tableName = "academic_items",
    indices = [
        Index(value = ["account_id", "course_remote_id", "type", "remote_id"], unique = true),
        Index(value = ["account_id"]),
        Index(value = ["due_at"]),
    ],
)
data class AcademicItemEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "account_id") val accountId: String,
    @ColumnInfo(name = "course_remote_id") val courseRemoteId: String,
    val type: String,
    @ColumnInfo(name = "remote_id") val remoteId: String,
    val title: String,
    val subtitle: String? = null,
    @ColumnInfo(name = "due_at") val dueAt: Long? = null,
    val submitted: Boolean = false,
    @ColumnInfo(name = "starts_at") val startsAt: Long? = null,
    @ColumnInfo(name = "duration_minutes") val durationMinutes: Int? = null,
    val completed: Boolean = false,
    @ColumnInfo(name = "progress_percent") val progressPercent: Int? = null,
    val score: String? = null,
    val weight: String? = null,
    val author: String? = null,
    val replies: Int? = null,
    @ColumnInfo(name = "size_label") val sizeLabel: String? = null,
    @ColumnInfo(name = "cached_at") val cachedAt: Long,
)

@Entity(
    tableName = "messages",
    indices = [
        Index(value = ["delivery_key"], unique = true),
        Index(value = ["account_id"]),
        Index(value = ["created_at"]),
    ],
)
data class MessageEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "delivery_key") val deliveryKey: String,
    @ColumnInfo(name = "account_id") val accountId: String? = null,
    @ColumnInfo(name = "account_label") val accountLabel: String? = null,
    val type: String,
    val title: String,
    val body: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    val read: Boolean = false,
)

@Entity(
    tableName = "reminders",
    indices = [
        Index(value = ["item_key", "due_version", "offset_minutes"], unique = true),
        Index(value = ["account_id"]),
        Index(value = ["trigger_at"]),
    ],
)
data class ReminderEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "account_id") val accountId: String,
    @ColumnInfo(name = "item_key") val itemKey: String,
    @ColumnInfo(name = "due_version") val dueVersion: Long,
    @ColumnInfo(name = "offset_minutes") val offsetMinutes: Int,
    @ColumnInfo(name = "trigger_at") val triggerAt: Long,
    @ColumnInfo(name = "due_at") val dueAt: Long,
    val title: String,
    @ColumnInfo(name = "scheduled_at") val scheduledAt: Long,
    val state: String,
)

@Entity(
    tableName = "stat_events",
    indices = [
        Index(value = ["dedupe_key"], unique = true),
        Index(value = ["account_id"]),
        Index(value = ["occurred_at"]),
    ],
)
data class StatEventEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "account_id") val accountId: String? = null,
    val kind: String,
    val value: Long,
    @ColumnInfo(name = "occurred_at") val occurredAt: Long,
    @ColumnInfo(name = "dedupe_key") val dedupeKey: String,
)

@Entity(
    tableName = "learning_tasks",
    indices = [
        Index(value = ["account_id", "course_remote_id", "remote_id", "type"], unique = true),
        Index(value = ["account_id", "state"]),
        Index(value = ["position"]),
    ],
)
data class LearningTaskEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "account_id") val accountId: String,
    @ColumnInfo(name = "account_label") val accountLabel: String? = null,
    @ColumnInfo(name = "course_remote_id") val courseRemoteId: String,
    @ColumnInfo(name = "course_name") val courseName: String,
    @ColumnInfo(name = "remote_id") val remoteId: String,
    val title: String,
    val type: String,
    val position: Int,
    val state: String,
    @ColumnInfo(name = "progress_percent") val progressPercent: Int? = null,
    @ColumnInfo(name = "duration_seconds") val durationSeconds: Int? = null,
    @ColumnInfo(name = "checkpoint_seconds") val checkpointSeconds: Int = 0,
    val speed: Float = 1f,
    @ColumnInfo(name = "blocked_reason") val blockedReason: String? = null,
    @ColumnInfo(name = "error_message") val errorMessage: String? = null,
    @ColumnInfo(name = "object_id") val objectId: String? = null,
    @ColumnInfo(name = "job_id") val jobId: String? = null,
    @ColumnInfo(name = "chapter_id") val chapterId: String? = null,
    val enc: String? = null,
    @ColumnInfo(name = "clazz_id") val clazzId: String? = null,
    val cpi: String? = null,
    @ColumnInfo(name = "other_info") val otherInfo: String? = null,
    val rt: Float? = null,
    @ColumnInfo(name = "att_duration") val attDuration: Int? = null,
    @ColumnInfo(name = "att_duration_enc") val attDurationEnc: String? = null,
    @ColumnInfo(name = "video_face_enc") val videoFaceEnc: String? = null,
    val jtoken: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Entity(
    tableName = "learning_runs",
    indices = [Index(value = ["task_id"]), Index(value = ["started_at"])],
)
data class LearningRunEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "task_id") val taskId: String,
    @ColumnInfo(name = "account_id") val accountId: String,
    @ColumnInfo(name = "course_name") val courseName: String,
    val title: String,
    val type: String,
    val state: String,
    @ColumnInfo(name = "elapsed_seconds") val elapsedSeconds: Int,
    @ColumnInfo(name = "checkpoint_seconds") val checkpointSeconds: Int,
    @ColumnInfo(name = "started_at") val startedAt: Long,
    @ColumnInfo(name = "ended_at") val endedAt: Long?,
    val reason: String? = null,
)

@Entity(tableName = "learning_lock")
data class LearningLockEntity(
    @PrimaryKey val id: Int = 1,
    @ColumnInfo(name = "running_task_id") val runningTaskId: String? = null,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Entity(
    tableName = "attendance_events",
    indices = [
        Index(value = ["account_id", "upstream_event_id"], unique = true),
        Index(value = ["account_id", "fingerprint"], unique = true),
        Index(value = ["account_id", "state"]),
    ],
)
data class AttendanceEventEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "account_id") val accountId: String,
    @ColumnInfo(name = "upstream_event_id") val upstreamEventId: String?,
    val fingerprint: String,
    @ColumnInfo(name = "course_remote_id") val courseRemoteId: String = "",
    @ColumnInfo(name = "class_id") val classId: String? = null,
    @ColumnInfo(name = "account_label") val accountLabel: String? = null,
    @ColumnInfo(name = "course_name") val courseName: String,
    val title: String,
    val kind: String = "Normal",
    val state: String,
    @ColumnInfo(name = "discovered_at") val discoveredAt: Long,
    @ColumnInfo(name = "expires_at") val expiresAt: Long?,
    @ColumnInfo(name = "submitted_at") val submittedAt: Long? = null,
    @ColumnInfo(name = "result_message") val resultMessage: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val accuracy: Float? = null,
    val address: String? = null,
    @ColumnInfo(name = "photo_path") val photoPath: String? = null,
    val gesture: String? = null,
    @ColumnInfo(name = "confirmation_id") val confirmationId: String? = null,
    val attempt: Int = 0,
    @ColumnInfo(name = "requery_attempts") val requeryAttempts: Int = 0,
    @ColumnInfo(name = "delivery_key") val deliveryKey: String? = null,
)
