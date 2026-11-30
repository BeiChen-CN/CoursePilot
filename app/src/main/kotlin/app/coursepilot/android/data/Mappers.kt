package app.coursepilot.android.data

import app.coursepilot.database.AcademicItemEntity
import app.coursepilot.database.AccountEntity
import app.coursepilot.database.CourseEntity
import app.coursepilot.database.MessageEntity
import app.coursepilot.database.ReminderEntity
import app.coursepilot.database.StatEventEntity
import app.coursepilot.model.AcademicItem
import app.coursepilot.model.AcademicItemType
import app.coursepilot.model.Account
import app.coursepilot.model.AppMessage
import app.coursepilot.model.Course
import app.coursepilot.model.MessageType
import app.coursepilot.model.SessionState

internal fun AccountEntity.toModel(): Account = Account(
    id = id,
    schoolFid = schoolFid,
    upstreamUid = upstreamUid,
    displayName = displayName,
    schoolName = schoolName,
    sessionState = SessionState.entries.firstOrNull { it.name == sessionState } ?: SessionState.Active,
    createdAt = createdAt,
)

internal fun CourseEntity.toModel(): Course = Course(
    remoteId = remoteId,
    name = name,
    teacher = teacher,
    progressPercent = progressPercent,
    classId = classId,
    cpi = cpi,
)

internal fun AcademicItemEntity.toModel(): AcademicItem = AcademicItem(
    id = id,
    accountId = accountId,
    courseRemoteId = courseRemoteId,
    type = AcademicItemType.entries.firstOrNull { it.name == type } ?: AcademicItemType.Material,
    remoteId = remoteId,
    title = title,
    subtitle = subtitle,
    dueAt = dueAt,
    submitted = submitted,
    startsAt = startsAt,
    durationMinutes = durationMinutes,
    completed = completed,
    progressPercent = progressPercent,
    score = score,
    weight = weight,
    author = author,
    replies = replies,
    sizeLabel = sizeLabel,
    cachedAt = cachedAt,
)

internal fun AcademicItem.toEntity(): AcademicItemEntity = AcademicItemEntity(
    id = id,
    accountId = accountId,
    courseRemoteId = courseRemoteId,
    type = type.name,
    remoteId = remoteId,
    title = title,
    subtitle = subtitle,
    dueAt = dueAt,
    submitted = submitted,
    startsAt = startsAt,
    durationMinutes = durationMinutes,
    completed = completed,
    progressPercent = progressPercent,
    score = score,
    weight = weight,
    author = author,
    replies = replies,
    sizeLabel = sizeLabel,
    cachedAt = cachedAt,
)

internal fun MessageEntity.toModel(): AppMessage = AppMessage(
    id = id,
    deliveryKey = deliveryKey,
    accountId = accountId,
    accountLabel = accountLabel,
    type = MessageType.entries.firstOrNull { it.name == type } ?: MessageType.Service,
    title = title,
    body = body,
    createdAt = createdAt,
    read = read,
)

internal fun ReminderEntity.toPlanned(): app.coursepilot.model.PlannedReminder =
    app.coursepilot.model.PlannedReminder(
        id = id,
        accountId = accountId,
        itemKey = itemKey,
        dueVersion = dueVersion,
        offsetMinutes = offsetMinutes,
        triggerAt = triggerAt,
        dueAt = dueAt,
        title = title,
    )

internal fun StatEventEntity.isFailure(): Boolean = kind.startsWith("failure.")
