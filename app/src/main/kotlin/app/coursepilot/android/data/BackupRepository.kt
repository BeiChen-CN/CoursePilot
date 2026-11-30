package app.coursepilot.android.data

import androidx.compose.ui.graphics.Color
import androidx.room.withTransaction
import app.coursepilot.android.ui.AppSettings
import app.coursepilot.android.ui.AutomationSettings
import app.coursepilot.android.ui.BarStyle
import app.coursepilot.android.ui.MotionLevel
import app.coursepilot.android.ui.NotificationSettings
import app.coursepilot.android.ui.ThemeMode
import app.coursepilot.database.AcademicItemEntity
import app.coursepilot.database.AccountEntity
import app.coursepilot.database.AttendanceEventEntity
import app.coursepilot.database.CourseEntity
import app.coursepilot.database.CoursePilotDatabase
import app.coursepilot.database.LearningRunEntity
import app.coursepilot.database.LearningTaskEntity
import app.coursepilot.database.MessageEntity
import app.coursepilot.database.StatEventEntity
import app.coursepilot.design.GlassStyle
import app.coursepilot.security.BackupCreation
import app.coursepilot.security.BackupCrypto
import app.coursepilot.security.BackupPreview
import app.coursepilot.security.SessionStore
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

data class BackupCounts(
    val accounts: Int,
    val courses: Int,
    val tasks: Int,
    val messages: Int,
    val attendance: Int,
    val stats: Int,
)

data class RestorePreview(
    val envelope: BackupPreview,
    val counts: BackupCounts,
)

class BackupRepository(
    private val db: CoursePilotDatabase,
    private val settings: SettingsStore,
    private val sessions: SessionStore,
    private val reminders: ReminderMaintenance,
    private val crypto: BackupCrypto = BackupCrypto(),
) {
    suspend fun create(password: String): Pair<BackupCreation, BackupCounts> {
        val payload = buildPayload().toString().toByteArray()
        val created = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            crypto.create(password, payload)
        }
        return created to counts(payload)
    }

    fun preview(bytes: ByteArray): BackupPreview = crypto.preview(bytes)

    suspend fun previewRestore(
        bytes: ByteArray,
        password: String,
        useRecoveryCode: Boolean,
    ): RestorePreview {
        val payload = unlock(bytes, password, useRecoveryCode)
        val schema = JSONObject(payload.decodeToString()).optInt("schemaVersion", 0)
        require(schema in 1..DATABASE_SCHEMA) {
            "备份数据库版本 $schema 高于当前应用支持的版本"
        }
        return RestorePreview(crypto.preview(bytes), counts(payload))
    }

    suspend fun restore(
        bytes: ByteArray,
        password: String,
        useRecoveryCode: Boolean,
    ): BackupCounts {
        val payload = unlock(bytes, password, useRecoveryCode)
        val root = JSONObject(payload.decodeToString())
        val schema = root.optInt("schemaVersion", 0)
        require(schema in 1..DATABASE_SCHEMA) {
            "备份数据库版本 $schema 高于当前应用支持的版本"
        }
        val counts = counts(payload)
        val restoredAt = System.currentTimeMillis()
        db.withTransaction {
            db.learningDao().deleteAllRuns()
            db.learningDao().deleteAllTasks()
            db.learningDao().clearLock(System.currentTimeMillis())
            db.messageDao().deleteAll()
            db.attendanceDao().deleteAll()
            db.statDao().deleteAll()
            db.academicDao().deleteAll()
            db.courseDao().deleteAll()
            db.accountDao().deleteAll()

            root.optJSONArray("accounts")?.let { array ->
                for (index in 0 until array.length()) {
                    val obj = array.getJSONObject(index)
                    db.accountDao().upsert(
                        AccountEntity(
                            id = obj.getString("id"),
                            schoolFid = obj.optString("schoolFid"),
                            upstreamUid = obj.optString("upstreamUid"),
                            displayName = obj.optString("displayName"),
                            schoolName = obj.optString("schoolName"),
                            sessionState = "Missing",
                            createdAt = obj.optLong("createdAt"),
                            lastValidatedAt = null,
                        ),
                    )
                }
            }
            root.optJSONArray("courses")?.let { array ->
                val rows = mutableListOf<CourseEntity>()
                for (index in 0 until array.length()) {
                    val obj = array.getJSONObject(index)
                    rows += CourseEntity(
                        id = obj.getString("id"),
                        accountId = obj.getString("accountId"),
                        remoteId = obj.getString("remoteId"),
                        type = obj.optString("type", "course"),
                        name = obj.optString("name"),
                        teacher = obj.optStringOrNull("teacher"),
                        progressPercent = obj.optIntOrNull("progressPercent"),
                        classId = obj.optStringOrNull("classId"),
                        cpi = obj.optStringOrNull("cpi"),
                        cachedAt = obj.optLong("cachedAt"),
                    )
                }
                db.courseDao().insertAll(rows)
            }
            root.optJSONArray("academic")?.let { array ->
                val rows = mutableListOf<AcademicItemEntity>()
                for (index in 0 until array.length()) {
                    val obj = array.getJSONObject(index)
                    rows += AcademicItemEntity(
                        id = obj.getString("id"),
                        accountId = obj.getString("accountId"),
                        courseRemoteId = obj.getString("courseRemoteId"),
                        type = obj.optString("type"),
                        remoteId = obj.getString("remoteId"),
                        title = obj.optString("title"),
                        subtitle = obj.optStringOrNull("subtitle"),
                        dueAt = obj.optLongOrNull("dueAt"),
                        submitted = obj.optBoolean("submitted"),
                        startsAt = obj.optLongOrNull("startsAt"),
                        durationMinutes = obj.optIntOrNull("durationMinutes"),
                        completed = obj.optBoolean("completed"),
                        progressPercent = obj.optIntOrNull("progressPercent"),
                        score = obj.optStringOrNull("score"),
                        weight = obj.optStringOrNull("weight"),
                        author = obj.optStringOrNull("author"),
                        replies = obj.optIntOrNull("replies"),
                        sizeLabel = obj.optStringOrNull("sizeLabel"),
                        cachedAt = obj.optLong("cachedAt"),
                    )
                }
                db.academicDao().insertAll(rows)
            }
            root.optJSONArray("learningTasks")?.let { array ->
                for (index in 0 until array.length()) {
                    val obj = array.getJSONObject(index)
                    db.learningDao().insert(
                        LearningTaskEntity(
                            id = obj.getString("id"),
                            accountId = obj.getString("accountId"),
                            accountLabel = obj.optStringOrNull("accountLabel"),
                            courseRemoteId = obj.getString("courseRemoteId"),
                            courseName = obj.optString("courseName"),
                            remoteId = obj.getString("remoteId"),
                            title = obj.optString("title"),
                            type = obj.optString("type"),
                            position = obj.optInt("position"),
                            state = if (obj.optString("state") == "Running") "Paused" else obj.optString("state"),
                            progressPercent = obj.optIntOrNull("progressPercent"),
                            durationSeconds = obj.optIntOrNull("durationSeconds"),
                            checkpointSeconds = obj.optInt("checkpointSeconds"),
                            speed = obj.optDouble("speed", 1.0).toFloat(),
                            blockedReason = obj.optStringOrNull("blockedReason"),
                            errorMessage = obj.optStringOrNull("errorMessage"),
                            objectId = obj.optStringOrNull("objectId"),
                            jobId = obj.optStringOrNull("jobId"),
                            chapterId = obj.optStringOrNull("chapterId"),
                            enc = obj.optStringOrNull("enc"),
                            clazzId = obj.optStringOrNull("clazzId"),
                            cpi = obj.optStringOrNull("cpi"),
                            otherInfo = obj.optStringOrNull("otherInfo"),
                            rt = obj.optDoubleOrNull("rt")?.toFloat(),
                            attDuration = obj.optIntOrNull("attDuration"),
                            attDurationEnc = obj.optStringOrNull("attDurationEnc"),
                            videoFaceEnc = obj.optStringOrNull("videoFaceEnc"),
                            jtoken = obj.optStringOrNull("jtoken"),
                            createdAt = obj.optLong("createdAt"),
                            updatedAt = obj.optLong("updatedAt"),
                        ),
                    )
                }
            }
            root.optJSONArray("learningRuns")?.let { array ->
                for (index in 0 until array.length()) {
                    val obj = array.getJSONObject(index)
                    val runState = obj.optString("state")
                    val wasRunning = runState == "Running"
                    db.learningDao().insertRun(
                        LearningRunEntity(
                            id = obj.getString("id"),
                            taskId = obj.getString("taskId"),
                            accountId = obj.getString("accountId"),
                            courseName = obj.optString("courseName"),
                            title = obj.optString("title"),
                            type = obj.optString("type"),
                            state = if (wasRunning) "Paused" else runState,
                            elapsedSeconds = obj.optInt("elapsedSeconds"),
                            checkpointSeconds = obj.optInt("checkpointSeconds"),
                            startedAt = obj.optLong("startedAt"),
                            endedAt = if (wasRunning) restoredAt else obj.optLongOrNull("endedAt"),
                            reason = if (wasRunning) "备份恢复" else obj.optStringOrNull("reason"),
                        ),
                    )
                }
            }
            root.optJSONArray("messages")?.let { array ->
                val rows = mutableListOf<MessageEntity>()
                for (index in 0 until array.length()) {
                    val obj = array.getJSONObject(index)
                    rows += MessageEntity(
                        id = obj.getString("id"),
                        deliveryKey = obj.getString("deliveryKey"),
                        accountId = obj.optStringOrNull("accountId"),
                        accountLabel = obj.optStringOrNull("accountLabel"),
                        type = obj.optString("type"),
                        title = obj.optString("title"),
                        body = obj.optString("body"),
                        createdAt = obj.optLong("createdAt"),
                        read = obj.optBoolean("read"),
                    )
                }
                rows.forEach { db.messageDao().insert(it) }
            }
            root.optJSONArray("attendance")?.let { array ->
                val rows = mutableListOf<AttendanceEventEntity>()
                for (index in 0 until array.length()) {
                    val obj = array.getJSONObject(index)
                    rows += AttendanceEventEntity(
                        id = obj.getString("id"),
                        accountId = obj.getString("accountId"),
                        upstreamEventId = obj.optStringOrNull("upstreamEventId"),
                        fingerprint = obj.optString("fingerprint"),
                        courseRemoteId = obj.optString("courseRemoteId"),
                        classId = obj.optStringOrNull("classId"),
                        accountLabel = obj.optStringOrNull("accountLabel"),
                        courseName = obj.optString("courseName"),
                        title = obj.optString("title"),
                        kind = obj.optString("kind", "Normal"),
                        state = obj.optString("state"),
                        discoveredAt = obj.optLong("discoveredAt"),
                        expiresAt = obj.optLongOrNull("expiresAt"),
                        submittedAt = obj.optLongOrNull("submittedAt"),
                        resultMessage = obj.optStringOrNull("resultMessage"),
                        latitude = obj.optDoubleOrNull("latitude"),
                        longitude = obj.optDoubleOrNull("longitude"),
                        accuracy = obj.optDoubleOrNull("accuracy")?.toFloat(),
                        address = obj.optStringOrNull("address"),
                        photoPath = null,
                        gesture = null,
                        confirmationId = null,
                        attempt = obj.optInt("attempt"),
                        requeryAttempts = obj.optInt("requeryAttempts"),
                        deliveryKey = obj.optStringOrNull("deliveryKey"),
                    )
                }
                db.attendanceDao().insert(rows)
            }
            root.optJSONArray("stats")?.let { array ->
                for (index in 0 until array.length()) {
                    val obj = array.getJSONObject(index)
                    db.statDao().insert(
                        StatEventEntity(
                            id = obj.getString("id"),
                            accountId = obj.optStringOrNull("accountId"),
                            kind = obj.optString("kind"),
                            value = obj.optLong("value"),
                            occurredAt = obj.optLong("occurredAt"),
                            dedupeKey = obj.optString("dedupeKey"),
                        ),
                    )
                }
            }
        }
        reminders.cancelAll()
        sessions.clearAll()
        settings.setActiveAccountId(null)
        root.optJSONObject("settings")?.let { obj ->
            settings.update(settingsFromJson(obj))
        }
        reminders.rebuildAll()
        return counts
    }

    private suspend fun unlock(bytes: ByteArray, secret: String, recovery: Boolean): ByteArray =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            if (recovery) crypto.unlockWithRecovery(bytes, secret)
            else crypto.unlockWithPassword(bytes, secret)
        }

    private fun counts(payload: ByteArray): BackupCounts {
        val root = JSONObject(payload.decodeToString())
        fun size(name: String) = root.optJSONArray(name)?.length() ?: 0
        return BackupCounts(
            accounts = size("accounts"),
            courses = size("courses"),
            tasks = size("learningTasks"),
            messages = size("messages"),
            attendance = size("attendance"),
            stats = size("stats"),
        )
    }

    private suspend fun buildPayload(): JSONObject {
        val appSettings = settings.settings.first()
        val root = JSONObject()
        root.put("format", "CoursePilotBackupPayload")
        root.put("schemaVersion", DATABASE_SCHEMA)
        root.put("createdAt", System.currentTimeMillis())
        root.put("settings", settingsToJson(appSettings))
        root.put("accounts", JSONArray().apply {
            db.accountDao().all().forEach { account ->
                put(JSONObject().apply {
                    put("id", account.id)
                    put("schoolFid", account.schoolFid)
                    put("upstreamUid", account.upstreamUid)
                    put("displayName", account.displayName)
                    put("schoolName", account.schoolName)
                    put("createdAt", account.createdAt)
                })
            }
        })
        root.put("courses", JSONArray().apply {
            db.courseDao().allForBackup().forEach { course ->
                put(JSONObject().apply {
                    put("id", course.id)
                    put("accountId", course.accountId)
                    put("remoteId", course.remoteId)
                    put("type", course.type)
                    put("name", course.name)
                    put("teacher", course.teacher)
                    put("progressPercent", course.progressPercent)
                    put("classId", course.classId)
                    put("cpi", course.cpi)
                    put("cachedAt", course.cachedAt)
                })
            }
        })
        root.put("academic", JSONArray().apply {
            db.academicDao().allForBackup().forEach { item ->
                put(JSONObject().apply {
                    put("id", item.id)
                    put("accountId", item.accountId)
                    put("courseRemoteId", item.courseRemoteId)
                    put("type", item.type)
                    put("remoteId", item.remoteId)
                    put("title", item.title)
                    put("subtitle", item.subtitle)
                    put("dueAt", item.dueAt)
                    put("submitted", item.submitted)
                    put("startsAt", item.startsAt)
                    put("durationMinutes", item.durationMinutes)
                    put("completed", item.completed)
                    put("progressPercent", item.progressPercent)
                    put("score", item.score)
                    put("weight", item.weight)
                    put("author", item.author)
                    put("replies", item.replies)
                    put("sizeLabel", item.sizeLabel)
                    put("cachedAt", item.cachedAt)
                })
            }
        })
        root.put("learningTasks", JSONArray().apply {
            db.learningDao().all().forEach { task ->
                put(JSONObject().apply {
                    put("id", task.id)
                    put("accountId", task.accountId)
                    put("accountLabel", task.accountLabel)
                    put("courseRemoteId", task.courseRemoteId)
                    put("courseName", task.courseName)
                    put("remoteId", task.remoteId)
                    put("title", task.title)
                    put("type", task.type)
                    put("position", task.position)
                    put("state", task.state)
                    put("progressPercent", task.progressPercent)
                    put("durationSeconds", task.durationSeconds)
                    put("checkpointSeconds", task.checkpointSeconds)
                    put("speed", task.speed)
                    put("blockedReason", task.blockedReason)
                    put("errorMessage", task.errorMessage)
                    put("objectId", task.objectId)
                    put("jobId", task.jobId)
                    put("chapterId", task.chapterId)
                    put("enc", task.enc)
                    put("clazzId", task.clazzId)
                    put("cpi", task.cpi)
                    put("otherInfo", task.otherInfo)
                    put("rt", task.rt)
                    put("attDuration", task.attDuration)
                    put("attDurationEnc", task.attDurationEnc)
                    put("videoFaceEnc", task.videoFaceEnc)
                    put("jtoken", task.jtoken)
                    put("createdAt", task.createdAt)
                    put("updatedAt", task.updatedAt)
                })
            }
        })
        root.put("learningRuns", JSONArray().apply {
            db.learningDao().allRunsForBackup().forEach { run ->
                put(JSONObject().apply {
                    put("id", run.id)
                    put("taskId", run.taskId)
                    put("accountId", run.accountId)
                    put("courseName", run.courseName)
                    put("title", run.title)
                    put("type", run.type)
                    put("state", run.state)
                    put("elapsedSeconds", run.elapsedSeconds)
                    put("checkpointSeconds", run.checkpointSeconds)
                    put("startedAt", run.startedAt)
                    put("endedAt", run.endedAt)
                    put("reason", run.reason)
                })
            }
        })
        root.put("messages", JSONArray().apply {
            db.messageDao().allForBackup().forEach { message ->
                put(JSONObject().apply {
                    put("id", message.id)
                    put("deliveryKey", message.deliveryKey)
                    put("accountId", message.accountId)
                    put("accountLabel", message.accountLabel)
                    put("type", message.type)
                    put("title", message.title)
                    put("body", message.body)
                    put("createdAt", message.createdAt)
                    put("read", message.read)
                })
            }
        })
        root.put("attendance", JSONArray().apply {
            db.attendanceDao().allForBackup().forEach { event ->
                put(JSONObject().apply {
                    put("id", event.id)
                    put("accountId", event.accountId)
                    put("upstreamEventId", event.upstreamEventId)
                    put("fingerprint", event.fingerprint)
                    put("courseRemoteId", event.courseRemoteId)
                    put("classId", event.classId)
                    put("accountLabel", event.accountLabel)
                    put("courseName", event.courseName)
                    put("title", event.title)
                    put("kind", event.kind)
                    put("state", event.state)
                    put("discoveredAt", event.discoveredAt)
                    put("expiresAt", event.expiresAt)
                    put("submittedAt", event.submittedAt)
                    put("resultMessage", event.resultMessage)
                    put("latitude", event.latitude)
                    put("longitude", event.longitude)
                    put("accuracy", event.accuracy)
                    put("address", event.address)
                    put("photoPath", JSONObject.NULL)
                    put("gesture", JSONObject.NULL)
                    put("confirmationId", JSONObject.NULL)
                    put("attempt", event.attempt)
                    put("requeryAttempts", event.requeryAttempts)
                    put("deliveryKey", event.deliveryKey)
                })
            }
        })
        root.put("stats", JSONArray().apply {
            db.statDao().allForBackup().forEach { stat ->
                put(JSONObject().apply {
                    put("id", stat.id)
                    put("accountId", stat.accountId)
                    put("kind", stat.kind)
                    put("value", stat.value)
                    put("occurredAt", stat.occurredAt)
                    put("dedupeKey", stat.dedupeKey)
                })
            }
        })
        return root
    }

    private fun settingsToJson(settings: AppSettings): JSONObject = JSONObject().apply {
        put("themeMode", settings.themeMode.name)
        put("accentColor", settings.accentColor?.value?.toLong())
        put("glassStyle", settings.glassStyle.name)
        put("motion", settings.motion.name)
        put("barStyle", settings.barStyle.name)
        put("useDynamicColor", settings.useDynamicColor)
        put("notifications", JSONObject().apply {
            with(settings.notifications) {
                put("attendance", attendance)
                put("deadlines", deadlines)
                put("study", study)
                put("services", services)
                put("session", session)
                put("quietHours", quietHours)
                put("quietStartHour", quietStartHour)
                put("quietEndHour", quietEndHour)
                put("hideLockScreenContent", hideLockScreenContent)
            }
        })
        put("automation", JSONObject().apply {
            with(settings.automation) {
                put("monitorRequested", monitorRequested)
                put("wifiOnly", wifiOnly)
                put("stopWhenDone", stopWhenDone)
                put("minimumBattery", minimumBattery)
                put("startHour", startHour)
                put("endHour", endHour)
                put("speed", speed.toDouble())
            }
        })
    }

    private fun settingsFromJson(obj: JSONObject): AppSettings {
        val notifications = obj.optJSONObject("notifications")
        val automation = obj.optJSONObject("automation")
        return AppSettings(
            themeMode = ThemeMode.entries.firstOrNull { it.name == obj.optString("themeMode") }
                ?: ThemeMode.System,
            accentColor = obj.optLongOrNull("accentColor")?.let { Color(it.toULong()) },
            glassStyle = GlassStyle.entries.firstOrNull { it.name == obj.optString("glassStyle") }
                ?: GlassStyle.Liquid,
            motion = MotionLevel.entries.firstOrNull { it.name == obj.optString("motion") }
                ?: MotionLevel.Balanced,
            barStyle = BarStyle.entries.firstOrNull { it.name == obj.optString("barStyle") }
                ?: BarStyle.Floating,
            useDynamicColor = obj.optBoolean("useDynamicColor"),
            notifications = NotificationSettings(
                attendance = notifications?.optBoolean("attendance") ?: true,
                deadlines = notifications?.optBoolean("deadlines") ?: true,
                study = notifications?.optBoolean("study") ?: true,
                services = notifications?.optBoolean("services") ?: true,
                session = notifications?.optBoolean("session") ?: true,
                quietHours = notifications?.optBoolean("quietHours") ?: false,
                quietStartHour = notifications?.optInt("quietStartHour") ?: 23,
                quietEndHour = notifications?.optInt("quietEndHour") ?: 7,
                hideLockScreenContent = notifications?.optBoolean("hideLockScreenContent") ?: true,
            ),
            automation = AutomationSettings(
                monitorRequested = automation?.optBoolean("monitorRequested") ?: false,
                wifiOnly = automation?.optBoolean("wifiOnly") ?: true,
                stopWhenDone = automation?.optBoolean("stopWhenDone") ?: true,
                minimumBattery = automation?.optInt("minimumBattery") ?: 20,
                startHour = automation?.optInt("startHour") ?: 0,
                endHour = automation?.optInt("endHour") ?: 0,
                speed = (automation?.optDouble("speed") ?: 1.0).toFloat(),
            ),
        )
    }

    private fun JSONObject.optStringOrNull(name: String): String? =
        if (!has(name) || isNull(name)) null else optString(name).takeIf { it.isNotEmpty() }

    private fun JSONObject.optIntOrNull(name: String): Int? =
        if (!has(name) || isNull(name)) null else optInt(name)

    private fun JSONObject.optLongOrNull(name: String): Long? =
        if (!has(name) || isNull(name)) null else optLong(name)

    private fun JSONObject.optDoubleOrNull(name: String): Double? =
        if (!has(name) || isNull(name)) null else optDouble(name)

    companion object {
        const val DATABASE_SCHEMA = 4
    }
}
