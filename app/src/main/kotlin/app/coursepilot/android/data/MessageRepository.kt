package app.coursepilot.android.data

import app.coursepilot.database.CoursePilotDatabase
import app.coursepilot.database.MessageEntity
import app.coursepilot.model.AppMessage
import app.coursepilot.model.MessageType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

class MessageRepository(private val db: CoursePilotDatabase) {

    fun observeAll(): Flow<List<AppMessage>> = db.messageDao().observeAll().map { rows ->
        rows.map { it.toModel() }
    }

    fun observeUnreadCount(): Flow<Int> = db.messageDao().observeUnreadCount()

    /**
     * Idempotent insert. The delivery key is the dedupe identity, so a retry
     * after a crash or a repeated sync cannot create a second visible message.
     */
    suspend fun post(
        deliveryKey: String,
        type: MessageType,
        title: String,
        body: String,
        accountId: String? = null,
        accountLabel: String? = null,
        createdAt: Long = System.currentTimeMillis(),
    ): Boolean {
        val row = MessageEntity(
            id = UUID.randomUUID().toString(),
            deliveryKey = deliveryKey,
            accountId = accountId,
            accountLabel = accountLabel,
            type = type.name,
            title = title,
            body = body,
            createdAt = createdAt,
            read = false,
        )
        return db.messageDao().insert(row) != -1L
    }

    suspend fun markRead(id: String) = db.messageDao().markRead(id)

    suspend fun markAllRead() = db.messageDao().markAllRead()

    suspend fun prune(now: Long = System.currentTimeMillis()) {
        db.messageDao().deleteOlderThan(now - RETENTION_MS)
    }

    suspend fun deleteForAccount(accountId: String) = db.messageDao().deleteForAccount(accountId)

    private companion object {
        const val RETENTION_MS = 90L * 24L * 60L * 60L * 1000L
    }
}
