package app.coursepilot.android.data.attendance

import app.coursepilot.database.AttendanceEventEntity
import app.coursepilot.model.AttendanceClaim
import app.coursepilot.model.AttendanceEvent
import app.coursepilot.model.AttendanceKind
import app.coursepilot.model.AttendancePayload
import app.coursepilot.model.AttendanceState

internal fun AttendanceEventEntity.state(): AttendanceState =
    AttendanceState.entries.firstOrNull { it.name == state } ?: AttendanceState.Discovered

internal fun AttendanceEventEntity.kind(): AttendanceKind =
    AttendanceKind.entries.firstOrNull { it.name == kind } ?: AttendanceKind.Normal

internal fun AttendanceEventEntity.toModel(): AttendanceEvent = AttendanceEvent(
    id = id,
    accountId = accountId,
    accountLabel = accountLabel,
    upstreamEventId = upstreamEventId,
    fingerprint = fingerprint,
    courseRemoteId = courseRemoteId,
    classId = classId,
    courseName = courseName,
    title = title,
    kind = kind(),
    state = state(),
    discoveredAt = discoveredAt,
    expiresAt = expiresAt,
    submittedAt = submittedAt,
    resultMessage = resultMessage,
    payload = payload(),
    attempt = attempt,
)

internal fun AttendanceEventEntity.payload(): AttendancePayload? = when (kind()) {
    AttendanceKind.Normal -> AttendancePayload.Normal
    AttendanceKind.SignOut -> AttendancePayload.SignOut
    AttendanceKind.Code -> null
    AttendanceKind.Location -> {
        val lat = latitude
        val lon = longitude
        if (lat != null && lon != null) {
            AttendancePayload.Location(lat, lon, accuracy, address)
        } else {
            null
        }
    }
    AttendanceKind.Photo -> photoPath?.let { AttendancePayload.Photo(it) }
    AttendanceKind.Gesture -> gesture?.let { AttendancePayload.Gesture(it) }
    AttendanceKind.Qr -> null
}

internal fun AttendanceEventEntity.toClaim(): AttendanceClaim = AttendanceClaim(
    eventId = id,
    accountId = accountId,
    confirmationId = confirmationId.orEmpty(),
    attempt = attempt,
    kind = kind(),
    payload = payload() ?: AttendancePayload.Normal,
    upstreamEventId = upstreamEventId,
    fingerprint = fingerprint,
    courseRemoteId = courseRemoteId,
    classId = classId,
    title = title,
    expiresAt = expiresAt,
    submittedAt = submittedAt ?: System.currentTimeMillis(),
)

internal data class PayloadColumns(
    val latitude: Double? = null,
    val longitude: Double? = null,
    val accuracy: Float? = null,
    val address: String? = null,
    val photoPath: String? = null,
    val gesture: String? = null,
)

internal fun AttendancePayload.columns(): PayloadColumns = when (this) {
    AttendancePayload.Normal, AttendancePayload.SignOut -> PayloadColumns()
    is AttendancePayload.Code -> PayloadColumns()
    is AttendancePayload.Location -> PayloadColumns(
        latitude = latitude,
        longitude = longitude,
        accuracy = accuracyMeters,
        address = address,
    )
    is AttendancePayload.Photo -> PayloadColumns(photoPath = path)
    is AttendancePayload.Gesture -> PayloadColumns(gesture = pattern)
    is AttendancePayload.Qr -> PayloadColumns()
}
