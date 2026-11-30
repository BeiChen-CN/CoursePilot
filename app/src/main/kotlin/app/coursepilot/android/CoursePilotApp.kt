package app.coursepilot.android

import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.withTransaction
import app.coursepilot.android.data.AddAccountResult
import app.coursepilot.android.data.AppGraph
import app.coursepilot.android.data.SettingsRepository
import app.coursepilot.android.data.category
import app.coursepilot.android.data.toEntity
import app.coursepilot.android.data.toModel
import app.coursepilot.android.login.LoginWebViewScreen
import app.coursepilot.android.ui.*
import app.coursepilot.android.ui.learning.ReadingFallbackScreen
import app.coursepilot.design.GlassStyle
import app.coursepilot.design.liquid.BlurredBar
import app.coursepilot.design.liquid.FloatingBottomBar
import app.coursepilot.design.liquid.FloatingBottomBarItem
import app.coursepilot.design.liquid.FloatingTopBar
import app.coursepilot.model.AcademicItem
import app.coursepilot.model.Course
import app.coursepilot.model.CourseCache
import app.coursepilot.model.LocalStatistics
import app.coursepilot.model.OperationError
import app.coursepilot.model.OperationResult
import app.coursepilot.model.SessionState
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.*
import top.yukonga.miuix.kmp.shader.isRenderEffectSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

@Composable
fun CoursePilotApp() {
    val context = LocalContext.current
    val repository = remember { SettingsRepository(context) }
    val scope = rememberCoroutineScope()
    var settings by remember { mutableStateOf(AppSettings()) }
    var settingsReady by remember { mutableStateOf(false) }
    LaunchedEffect(repository) {
        repository.settings.collect {
            settings = it
            settingsReady = true
        }
    }
    val controller = remember(settings.themeMode, settings.accentColor, settings.useDynamicColor) {
        ThemeController(colorSchemeMode = settings.colorSchemeMode(), keyColor = settings.accentColor)
    }
    MiuixTheme(controller = controller) {
        val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
        SideEffect {
            val bars = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
            (context as? ComponentActivity)?.enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        }
        AppLockGate(enabled = settings.appLockEnabled) {
            if (!settingsReady) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MiuixTheme.colorScheme.surface),
                )
            } else {
                AppScaffold(settings) { updated ->
                    settings = updated
                    scope.launch { repository.update(updated) }
                }
            }
        }
    }
}

@Composable
private fun AppScaffold(settings: AppSettings, onSettingsChange: (AppSettings) -> Unit) {
    val context = LocalContext.current
    val graph = remember(context) { AppGraph.get(context) }
    val scope = rememberCoroutineScope()

    var page by rememberSaveable { mutableStateOf(AppPage.Home) }
    var backStack by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val pageStates = rememberSaveableStateHolder()
    var showLogin by rememberSaveable { mutableStateOf(false) }
    var loginError by remember { mutableStateOf<String?>(null) }
    var validating by remember { mutableStateOf(false) }
    var syncing by remember { mutableStateOf(false) }
    var courseError by remember { mutableStateOf<String?>(null) }
    var selectedCourse by remember { mutableStateOf<Course?>(null) }
    var icsContent by remember { mutableStateOf<String?>(null) }
    val icsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/calendar"),
    ) { uri ->
        val content = icsContent
        if (uri != null && content != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray()) }
                    ?: error("无法写入日历文件")
            }.onFailure {
                android.widget.Toast.makeText(context, it.message ?: "导出失败", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    val accounts by graph.accounts.accounts.collectAsStateWithLifecycle(emptyList())
    val activeAccount by graph.accounts.activeAccount.collectAsStateWithLifecycle(null)
    val activeId = activeAccount?.id
    val courses by remember(activeId) {
        if (activeId == null) flowOf(CourseCache.Empty) else graph.courses.observe(activeId)
    }.collectAsStateWithLifecycle(CourseCache.Empty)
    val messages by graph.messages.observeAll().collectAsStateWithLifecycle(emptyList())
    val unread by graph.messages.observeUnreadCount().collectAsStateWithLifecycle(0)
    val stats by graph.stats.observe().collectAsStateWithLifecycle(LocalStatistics())
    val pendingReminders by graph.reminders.observePendingCount.collectAsStateWithLifecycle(0)
    val attendanceEvents by graph.attendanceRepository.observeAll()
        .collectAsStateWithLifecycle(emptyList())
    val monitorRunning by app.coursepilot.android.service.AttendanceMonitorState.running
        .collectAsStateWithLifecycle(false)
    val monitorLastCheck by app.coursepilot.android.service.AttendanceMonitorState.lastCheckAt
        .collectAsStateWithLifecycle(null)
    val learningTasks by graph.learningRepository.observeTasks().collectAsStateWithLifecycle(emptyList())
    val learningRuns by graph.learningRepository.observeRuns().collectAsStateWithLifecycle(emptyList())
    val learningRuntime by graph.learningRunner.observeRuntime()
        .collectAsStateWithLifecycle(app.coursepilot.android.data.learning.LearningRuntime())
    var learningPoints by remember { mutableStateOf(emptyList<app.coursepilot.android.data.learning.LearningPoint>()) }
    var learningPointsLoading by remember { mutableStateOf(false) }
    var learningPointsError by remember { mutableStateOf<String?>(null) }
    var learningPointsNotice by remember { mutableStateOf<String?>(null) }
    var fallbackUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var fallbackAccountId by rememberSaveable { mutableStateOf<String?>(null) }
    var fallbackCookie by remember { mutableStateOf<String?>(null) }
    var fallbackCookieLoading by remember { mutableStateOf(false) }
    var selectedEventId by rememberSaveable { mutableStateOf<String?>(null) }
    var checkingAttendance by remember { mutableStateOf(false) }
    var attendanceCheckError by remember { mutableStateOf<String?>(null) }
    var submittingAttendance by remember { mutableStateOf(false) }
    var resolvingAttendance by remember { mutableStateOf(false) }
    var attendanceActionError by remember { mutableStateOf<String?>(null) }
    var monitorError by remember { mutableStateOf<String?>(null) }
    var batchResults by remember { mutableStateOf(emptyList<app.coursepilot.android.data.attendance.BatchAccountResult>()) }
    var locationRequirement by remember { mutableStateOf<app.coursepilot.android.data.attendance.LocationRequirement?>(null) }
    var locationRequirementLoading by remember { mutableStateOf(false) }
    var locationRequirementError by remember { mutableStateOf<String?>(null) }
    val selectedEvent = attendanceEvents.firstOrNull { it.id == selectedEventId }
    val detailItems by produceState(emptyList<AcademicItem>(), activeId, selectedCourse?.remoteId) {
        val accountId = activeId
        val course = selectedCourse
        if (accountId == null || course == null) {
            value = emptyList()
            return@produceState
        }
        graph.database.academicDao().observeForCourse(accountId, course.remoteId).collect { rows ->
            value = rows.map { it.toModel() }
        }
    }

    val backdrop = rememberLayerBackdrop()
    val lifecycleOwner = LocalLifecycleOwner.current
    var foreground by remember { mutableStateOf(true) }
    var systemMotion by remember { mutableStateOf(true) }
    var powerSave by remember { mutableStateOf(false) }
    DisposableEffect(lifecycleOwner, context) {
        fun refresh() {
            systemMotion = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
            powerSave = context.getSystemService(PowerManager::class.java).isPowerSaveMode
        }
        refresh()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) { foreground = true; refresh() }
            if (event == Lifecycle.Event.ON_STOP) foreground = false
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val effectiveMotion = if (!systemMotion || powerSave || !foreground) MotionLevel.Off else settings.motion
    val animationScale = when (effectiveMotion) {
        MotionLevel.Rich -> 1f
        MotionLevel.Balanced -> 0.35f
        MotionLevel.Light -> 0.1f
        MotionLevel.Off -> 0f
    }
    val barBlurActive = settings.glassStyle != GlassStyle.Off && isRenderEffectSupported() && foreground
    val liquidActive = settings.glassStyle == GlassStyle.Liquid && android.os.Build.VERSION.SDK_INT >= 33
    val floatingBars = settings.barStyle == BarStyle.Floating
    val density = LocalDensity.current
    val fontScale = density.fontScale.coerceAtLeast(1f)
    val topHeight = (56 + 10 * (fontScale - 1)).dp
    var floatingTopHeight by remember(density) { mutableStateOf(topHeight) }
    val screenTopInset = if (floatingBars) {
        // Scaffold already consumes the status-bar inset for its content area.
        // Add only the floating bar and its 8dp separation; ScreenContentPadding
        // adds another 8dp, leaving a 16dp gap below the bar.
        floatingTopHeight + 8.dp
    } else 0.dp

    fun navigate(target: AppPage) {
        if (target == page) return
        backStack = if (target in AppPage.tabs) emptyList() else backStack + page.name
        page = target
    }
    fun back() {
        page = backStack.lastOrNull()?.let(AppPage::valueOf) ?: AppPage.Home
        backStack = backStack.dropLast(1)
    }

    suspend fun validate(accountId: String) {
        val row = graph.database.accountDao().byId(accountId) ?: return
        val cookie = graph.accounts.cookieFor(accountId)
        if (cookie == null) {
            graph.accounts.markMissing(accountId)
            return
        }
        validating = true
        try {
            when (val result = graph.validator.validate(cookie)) {
                is OperationResult.Success -> graph.accounts.markValidated(accountId)
                is OperationResult.Failure -> {
                    if (result.error == OperationError.SessionExpired) {
                        graph.accounts.markExpired(accountId, row.displayName)
                    }
                }
            }
        } finally {
            validating = false
        }
    }

    fun syncCourses(accountId: String? = activeId) {
        val id = accountId ?: return
        if (syncing) return
        syncing = true
        scope.launch {
            try {
                val row = graph.database.accountDao().byId(id)
                val cookie = graph.accounts.cookieFor(id)
                if (row == null) return@launch
                if (cookie == null) {
                    graph.accounts.markMissing(id)
                    courseError = "此账号缺少登录会话，请重新登录。"
                    return@launch
                }
                when (val result = graph.courses.refresh(id, cookie)) {
                    is OperationResult.Success -> {
                        courseError = null
                        graph.stats.recordCourseSync(id, result.value)
                    }
                    is OperationResult.Failure -> {
                        if (result.error == OperationError.SessionExpired) {
                            graph.accounts.markExpired(id, row.displayName)
                        }
                        graph.stats.recordFailure(id, result.error.category())
                        graph.messages.post(
                            deliveryKey = "sync-failure:$id:${result.error.category()}:" +
                                (System.currentTimeMillis() / DAY_MS),
                            type = app.coursepilot.model.MessageType.Service,
                            title = "课程同步未完成",
                            body = "${result.error.message}。已缓存课程仍可查看。",
                            accountId = id,
                            accountLabel = row.displayName,
                        )
                        courseError = result.error.message
                    }
                }
            } finally {
                syncing = false
            }
        }
    }

    fun switchAccount(accountId: String) {
        scope.launch {
            graph.accounts.switchTo(accountId)
            selectedCourse = null
            courseError = null
            validate(accountId)
            syncCourses(accountId)
        }
    }

    fun deleteAccount(accountId: String) {
        scope.launch {
            if (learningRuntime.task?.accountId == accountId) {
                graph.learningRunner.stop()
            }
            graph.accounts.delete(accountId)
            graph.accounts.ensureActiveAccount()
            if (selectedCourse != null) selectedCourse = null
            courseError = null
        }
    }

    fun syncAcademic(course: Course) {
        val account = activeAccount ?: return
        val accountId = account.id
        scope.launch {
            val cookie = graph.accounts.cookieFor(accountId) ?: return@launch
            when (val result = graph.academicRepository.refresh(accountId, course, cookie)) {
                is OperationResult.Success -> Unit
                is OperationResult.Failure -> {
                    if (selectedCourse?.remoteId == course.remoteId) {
                        android.widget.Toast.makeText(
                            context,
                            "作业/考试同步失败：${result.error.message}",
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            }
        }
    }

    fun openCourse(course: Course) {
        selectedCourse = course
        learningPoints = emptyList()
        learningPointsError = null
        learningPointsNotice = null
        navigate(AppPage.CourseDetail)
        syncAcademic(course)
    }

    fun loadLearningPoints(course: Course) {
        val account = activeAccount ?: run {
            learningPointsError = "请先登录账号"
            return
        }
        if (learningPointsLoading) return
        learningPointsLoading = true
        learningPointsError = null
        learningPointsNotice = null
        scope.launch {
            try {
                val cookie = graph.accounts.cookieFor(account.id)
                if (cookie == null) {
                    learningPointsError = "账号缺少登录会话，请重新登录"
                    return@launch
                }
                val result = graph.learningSource.loadPoints(
                    app.coursepilot.android.data.learning.LearningAccount(
                        accountId = account.id,
                        upstreamUid = account.upstreamUid,
                        schoolFid = account.schoolFid,
                        displayName = account.displayName,
                    ),
                    cookie,
                    course.remoteId,
                    course.classId.orEmpty(),
                    course.cpi,
                )
                when (result) {
                    is OperationResult.Success -> {
                        learningPoints = result.value
                        val now = System.currentTimeMillis()
                        val rows = result.value.map { point ->
                            app.coursepilot.model.AcademicItem(
                                id = "${account.id}|${course.remoteId}|TaskPoint|${point.remoteId}",
                                accountId = account.id,
                                courseRemoteId = course.remoteId,
                                type = app.coursepilot.model.AcademicItemType.TaskPoint,
                                remoteId = point.remoteId,
                                title = point.title,
                                completed = point.completed,
                                progressPercent = if (point.completed) 100 else null,
                                cachedAt = now,
                            )
                        }
                        graph.database.withTransaction {
                            graph.database.academicDao().deleteCategory(
                                account.id,
                                course.remoteId,
                                app.coursepilot.model.AcademicItemType.TaskPoint.name,
                            )
                            if (rows.isNotEmpty()) {
                                graph.database.academicDao().insertAll(rows.map { it.toEntity() })
                            }
                        }
                    }
                    is OperationResult.Failure -> learningPointsError = result.error.message
                }
            } finally {
                learningPointsLoading = false
            }
        }
    }

    fun enqueueLearningPoint(course: Course, point: app.coursepilot.android.data.learning.LearningPoint) {
        val account = activeAccount ?: return
        scope.launch {
            val result = graph.learningRepository.enqueue(
                app.coursepilot.android.data.learning.TaskPointInput(
                    accountId = account.id,
                    accountLabel = account.displayName,
                    courseRemoteId = course.remoteId,
                    courseName = course.name,
                    remoteId = point.remoteId,
                    title = point.title,
                    type = point.type,
                    durationSeconds = point.durationSeconds,
                    objectId = point.objectId,
                    jobId = point.jobId,
                    chapterId = point.chapterId,
                    enc = point.enc,
                    clazzId = course.classId,
                    cpi = course.cpi,
                    otherInfo = point.otherInfo,
                    rt = point.rt,
                    attDuration = point.attDuration,
                    attDurationEnc = point.attDurationEnc,
                    videoFaceEnc = point.videoFaceEnc,
                    jtoken = point.jtoken,
                ),
                settings.automation.toLearningSettings(),
            )
            learningPointsError = result.exceptionOrNull()?.message
            learningPointsNotice = if (result.isSuccess) "已加入学习队列" else null
        }
    }

    fun startLearning(taskId: String) {
        app.coursepilot.android.service.StudyRunnerService.start(context, taskId)
    }

    fun checkAttendanceNow() {
        if (checkingAttendance) return
        checkingAttendance = true
        attendanceCheckError = null
        scope.launch {
            try {
                val summary = graph.attendance.checkAll()
                attendanceCheckError = summary.error
            } finally {
                checkingAttendance = false
            }
        }
    }

    fun submitAttendance(payload: app.coursepilot.model.AttendancePayload, accountIds: List<String>) {
        val event = selectedEvent ?: return
        if (submittingAttendance) return
        attendanceActionError = null
        submittingAttendance = true
        batchResults = emptyList()
        scope.launch {
            try {
                val ids = accountIds.ifEmpty { listOf(event.accountId) }
                if (ids.size == 1) {
                    when (val outcome = graph.attendance.submit(event.id, ids.first(), payload)) {
                        is app.coursepilot.android.data.attendance.SubmitOutcome.Rejected ->
                            attendanceActionError = outcome.reason
                        is app.coursepilot.android.data.attendance.SubmitOutcome.Finished -> Unit
                    }
                } else {
                    batchResults = graph.attendance.batchSubmit(event.id, ids, payload)
                    if (batchResults.isEmpty()) {
                        attendanceActionError = "没有可提交的账号"
                    }
                }
            } finally {
                submittingAttendance = false
            }
        }
    }

    fun loadLocationRequirement() {
        val event = selectedEvent ?: return
        if (event.kind != app.coursepilot.model.AttendanceKind.Location) return
        if (locationRequirementLoading) return
        locationRequirementLoading = true
        locationRequirementError = null
        scope.launch {
            try {
                when (val result = graph.attendance.loadLocationRequirement(event.id)) {
                    is OperationResult.Success -> locationRequirement = result.value
                    is OperationResult.Failure ->
                        locationRequirementError = result.error.message
                }
            } finally {
                locationRequirementLoading = false
            }
        }
    }

    fun resolveUnknownAttendance() {
        val event = selectedEvent ?: return
        if (resolvingAttendance) return
        attendanceActionError = null
        resolvingAttendance = true
        scope.launch {
            try {
                when (val result = graph.attendance.resolveUnknown(event.id, event.accountId)) {
                    is app.coursepilot.android.data.attendance.UnknownResolution.Rejected ->
                        attendanceActionError = result.reason
                    is app.coursepilot.android.data.attendance.UnknownResolution.StillUnknown ->
                        attendanceActionError = "上游仍无法确认状态，请在学习通核对后再处理。"
                    else -> Unit
                }
            } finally {
                resolvingAttendance = false
            }
        }
    }

    fun reopenAttendanceAfterManualCheck() {
        val event = selectedEvent ?: return
        scope.launch {
            if (!graph.attendance.reopenAfterManualCheck(event.id, event.accountId)) {
                attendanceActionError = "当前状态不能重新提交"
            }
        }
    }

    BackHandler(enabled = page != AppPage.Home && !showLogin) {
        if (page == AppPage.Confirm && submittingAttendance) return@BackHandler
        if (page in AppPage.tabs) navigate(AppPage.Home) else back()
    }
    LaunchedEffect(settings.notifications) {
        graph.notifier.updateNotificationSettings(settings.notifications)
    }
    LaunchedEffect(settings.automation.monitorRequested, foreground) {
        if (settings.automation.monitorRequested) {
            if (androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()) {
                app.coursepilot.android.service.AttendanceMonitorService.start(context)
                monitorError = null
            } else {
                monitorError = "需要先允许通知，才能运行签到监控"
            }
        } else {
            app.coursepilot.android.service.AttendanceMonitorService.stop(context)
        }
    }
    LaunchedEffect(Unit) {
        if (graph.database.accountDao().count() == 0) {
            val legacy = graph.accounts.legacyCookie()
            if (legacy != null) {
                when (val result = graph.validator.validate(legacy)) {
                    is OperationResult.Success -> {
                        graph.accounts.addOrUpdate(result.value, legacy)
                        graph.accounts.clearLegacySession()
                    }
                    is OperationResult.Failure -> graph.accounts.clearLegacySession()
                }
            }
        }
        val id = graph.accounts.ensureActiveAccount()
        if (id != null) {
            validate(id)
            if (graph.database.accountDao().byId(id)?.sessionState != SessionState.Missing.name) {
                syncCourses(id)
            }
        }
    }
    LaunchedEffect(fallbackUrl, fallbackAccountId) {
        if (!fallbackUrl.isNullOrBlank() && fallbackCookie == null) {
            fallbackCookieLoading = true
            fallbackCookie = fallbackAccountId?.let { graph.accounts.cookieFor(it) }
            fallbackCookieLoading = false
        }
    }
    if (showLogin) {
        LoginWebViewScreen(
            onFinished = { session ->
                showLogin = false
                validating = true
                loginError = null
                scope.launch {
                    try {
                        val validation = graph.validator.validate(session.rawCookieHeader)
                        val fallback = validation is OperationResult.Failure &&
                            (validation.error == OperationError.NoNetwork ||
                                validation.error == OperationError.Timeout)
                        val info = when (validation) {
                            is OperationResult.Success -> validation.value
                            is OperationResult.Failure ->
                                if (fallback) graph.validator.sessionFromCookie(session.rawCookieHeader) else null
                        }
                        if (info == null) {
                            loginError = (validation as? OperationResult.Failure)?.error?.message
                                ?: "登录会话无效，请重试"
                        } else {
                            when (val added = graph.accounts.addOrUpdate(info, session.rawCookieHeader)) {
                                is AddAccountResult.Added -> {
                                    selectedCourse = null
                                    courseError = null
                                    if (!fallback) syncCourses(added.accountId)
                                    if (fallback) {
                                        android.widget.Toast.makeText(
                                            context,
                                            "网络暂不可用，账号已保存，稍后会自动验证",
                                            android.widget.Toast.LENGTH_LONG,
                                        ).show()
                                    }
                                }
                                AddAccountResult.LimitReached ->
                                    loginError = "最多保存 5 个账号。请在“账号”中删除一个后重试。"
                                is AddAccountResult.Failed -> loginError = added.message
                            }
                        }
                    } finally {
                        validating = false
                    }
                }
            },
            onCancel = { showLogin = false },
        )
        return
    }

    val barActions: @Composable RowScope.() -> Unit = {
        if (page in AppPage.tabs) {
            BadgedBox(badge = {
                if (unread > 0) {
                    Badge { Text(if (unread > 99) "99+" else unread.toString()) }
                }
            }) {
                IconButton(onClick = { navigate(AppPage.Messages) }) {
                    Icon(MiuixIcons.Messages, contentDescription = "消息中心")
                }
            }
        }
    }
    val backIcon: @Composable () -> Unit = {
        if (page !in AppPage.tabs) {
            IconButton(onClick = { back() }) { Icon(MiuixIcons.Back, contentDescription = "返回") }
        }
    }
    val pageTitle = when (page) {
        AppPage.CourseDetail -> selectedCourse?.name ?: page.title
        else -> page.title
    }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().layerBackdrop(backdrop)) {
            CompositionLocalProvider(LocalScreenTopInset provides screenTopInset) {
                val contentInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
                Scaffold(
                    contentWindowInsets = contentInsets,
                    topBar = {
                        if (!floatingBars) {
                            Spacer(Modifier.fillMaxWidth().statusBarsPadding().height(topHeight))
                        }
                    },
                ) { padding ->
                    Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
                        AnimatedContent(
                            targetState = page,
                            transitionSpec = {
                                if (effectiveMotion == MotionLevel.Off) EnterTransition.None togetherWith ExitTransition.None
                                else fadeIn(tween(effectiveMotion.durationMs)) togetherWith fadeOut(tween(100))
                            },
                            label = "页面切换",
                        ) { target ->
                            pageStates.SaveableStateProvider(target.name) {
                                val content = Modifier.widthIn(max = 840.dp).fillMaxSize()
                                when (target) {
                                    AppPage.Home -> HomeScreen(content,
                                        sessionLabel = activeAccount?.displayName,
                                        schoolName = activeAccount?.schoolName,
                                        accountCount = accounts.size,
                                        sessionState = activeAccount?.sessionState,
                                        validating = validating,
                                        loginError = loginError,
                                        courseCache = courses,
                                        courseError = courseError,
                                        syncing = syncing,
                                        stats = stats,
                                        onSyncCourses = { syncCourses() },
                                        onManageAccounts = { navigate(AppPage.Accounts) },
                                        onLogin = { showLogin = true },
                                        onOpenCourse = { course -> openCourse(course) },
                                        onOpenCourses = { navigate(AppPage.Courses) },
                                        onOpenAttendance = { navigate(AppPage.Attendance) },
                                        onOpenTasks = { navigate(AppPage.Tasks) },
                                    )
                                    AppPage.Courses -> CoursesScreen(content, courses.courses,
                                        { openCourse(it) },
                                        onSyncCourses = { syncCourses() }, onLogin = { showLogin = true },
                                        syncing = syncing, courseError = courseError,
                                        cachedAt = courses.cachedAt, stale = courses.stale)
                                    AppPage.CourseDetail -> CourseDetailScreen(content, selectedCourse,
                                        items = detailItems,
                                        cachedAt = detailItems.maxOfOrNull { it.cachedAt },
                                        onOpenOfficial = { openOfficialCourse(context, selectedCourse) },
                                        learningPoints = learningPoints,
                                        learningPointsLoading = learningPointsLoading,
                                        learningPointsError = learningPointsError,
                                        learningPointsNotice = learningPointsNotice,
                                        onLoadLearningPoints = { selectedCourse?.let(::loadLearningPoints) },
                                        onEnqueuePoint = { point ->
                                            selectedCourse?.let { enqueueLearningPoint(it, point) }
                                        })
                                    AppPage.Attendance -> AttendanceScreen(content,
                                        events = attendanceEvents,
                                        monitoring = monitorRunning,
                                        monitorError = monitorError,
                                        checking = checkingAttendance,
                                        lastCheckAt = monitorLastCheck,
                                        onCheckNow = ::checkAttendanceNow,
                                        onOpenEvent = { event ->
                                            selectedEventId = event.id
                                            attendanceActionError = null
                                            batchResults = emptyList()
                                            locationRequirement = null
                                            locationRequirementError = null
                                            navigate(AppPage.Confirm)
                                        },
                                        onOpenAutomation = { navigate(AppPage.Automation) })
                                    AppPage.Confirm -> ConfirmScreen(content,
                                        event = selectedEvent,
                                        submitting = submittingAttendance,
                                        resolving = resolvingAttendance,
                                        actionError = attendanceActionError,
                                        accounts = accounts,
                                        batchResults = batchResults,
                                        locationRequirement = locationRequirement,
                                        locationRequirementLoading = locationRequirementLoading,
                                        locationRequirementError = locationRequirementError,
                                        onLoadLocationRequirement = ::loadLocationRequirement,
                                        onSubmit = ::submitAttendance,
                                        onResolveUnknown = ::resolveUnknownAttendance,
                                        onReopenAfterManualCheck = ::reopenAttendanceAfterManualCheck,
                                        onBack = ::back,
                                        onOpenOfficial = {
                                            openOfficialAttendance(context, selectedEvent)
                                        })
                                    AppPage.Tasks -> TasksScreen(content,
                                        tasks = learningTasks,
                                        runs = learningRuns,
                                        runtime = learningRuntime,
                                        onStart = ::startLearning,
                                        onPause = { app.coursepilot.android.service.StudyRunnerService.pause(context) },
                                        onResume = {
                                            val id = learningRuntime.task?.id
                                                ?: learningTasks.firstOrNull {
                                                    it.state == app.coursepilot.model.LearningState.Paused
                                                }?.id
                                            if (id != null) startLearning(id)
                                        },
                                        onStop = { app.coursepilot.android.service.StudyRunnerService.stop(context) },
                                        onMove = { id, direction ->
                                            scope.launch {
                                                val ordered = learningTasks.filter {
                                                    it.state == app.coursepilot.model.LearningState.Queued ||
                                                        it.state == app.coursepilot.model.LearningState.Paused ||
                                                        it.state == app.coursepilot.model.LearningState.Blocked
                                                }
                                                val from = ordered.indexOfFirst { it.id == id }
                                                if (from >= 0) graph.learningRepository.move(from, from + direction)
                                            }
                                        },
                                        onRemove = { id -> scope.launch { graph.learningRepository.remove(id) } },
                                        onSpeedChange = { id, speed ->
                                            scope.launch { graph.learningRepository.setSpeed(id, speed) }
                                        },
                                        onOpenCourses = { navigate(AppPage.Courses) },
                                        onOpenAutomation = { navigate(AppPage.Automation) },
                                        onOpenFallback = { url ->
                                            val task = learningRuntime.task
                                            fallbackAccountId = task?.accountId
                                            fallbackCookieLoading = true
                                            scope.launch {
                                                fallbackCookie = task?.let { graph.accounts.cookieFor(it.accountId) }
                                                fallbackCookieLoading = false
                                                fallbackUrl = url
                                                navigate(AppPage.Reading)
                                            }
                                        })
                                    AppPage.Reading -> ReadingFallbackScreen(
                                        modifier = content,
                                        url = fallbackUrl.orEmpty(),
                                        cookieHeader = fallbackCookie,
                                        cookieLoading = fallbackCookieLoading,
                                        onClose = {
                                            fallbackUrl = null
                                            fallbackAccountId = null
                                            fallbackCookie = null
                                            fallbackCookieLoading = false
                                            scope.launch { graph.learningRunner.clearFallback() }
                                            navigate(AppPage.Tasks)
                                        },
                                    )
                                    AppPage.Messages -> MessagesScreen(content,
                                        messages = messages,
                                        accounts = accounts,
                                        onMarkRead = { id -> scope.launch { graph.messages.markRead(id) } },
                                        onMarkAllRead = { scope.launch { graph.messages.markAllRead() } })
                                    AppPage.Me -> MeScreen(content, activeAccount?.displayName, activeAccount?.schoolName,
                                        appLockEnabled = settings.appLockEnabled,
                                        onAppLockChange = { enabled ->
                                            onSettingsChange(settings.copy(appLockEnabled = enabled))
                                        },
                                        onExportCalendar = {
                                            scope.launch {
                                                val rows = graph.database.academicDao().allWithDueDate()
                                                if (rows.isEmpty()) {
                                                    android.widget.Toast.makeText(
                                                        context,
                                                        "暂无可导出的作业或考试时间",
                                                        android.widget.Toast.LENGTH_SHORT,
                                                    ).show()
                                                } else {
                                                    icsContent = app.coursepilot.android.data.CalendarIcs.build(
                                                        rows,
                                                        accounts.associate { it.id to it.displayName },
                                                    )
                                                    icsLauncher.launch("coursepilot-calendar.ics")
                                                }
                                            }
                                        },
                                        ::navigate, { showLogin = true })
                                    AppPage.Accounts -> AccountsScreen(content,
                                        accounts = accounts,
                                        activeAccountId = activeId,
                                        onAddAccount = { showLogin = true },
                                        onSwitch = ::switchAccount,
                                        onDelete = ::deleteAccount,
                                    )
                                    AppPage.Appearance -> AppearanceScreen(content, settings, onSettingsChange)
                                    AppPage.Permissions -> PermissionsScreen(content, pendingReminders)
                                    AppPage.Notifications -> NotificationsScreen(content, settings, onSettingsChange,
                                        pendingReminders = pendingReminders)
                                    AppPage.Automation -> AutomationScreen(content, settings, onSettingsChange,
                                        pendingReminders = pendingReminders,
                                        monitorRunning = monitorRunning,
                                        monitorError = monitorError,
                                        onMonitorRequested = { enabled ->
                                            if (enabled && !androidx.core.app.NotificationManagerCompat
                                                    .from(context).areNotificationsEnabled()
                                            ) {
                                                monitorError = "请先在“通知”中允许系统通知，再开启签到监控"
                                            } else {
                                                monitorError = null
                                                onSettingsChange(
                                                    settings.copy(
                                                        automation = settings.automation
                                                            .copy(monitorRequested = enabled),
                                                    ),
                                                )
                                            }
                                        })
                                    AppPage.Diagnostic -> DiagnosticScreen(content,
                                        accountCount = accounts.size,
                                        courseCount = courses.courses.size,
                                        pendingReminders = pendingReminders,
                                        messageCount = messages.size,
                                        lastSyncAt = courses.cachedAt,
                                        monitorRunning = monitorRunning,
                                        learningText = learningRuntime.task?.let {
                                            "${it.state.name} · ${it.courseName} · ${it.title}"
                                        })
                                    AppPage.Backup -> BackupScreen(content)
                                    AppPage.Update -> UpdateScreen(content)
                                    AppPage.About -> AboutScreen(content, onCheckForUpdates = { navigate(AppPage.Update) })
                                }
                            }
                        }
                    }
                }
            }
        }
        if (floatingBars) {
            FloatingTopBar(pageTitle, backdrop, barBlurActive,
                modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)
                    .onSizeChanged { floatingTopHeight = with(density) { it.height.toDp() } },
                navigationIcon = if (page !in AppPage.tabs) backIcon else null,
                actions = barActions, liquidEnabled = liquidActive, animationScale = animationScale)
        } else {
            BlurredBar(backdrop, modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().fillMaxWidth(), blurActive = barBlurActive) {
                SmallTopAppBar(title = pageTitle, color = if (barBlurActive) Color.Transparent else MiuixTheme.colorScheme.surface,
                    navigationIcon = backIcon, actions = barActions)
            }
        }
        if (page in AppPage.tabs) {
            if (floatingBars) {
                val inset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                Box(Modifier.align(Alignment.BottomCenter).widthIn(max = 600.dp).fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, bottom = if (inset != 0.dp) 8.dp + inset else 28.dp)) {
                    FloatingBottomBar(selectedIndex = AppPage.tabs.indexOf(page),
                        onSelected = { navigate(AppPage.tabs[it]) }, backdrop = backdrop, tabsCount = AppPage.tabs.size,
                        isBlurEnabled = barBlurActive, liquidEnabled = liquidActive, animationScale = animationScale,
                    ) { activate ->
                        AppPage.tabs.forEachIndexed { index, target ->
                            FloatingBottomBarItem(page == target, { activate(index) }) {
                                Icon(tabIcon(target), contentDescription = null)
                                Text(target.title, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1,
                                    softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            } else {
                BlurredBar(backdrop, modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(), blurActive = barBlurActive) {
                    NavigationBar(color = if (barBlurActive) Color.Transparent else MiuixTheme.colorScheme.surface) {
                        AppPage.tabs.forEach { target ->
                            NavigationBarItem(selected = page == target, onClick = { navigate(target) },
                                modifier = Modifier.weight(1f), icon = tabIcon(target), label = target.title,
                                colors = NavigationBarDefaults.navigationBarItemColors(
                                    selectedContentColor = MiuixTheme.colorScheme.primary,
                                    unselectedContentColor = MiuixTheme.colorScheme.onSurfaceVariantSummary))
                        }
                    }
                }
            }
        }
    }
}

private fun tabIcon(page: AppPage): androidx.compose.ui.graphics.vector.ImageVector = when (page) {
    AppPage.Home -> MiuixIcons.Home
    AppPage.Courses -> MiuixIcons.Notes
    AppPage.Attendance -> MiuixIcons.Location
    AppPage.Tasks -> MiuixIcons.Tasks
    else -> MiuixIcons.Contacts
}

private fun openOfficialCourse(context: android.content.Context, course: Course?) {
    if (course == null) return
    val classId = course.classId
    val url = if (classId.isNullOrBlank()) {
        "https://i.chaoxing.com/"
    } else {
        "https://mooc1-1.chaoxing.com/mycourse/studentcourse?courseId=" +
            java.net.URLEncoder.encode(course.remoteId, "UTF-8") +
            "&clazzid=" + java.net.URLEncoder.encode(classId, "UTF-8")
    }
    runCatching {
        context.startActivity(
            android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

private fun openOfficialAttendance(
    context: android.content.Context,
    event: app.coursepilot.model.AttendanceEvent?,
) {
    if (event == null) return
    val url = if (event.classId.isNullOrBlank()) {
        "https://i.chaoxing.com/"
    } else {
        "https://mooc1-1.chaoxing.com/mycourse/studentcourse?courseId=" +
            java.net.URLEncoder.encode(event.courseRemoteId, "UTF-8") +
            "&clazzid=" + java.net.URLEncoder.encode(event.classId, "UTF-8")
    }
    runCatching {
        context.startActivity(
            android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

private const val DAY_MS = 24L * 60L * 60L * 1000L
