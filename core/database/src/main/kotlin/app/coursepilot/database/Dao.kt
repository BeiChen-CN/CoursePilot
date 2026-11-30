package app.coursepilot.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts ORDER BY created_at")
    fun observeAll(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts WHERE id = :id")
    fun observeById(id: String): Flow<AccountEntity?>

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun byId(id: String): AccountEntity?

    @Query("SELECT * FROM accounts ORDER BY created_at")
    suspend fun all(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE school_fid = :schoolFid AND upstream_uid = :upstreamUid")
    suspend fun byKey(schoolFid: String, upstreamUid: String): AccountEntity?

    @Query("SELECT COUNT(*) FROM accounts")
    suspend fun count(): Int

    @Upsert
    suspend fun upsert(account: AccountEntity)

    @Query("UPDATE accounts SET session_state = :state, last_validated_at = :validatedAt WHERE id = :id")
    suspend fun updateSession(id: String, state: String, validatedAt: Long?)

    @Query("DELETE FROM accounts WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM accounts")
    suspend fun deleteAll()
}

@Dao
interface CourseDao {
    @Query("SELECT * FROM courses WHERE account_id = :accountId AND type = 'course' ORDER BY name")
    fun observeForAccount(accountId: String): Flow<List<CourseEntity>>

    @Query("SELECT * FROM courses WHERE account_id = :accountId AND type = 'course' ORDER BY name")
    suspend fun forAccount(accountId: String): List<CourseEntity>

    @Query("SELECT MAX(cached_at) FROM courses WHERE account_id = :accountId AND type = 'course'")
    suspend fun cachedAt(accountId: String): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(courses: List<CourseEntity>)

    @Query("DELETE FROM courses WHERE account_id = :accountId")
    suspend fun deleteForAccount(accountId: String)

    @Query("DELETE FROM courses WHERE account_id = :accountId AND remote_id = :remoteId AND type = :type")
    suspend fun delete(accountId: String, remoteId: String, type: String)

    @Query("SELECT * FROM courses")
    suspend fun allForBackup(): List<CourseEntity>

    @Query("DELETE FROM courses")
    suspend fun deleteAll()
}

@Dao
interface AcademicDao {
    @Query("SELECT * FROM academic_items WHERE account_id = :accountId AND course_remote_id = :courseRemoteId ORDER BY type, title")
    fun observeForCourse(accountId: String, courseRemoteId: String): Flow<List<AcademicItemEntity>>

    @Query("SELECT * FROM academic_items WHERE account_id = :accountId ORDER BY due_at")
    fun observeForAccount(accountId: String): Flow<List<AcademicItemEntity>>

    @Query("SELECT * FROM academic_items WHERE due_at IS NOT NULL ORDER BY due_at")
    suspend fun allWithDueDate(): List<AcademicItemEntity>

    @Query("SELECT * FROM academic_items WHERE due_at IS NOT NULL AND account_id = :accountId ORDER BY due_at")
    suspend fun withDueDate(accountId: String): List<AcademicItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<AcademicItemEntity>)

    @Query("DELETE FROM academic_items WHERE account_id = :accountId AND course_remote_id = :courseRemoteId AND type = :type")
    suspend fun deleteCategory(accountId: String, courseRemoteId: String, type: String)

    @Query("DELETE FROM academic_items WHERE account_id = :accountId")
    suspend fun deleteForAccount(accountId: String)

    @Query("DELETE FROM academic_items WHERE account_id = :accountId AND course_remote_id = :courseRemoteId")
    suspend fun deleteForCourse(accountId: String, courseRemoteId: String)

    @Query("SELECT * FROM academic_items")
    suspend fun allForBackup(): List<AcademicItemEntity>

    @Query("DELETE FROM academic_items")
    suspend fun deleteAll()
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages ORDER BY created_at DESC")
    fun observeAll(): Flow<List<MessageEntity>>

    @Query("SELECT COUNT(*) FROM messages WHERE read = 0")
    fun observeUnreadCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(message: MessageEntity): Long

    @Query("UPDATE messages SET read = 1 WHERE id = :id")
    suspend fun markRead(id: String)

    @Query("UPDATE messages SET read = 1 WHERE read = 0")
    suspend fun markAllRead()

    @Query("DELETE FROM messages WHERE created_at < :cutoff")
    suspend fun deleteOlderThan(cutoff: Long)

    @Query("DELETE FROM messages WHERE account_id = :accountId")
    suspend fun deleteForAccount(accountId: String)

    @Query("SELECT * FROM messages")
    suspend fun allForBackup(): List<MessageEntity>

    @Query("DELETE FROM messages")
    suspend fun deleteAll()
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders WHERE item_key = :itemKey")
    suspend fun forItem(itemKey: String): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE id = :id")
    suspend fun byId(id: String): ReminderEntity?

    @Query("SELECT * FROM reminders ORDER BY trigger_at")
    fun observeAll(): Flow<List<ReminderEntity>>

    @Query("SELECT COUNT(*) FROM reminders WHERE state = 'scheduled' AND trigger_at > :now")
    fun observePendingCount(now: Long): Flow<Int>

    @Query("SELECT * FROM reminders")
    suspend fun all(): List<ReminderEntity>

    @Upsert
    suspend fun upsert(reminder: ReminderEntity)

    @Query("DELETE FROM reminders WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM reminders WHERE id IN (:ids)")
    suspend fun deleteAll(ids: List<String>)

    @Query("DELETE FROM reminders WHERE account_id = :accountId")
    suspend fun deleteForAccount(accountId: String)

    @Query("UPDATE reminders SET state = :state WHERE id = :id")
    suspend fun updateState(id: String, state: String)
}

@Dao
interface LearningDao {
    @Query("SELECT * FROM learning_tasks ORDER BY position ASC, created_at ASC")
    fun observeAll(): Flow<List<LearningTaskEntity>>

    @Query("SELECT * FROM learning_tasks WHERE account_id = :accountId ORDER BY position ASC")
    fun observeForAccount(accountId: String): Flow<List<LearningTaskEntity>>

    @Query("SELECT * FROM learning_tasks WHERE id = :id")
    suspend fun byId(id: String): LearningTaskEntity?

    @Query("SELECT * FROM learning_tasks WHERE id = :id")
    fun observeById(id: String): Flow<LearningTaskEntity?>

    @Query("SELECT * FROM learning_tasks WHERE state = :state ORDER BY position ASC")
    suspend fun byState(state: String): List<LearningTaskEntity>

    @Query("SELECT * FROM learning_tasks WHERE state = 'Running' LIMIT 1")
    suspend fun running(): LearningTaskEntity?

    @Query("SELECT COALESCE(MAX(position), -1) FROM learning_tasks WHERE state IN ('Queued','Paused','Blocked')")
    suspend fun maxPendingPosition(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(task: LearningTaskEntity): Long

    @Query("UPDATE learning_tasks SET state = :state, updated_at = :now, blocked_reason = :reason, error_message = :error WHERE id = :id")
    suspend fun updateState(
        id: String,
        state: String,
        now: Long,
        reason: String? = null,
        error: String? = null,
    )

    @Query(
        """
        UPDATE learning_tasks SET
            checkpoint_seconds = :checkpoint,
            progress_percent = :progress,
            speed = :speed,
            updated_at = :now
        WHERE id = :id
        """,
    )
    suspend fun updateProgress(
        id: String,
        checkpoint: Int,
        progress: Int?,
        speed: Float,
        now: Long,
    )

    @Query("UPDATE learning_tasks SET position = :position, updated_at = :now WHERE id = :id")
    suspend fun updatePosition(id: String, position: Int, now: Long)

    @Query("SELECT * FROM learning_tasks ORDER BY position ASC, created_at ASC")
    suspend fun all(): List<LearningTaskEntity>

    @Query("DELETE FROM learning_tasks WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM learning_tasks WHERE account_id = :accountId")
    suspend fun deleteForAccount(accountId: String)

    @Query("DELETE FROM learning_runs WHERE account_id = :accountId")
    suspend fun deleteRunsForAccount(accountId: String)

    @Query("SELECT * FROM learning_lock WHERE id = 1")
    suspend fun lock(): LearningLockEntity?

    @Upsert
    suspend fun upsertLock(lock: LearningLockEntity)

    @Query("UPDATE learning_lock SET running_task_id = NULL, updated_at = :now WHERE id = 1")
    suspend fun clearLock(now: Long)

    @Insert
    suspend fun insertRun(run: LearningRunEntity)

    @Query("SELECT * FROM learning_runs ORDER BY started_at DESC LIMIT 200")
    fun observeRuns(): Flow<List<LearningRunEntity>>

    @Query("SELECT * FROM learning_runs")
    suspend fun allRunsForBackup(): List<LearningRunEntity>

    @Query("DELETE FROM learning_tasks")
    suspend fun deleteAllTasks()

    @Query("DELETE FROM learning_runs")
    suspend fun deleteAllRuns()

    @Query("SELECT id FROM learning_runs WHERE task_id = :taskId AND ended_at IS NULL ORDER BY started_at DESC LIMIT 1")
    suspend fun openRunId(taskId: String): String?

    @Query("SELECT started_at FROM learning_runs WHERE id = :id")
    suspend fun runStartedAt(id: String): Long?

    @Query("UPDATE learning_runs SET state = :state, elapsed_seconds = :elapsed, checkpoint_seconds = :checkpoint, ended_at = :endedAt, reason = :reason WHERE id = :id")
    suspend fun updateRun(
        id: String,
        state: String,
        elapsed: Int,
        checkpoint: Int,
        endedAt: Long,
        reason: String?,
    )
}

@Dao
interface AttendanceDao {
    @Query("SELECT * FROM attendance_events ORDER BY discovered_at DESC")
    fun observeAll(): Flow<List<AttendanceEventEntity>>

    @Query("SELECT * FROM attendance_events WHERE account_id = :accountId ORDER BY discovered_at DESC")
    fun observeForAccount(accountId: String): Flow<List<AttendanceEventEntity>>

    @Query("SELECT * FROM attendance_events WHERE id = :id")
    fun observeById(id: String): Flow<AttendanceEventEntity?>

    @Query("SELECT * FROM attendance_events WHERE id = :id")
    suspend fun byId(id: String): AttendanceEventEntity?

    @Query("SELECT COUNT(*) FROM attendance_events WHERE state = :state")
    fun observeCountByState(state: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM attendance_events")
    fun observeTotalCount(): Flow<Int>

    @Query("SELECT * FROM attendance_events WHERE account_id = :accountId AND upstream_event_id = :upstreamId")
    suspend fun byUpstream(accountId: String, upstreamId: String): AttendanceEventEntity?

    @Query("SELECT * FROM attendance_events WHERE account_id = :accountId AND fingerprint = :fingerprint")
    suspend fun byFingerprint(accountId: String, fingerprint: String): AttendanceEventEntity?

    @Query("SELECT * FROM attendance_events WHERE state = 'Submitting'")
    suspend fun submitting(): List<AttendanceEventEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(events: List<AttendanceEventEntity>): List<Long>

    /**
     * Single-statement claim: the account, open state, and expiry are checked
     * in the same UPDATE, so a double click or a racing service cannot create
     * two submissions.
     */
    @Query(
        """
        UPDATE attendance_events SET
            state = 'Submitting',
            confirmation_id = :confirmationId,
            attempt = attempt + 1,
            requery_attempts = 0,
            submitted_at = :now,
            result_message = NULL,
            latitude = :latitude,
            longitude = :longitude,
            accuracy = :accuracy,
            address = :address,
            photo_path = :photoPath,
            gesture = :gesture
        WHERE id = :id AND account_id = :accountId
            AND state IN ('Discovered', 'AwaitingConfirmation', 'Failed')
            AND (expires_at IS NULL OR expires_at > :now)
        """,
    )
    suspend fun claim(
        id: String,
        accountId: String,
        confirmationId: String,
        now: Long,
        latitude: Double?,
        longitude: Double?,
        accuracy: Float?,
        address: String?,
        photoPath: String?,
        gesture: String?,
    ): Int

    @Query(
        """
        UPDATE attendance_events SET state = :state, result_message = :message, submitted_at = :now
        WHERE id = :id AND confirmation_id = :confirmationId AND state = 'Submitting'
        """,
    )
    suspend fun complete(
        id: String,
        confirmationId: String,
        state: String,
        message: String?,
        now: Long,
    ): Int

    @Query(
        """
        UPDATE attendance_events SET state = 'Unknown', result_message = :message
        WHERE id = :id AND confirmation_id = :confirmationId AND state = 'Submitting'
        """,
    )
    suspend fun markUnknown(id: String, confirmationId: String, message: String?): Int

    @Query(
        """
        UPDATE attendance_events
        SET state = 'Unknown',
            result_message = '提交过程中应用中断，需重新查询上游状态'
        WHERE state = 'Submitting'
        """,
    )
    suspend fun recoverInterrupted(): Int

    @Query(
        """
        UPDATE attendance_events SET
            state = :state,
            result_message = :message,
            confirmation_id = NULL,
            requery_attempts = requery_attempts + 1
        WHERE id = :id AND state = 'Unknown'
        """,
    )
    suspend fun resolveUnknown(id: String, state: String, message: String?): Int

    @Query(
        """
        UPDATE attendance_events SET requery_attempts = requery_attempts + 1, result_message = :message
        WHERE id = :id AND state = 'Unknown'
        """,
    )
    suspend fun recordRequeryFailure(id: String, message: String): Int

    @Query(
        """
        UPDATE attendance_events SET state = 'Expired'
        WHERE state IN ('Discovered', 'AwaitingConfirmation')
            AND expires_at IS NOT NULL AND expires_at <= :now
        """,
    )
    suspend fun expireDue(now: Long): Int

    @Query("DELETE FROM attendance_events WHERE account_id = :accountId")
    suspend fun deleteForAccount(accountId: String)

    @Query("SELECT * FROM attendance_events")
    suspend fun allForBackup(): List<AttendanceEventEntity>

    @Query("DELETE FROM attendance_events")
    suspend fun deleteAll()
}

@Dao
interface StatDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(event: StatEventEntity): Long

    @Query("SELECT COALESCE(SUM(value), 0) FROM stat_events WHERE kind = :kind AND occurred_at >= :since")
    fun observeSum(kind: String, since: Long): Flow<Long>

    @Query("SELECT COALESCE(SUM(value), 0) FROM stat_events WHERE kind = :kind AND occurred_at >= :since")
    suspend fun sumSince(kind: String, since: Long): Long

    @Query("SELECT kind, COUNT(*) AS count FROM stat_events WHERE kind LIKE 'failure.%' AND occurred_at >= :since GROUP BY kind")
    fun observeFailures(since: Long): Flow<List<FailureCount>>

    @Query("SELECT MAX(occurred_at) FROM stat_events WHERE account_id = :accountId AND kind = 'course_sync'")
    fun observeLastSync(accountId: String): Flow<Long?>

    @Query("DELETE FROM stat_events WHERE occurred_at < :cutoff")
    suspend fun deleteOlderThan(cutoff: Long)

    @Query("DELETE FROM stat_events WHERE account_id = :accountId")
    suspend fun deleteForAccount(accountId: String)

    @Query("SELECT * FROM stat_events")
    suspend fun allForBackup(): List<StatEventEntity>

    @Query("DELETE FROM stat_events")
    suspend fun deleteAll()
}

data class FailureCount(
    val kind: String,
    val count: Int,
)
