# CoursePilot 1.0 Android 完整开发计划（终审版，冻结基线）

- 状态：M0 冻结。本文件为唯一权威计划，取代已废弃的 `FEASIBILITY_AND_PLAN.md`。
- 冻结日期：2026-10-21
- 补充裁决：`docs/DECISIONS.md`（ADR 记录）。与本文件冲突时，以本文件的产品与安全约束为准，ADR 仅可补充未定义项。
- 追踪：`docs/REQUIREMENTS_MATRIX.md`（需求 ID）、`docs/RISK_REGISTER.md`（风险 ID）。

## 摘要与审计结论

开发一款个人侧载使用的 Android 学习通第三方客户端，内部代号 **CoursePilot**，用户可见名称暂定“课程工具（非官方）”，应用 ID 使用 `app.coursepilot.android`。产品纯本地运行、最多保存 5 个账号、不建设服务端、不依赖 Root、KernelSU、Shizuku 或 Xposed。

终审确认核心范围和交互已经闭环，同时修正了原计划中的以下问题：

- 原 `FEASIBILITY_AND_PLAN.md` 的纯只读助手定位已过时，由新计划完整替代。
- Android 后台能力改为“用户显式启用的尽力常驻”，不再承诺在 Doze、强制停止或 OEM 清理下实时可靠。
- 增加签到事件账号归属、状态机、幂等提交和“提交结果未知”处理，防止跨账号或重复签到。
- 增加 WebView 全局 Cookie 隔离，解决多账号登录、课程浏览和阅读回退之间的串号风险。
- 截止提醒确定为：取得精确闹钟权限时准点发送，否则自动退化为系统允许的近似提醒。
- 后台拆分为签到 `specialUse` 前台服务和学习 `dataSync` 前台服务，处理 Android 15+ 的启动限制和每日时长上限。
- 备份确定为“用户密码 + 一次性展示的恢复码”双密钥封装；备份不包含登录 Cookie、设备密钥和生物识别数据。
- 更新确定为公开 GitHub Releases，手动检查，并同时校验 SHA-256、包名和固定 APK 签名指纹。
- 补齐 KSP、WebKit、Glance、Profile Installer 等依赖，以及依赖兼容回退规则。
- 补齐数据库唯一键、保留周期、迁移、R8、Baseline Profile、200% 字体、TalkBack 和真机玻璃性能验收。
- 补齐每个阶段的工期、交付物、依赖关系和退出闸门；单人完整实现预计 **约 14 至 20 周**。

首版交付：

- 多账号登录、会话管理和账号级课程队列。
- 七类签到发现、人工确认和提交。
- 视频与阅读任务点自动推进。
- 课程、资料、作业、考试、成绩和讨论只读浏览。
- 截止提醒、统一消息中心、本地统计、分类通知。
- 前台服务、开机恢复、桌面小组件、快捷设置磁贴和 ICS 导出。
- 诊断、加密备份恢复、手动更新检查。
- 手机、平板、折叠屏自适应液态玻璃 UI。

不包含周课表、健康打卡、自动答题、自动考试、自动提交未确认签到，以及音频、直播、测验和普通文档的自动学习。

## 技术栈、架构与内部契约

技术路线锁定为 **Android 原生 Kotlin + Jetpack Compose**。KMP 目前无法带来足够的个人 Android 产品收益；Flutter 会削弱 Miuix、`miuix-blur`、WebView、前台服务、系统小组件和 OEM 后台诊断的原生能力。

截至 2026-10-21 的候选版本如下。全部使用稳定版，不使用动态版本，也不盲目升级：

| 领域 | 方案 |
|---|---|
| 构建 | AGP `9.4.1`、Gradle `9.7.1`、JDK 21、Kotlin `2.4.21` |
| 注解处理 | KSP `2.3.12`；Hilt `2.60.1` |
| Android | `minSdk 29`、`compileSdk 37`、`targetSdk 37` |
| Compose | Compose Multiplatform UI `1.12.2` |
| UI 组件 | Miuix `0.9.4` 全模块，Android 使用 `miuix-ui-android`、`miuix-icons-android`、`miuix-preference-android` |
| 液态玻璃 | 仅 `miuix-blur 0.9.4`；RuntimeShader 要求 API 33+，API 32 仅有 RenderEffect，API 29–31 无模糊 |
| 导航 | `miuix-nav 0.9.4`（零依赖 androidx.navigation3）；闸门失败时回退 Navigation 3 `1.2.0` + NavigationEvent Compose `1.2.0` |
| 生命周期 | Lifecycle `2.11.0`、Activity Compose `1.13.0` |
| 数据 | Room `2.8.5`、DataStore `1.2.1` |
| 后台 | WorkManager `2.12.0`、Glance AppWidget `1.2.0` |
| 网络 | OkHttp `5.5.0`、kotlinx.serialization `1.12.0`、Jsoup `1.23.2` |
| AndroidX | WebKit `1.17.1`、Profile Installer `1.4.1` |
| 设备 | CameraX `1.6.2`、平台/Fused Location、WebView、BiometricPrompt |
| 图片与测试 | Coil `3.6.3`、JUnit、Turbine、MockWebServer、Compose UI Test、Macrobenchmark `1.5.0` |

阶段 2 必须执行真实依赖解析和构建闸门：

- Miuix 各模块以 Compose `1.12.0` 为测试基线；Compose `1.12.2` 只有在 ABI、资源和运行时测试全部通过后保留，否则统一下调并锁定为 `1.12.0`。
- KSP `2.3.12` 与 Kotlin `2.4.21` 必须先通过最小 KSP 项目和 Hilt 生成测试；若失败，回退到 KSP `2.3.10` 与 Kotlin `2.4.20` 的稳定组合，不使用 KAPT。
- AGP `9.4.1`、Gradle `9.7.1`、JDK 21 和 API 37 按官方兼容矩阵锁定。
- `miuix-blur 0.9.4` 在 API 33 设备渲染模糊与高光，在 API 29/31/32 验证能力 gate 不崩溃；`isRuntimeShaderSupported()` 与 `isRenderEffectSupported()` 必须在所有玻璃路径前置判断。
- `miuix-nav 0.9.4` 必须通过返回栈序列化恢复、系统返回与预测返回手势测试；失败则回退 androidx Navigation 3，不允许两套导航并存。
- 生成 Gradle 依赖校验元数据、版本目录和锁文件；后续只接受经过完整测试的稳定补丁升级。

模块按职责划分：

- `app`：Application、单 Activity、`miuix-nav` 路由、权限编排和顶层组合。
- `core:design`、`core:model`、`core:database`、`core:network`、`core:security`、`core:notification`、`core:testing`。
- `data:chaoxing`：登录、课程、签到、学习和校园信息协议适配。
- `feature:home|course|attendance|task|message|settings|diagnostic`。
- `service:runner`：签到监控、学习运行、前台服务、通知动作和 WorkManager 恢复。

数据流固定为 `ViewModel → UseCase → Repository → Gateway → Room/DataStore → Flow → UI`。Compose 页面不能直接解析 HTML、读取 Cookie 或调用上游端点。

内部接口固定为：

- `ChaoxingGateway`：登录、会话校验和业务适配器入口。
- `AttendanceSource` / `AttendanceActionExecutor`：发现和提交签到；提交接口只能接收带用户确认记录的领域命令。
- `LearningSource`：视频心跳、阅读完成和可见 WebView 回退。
- `AcademicContentSource`：课程、资料、作业、考试、成绩和讨论只读接口。
- `AcademicActionGateway`：仅定义未来作业上传和人工提交接口，首版功能开关关闭。
- `BackupRepository`、`UpdateRepository`、`StudyPolicy`、`OperationResult`。
- `GlassCapability`、`GlassStyle`、`MotionLevel`：对 `isRenderEffectSupported()` / `isRuntimeShaderSupported()` 的封装、玻璃强度和动效等级。

关键数据约束：

- 账号唯一键为 `(schoolFid, upstreamUid)`，上限 5 个。
- 课程、资料、作业、考试和学习任务均以 `accountId + remoteId + type` 唯一。
- 签到以 `accountId + upstreamEventId` 唯一；上游无稳定 ID 时使用规范化事件指纹，且必须保存发现该事件的实际账号。
- 提醒以 `itemKey + dueVersion + offsetMinutes` 唯一，截止时间变化时取消旧提醒并生成新提醒。
- 通知以 `deliveryKey` 唯一，同一签到事件只产生一条可见待处理通知。
- 数据库关闭 unknown migration 和破坏性降级；Debug/Release 均导出 Schema 并测试迁移。
- 诊断原始记录保留 30 天、消息中心保留 90 天、学习与签到历史默认保留 365 天；课程缓存过期后继续可读，但必须明确标记缓存时间和“可能已过期”。

## 产品行为、UI 与平台约束

### 账号与登录

- 添加账号时一次只显示一个官方登录 WebView，支持密码、二维码和验证码；应用自身永远不读取或保存登录密码。
- 登录成功后先校验会话，再加密导出该账号 Cookie；WebView Cookie、历史和缓存随后清空，下个账号重新开始。
- 每个账号使用独立 OkHttp CookieJar 和加密会话记录。所有 WebView 操作通过全局互斥锁串行化，并明确切换 Cookie 上下文，禁止两个账号同时使用 WebView。
- WebView 仅允许学习通核心域名、静态资源和已确认登录跳转域名；禁用 JavaScript 桥、文件访问、混合内容和 Release 调试。
- 会话过期只暂停对应账号并通知，不影响其他账号。删除账号时同步清除 Cookie、密钥、队列、统计和后台任务。

### 签到

- 所有有效账号同时监控，但只有真实收到该事件的账号可以进入提交阶段。确认页可以展示其他账号状态，但禁止无关账号提交。
- 产品优先实现轮询基线，再增加 IM 长连接优化；IM 健康时降低协调轮询频率，断线后指数退避并对账号错峰。
- 轮询采用活跃期约 20 秒、空闲期约 60 秒，并加入随机抖动、429 退避、网络切换重置和登录失效暂停。
- 用户确认后再提交普通、签到码、位置、拍照、手势、二维码或签退。
- 位置只使用当前真实定位，拍照只使用 CameraX 当前采集，二维码允许扫描或手动输入载荷；不实现虚拟定位或伪造图片。
- 签到状态固定为 `Discovered → AwaitingConfirmation → Submitting → Succeeded|Failed|Expired|Unknown`。
- “提交中”必须先原子写入数据库。网络超时进入 `Unknown`，再次提交前必须重新查询上游状态；禁止直接重试造成重复签到。
- 每次提交都有操作锁、版本校验和事件过期检查；返回页面、双击按钮和服务重启均不得重复执行。

### 学习

- 仅处理用户选中课程中未完成的视频和阅读任务点。
- 视频通过协议心跳按真实经过时间推进，默认 1x，允许设置 1–2x；请求被拒绝时停止并给出原因。
- 阅读优先调用协议接口；失效时顺序回退到有页面指示和停止按钮的可见 WebView，不依赖后台隐藏 WebView。
- 全局同一时刻只有一个账号、一个任务运行；状态为 `Queued → Running → Paused|Blocked|Completed|Failed`。
- 验证码、登录失效、协议改版或人工操作要求会立即暂停并通知，不无限重试。
- 测验、直播、音频和普通文档明确显示“首版不支持”，不得被误判为已完成。

### 校园信息与提醒

- 课程、资料、作业、考试、成绩和讨论只读展示；所有写操作通过明确的“打开官方页面”按钮完成。
- 作业和考试在截止前 72、24、2 小时提醒，已提交、已过期或截止时间变更时重新计算。
- 声明用户可授权的 `SCHEDULE_EXACT_ALARM`。权限有效时使用精确闹钟；未授权或撤销后使用 `setAndAllowWhileIdle` 近似提醒，并在设置页显示精度状态。
- 系统时间、时区和应用升级后从数据库重建提醒；使用稳定的 PendingIntent 身份避免重复。
- 建立签到、截止日期、学习任务、后台服务、登录失效五个通知渠道，支持分组、免打扰、声音、锁屏摘要隐藏和用途级开关。

### 液态玻璃 UI

- 视觉层只有 Miuix `0.9.4`。所有页面骨架、控件、卡片、列表、表单、设置、弹窗、抽屉、徽标必须使用 Miuix 组件；禁止自研 `Glass*` 组件、禁止第二套设计语言、禁止绕过 Miuix 主题 token 自定配色。
- 唯一允许的玻璃实现是 `miuix-blur` 的 Modifier（`textureBlur`、`drawBackdrop`、`progressiveTextureBlur`、`Highlight`），且只能包在 Miuix 容器外层，不改变其内部排版、字号、配色与交互。
- 组件映射固定为：`Scaffold` 作为唯一页面骨架（同时承载全部 Overlay/Window 弹层）；顶部首页 `TopAppBar`（大标题、滚动折叠）、二级页 `SmallTopAppBar`；手机底栏 `FloatingNavigationBar`；平板侧栏 `NavigationRail`（可展开）；FAB `FloatingActionButton`；内容 `Card`/`Surface`/`BasicComponent`；表单 `TextField`/`Switch`/`Slider`/`NumberPicker`/`*Preference`；弹层 `OverlayDialog`/`OverlayBottomSheet`/`OverlayListPopup`；状态 `Badge`/`Tooltip`/`Snackbar`。
- 悬浮形态：手机默认 `FloatingNavigationBar`（2–5 项，仅图标，label 供无障碍与选中提示）；FAB 使用 `FloatingActionButton` 且不随滚动隐藏；平板 `NavigationRail`。底栏提供三档显示设置：仅图标（悬浮）、图标+文字、仅选中项文字；后两者使用固定 `NavigationBar`，形态随设置切换。顶部不使用悬浮胶囊，也不采用 `FloatingToolbar` 充当标题栏。
- 主导航只点击切换，不横滑换页；`miuix-nav` 的滑动转场只用于页面层级 push/pop，不用于 Tab 切换。
- FAB 只在首页开始学习、课程刷新、签到检查和任务暂停/继续出现，并保持常驻。
- 玻璃分级已冻结：API 33+ 使用 `textureBlur` + `Highlight.GlassStroke*`，可选 `rememberTiltLight`；API 32 使用 `drawBackdrop` + `colorFilter`/`colorControls`（无模糊）；API 29–31 不做背景采样，使用半透明 `surfaceContainer` + 阴影 + 描边。`minSdk` 保持 29，不因玻璃提升。任何玻璃调用前必须通过 `isRuntimeShaderSupported()` / `isRenderEffectSupported()`。
- 采样根唯一：`rememberLayerBackdrop()` 只在内容根创建一次，`layerBackdrop` 包裹滚动内容并在 `onDraw` 先画不透明底色；玻璃层不能采样自身；普通卡片、列表项和页面主体禁止逐项模糊。
- 玻璃容器背景必须为 `Color.Transparent` 或对应低 alpha，否则纯色会遮挡模糊；玻璃上的文字使用 Miuix 主题色 token，保证对比度。
- 后台、省电模式、减少动画、GPU 压力或帧时间超阈值时，将 `textureBlur(enabled = false)` 并回退到半透明着色；`progressiveTextureBlur` 只用于边缘条带，不用于大面积填充。
- 视觉基线使用 4dp 网格、16dp 常规边距、48dp 最小触控区域，手机单栏、`600–839dp` 双栏、`≥840dp` 多栏；圆角、阴影、字阶一律取 Miuix `*Defaults`，覆盖值必须经 M1 原型确认后写入设计 Token。
- 明暗与取色使用 `MiuixTheme` + `ThemeController`（`System`/`Light`/`Dark`/`MonetSystem`/`MonetLight`/`MonetDark`）；四档动效与四档玻璃强度映射到 Miuix 的颜色、圆角、模糊半径与 `enabled`，不新增自定义视觉参数。
- 文字与玻璃底色必须有实际对比度兜底；亮暗主题均达到正文 4.5:1、图形和控制 3:1。
- 图标优先使用 `MiuixIcons`；应用图标、启动页和品牌元素使用独立设计，不使用“学习通”官方商标或暗示官方背书。

页面覆盖登录与账号、首页、课程列表/详情、签到列表/详情/确认、任务运行/队列/历史、消息中心、我的、权限、外观、通知、自动化、诊断、备份、更新、空状态、错误状态和登录失效。

主导航、响应式侧轨、首页信息块顺序与玻璃默认值见 `docs/UI_BASELINE.md`；逐页结构、状态与交互见 `docs/UI_PAGES.md`。三者与本文件的 UI 约束同属冻结基线；冲突时以本文件为准。

正式编码前必须完成可点击 HTML 原型，覆盖上述页面、手机/平板、浅色/深色、玻璃三级降级、四档动效、200% 字体、权限拒绝、离线、提交中、未知结果和服务受限状态。原型确认后冻结颜色、字号、间距、圆角、玻璃参数和响应式断点。

### 后台与权限

- `AttendanceMonitorService` 使用 `specialUse` 前台服务类型，承载最多 5 个账号的签到监控；仅在用户显式授权通知和后台监控后启动。
- `StudyRunnerService` 使用 `dataSync` 前台服务类型。Android 15+ 后台累计运行上限为 6 小时/24 小时，接近上限时保存断点、停止并通知用户，下次由用户恢复。
- 普通进程终止时尽量续跑；设备重启后 `specialUse` 服务尝试恢复签到监控，但 `dataSync` 学习任务只恢复为暂停队列，等待用户点击“继续”。
- `WorkManager` 只做健康检查、提醒重建和可延迟维护，不承担 20 秒级签到轮询。
- 用户可以打开系统电池白名单和 HyperOS 自启动设置，但应用不调用高敏感的免优化授权弹窗，也不承诺系统不会终止进程。
- 必须声明的权限包括网络、通知、相机、定位、前后台服务、`FOREGROUND_SERVICE_SPECIAL_USE`、`FOREGROUND_SERVICE_DATA_SYNC`、`RECEIVE_BOOT_COMPLETED`、`SCHEDULE_EXACT_ALARM`、生物识别和更新安装所需权限。
- 不申请悬浮窗、无障碍、读取所有应用、Root、Shizuku、任意文件访问或后台位置权限。

### 安全、备份与更新

- Android 自动云备份关闭。Cookie、会话和密钥使用 Android Keystore 加密；Room 只保存应用私有数据，不记录密码、Cookie、签到码、完整响应体或身份敏感日志。
- 生物识别应用锁使用 BiometricPrompt；设备支持时允许系统设备凭据兜底，不支持生物识别时不提供伪安全锁。应用锁只保护 UI，不阻止已经授权的后台服务。
- 加密备份使用版本化 `BackupEnvelopeV1`：
  - 随机生成 256-bit 备份主密钥。
  - 主密钥分别由 Argon2id 密码键和 256-bit 恢复码封装。
  - 负载使用 AES-256-GCM 和认证头部加密。
  - 首次创建备份时只展示一次恢复码并要求用户确认；恢复码可再次解锁对应备份文件。
  - 备份包含账号标识、设置、课程缓存、队列、历史和统计，排除登录会话、Keystore 密钥、WebView 数据和生物识别配置。
  - 恢复先预览版本和内容，再在临时数据库校验后原子替换；错误密码、篡改或高版本 Schema 不得产生部分恢复。
- 更新检查只在用户点击时访问公开 GitHub Releases API。下载后校验 SHA-256、包名、版本号和固定的 APK 证书指纹，再打开系统安装器；不静默安装、不在后台定时联网更新。
- Release 签名密钥保存在仓库外，通过本机环境变量或加密 CI Secret 注入，绝不提交仓库；丢失密钥将导致无法覆盖升级。
- `cxOrz/chaoxing-signin` 为 MIT 且当前归档，仅参考协议思想和交互；GPL-3.0 的 `chaoxing-sign-app` 等仓库不复制代码。明确生成第三方 NOTICE 和许可证清单。

## 分步开发里程碑

| 阶段 | 工期 | 主要交付物 | 退出条件 |
|---|---:|---|---|
| M0 需求冻结 | 1 天 | 本终审计划、需求矩阵、风险登记、旧方案废弃记录 | 所有产品与安全选择无待定项 |
| M1 HTML 交互原型 | 5–7 天 | 手机/平板完整原型、Miuix 组件级还原、设计 Token、玻璃与动效预览、状态矩阵 | 用户确认布局、导航和视觉；设计基线冻结 |
| M2 工程与依赖闸门 | 4–6 天 | 模块骨架、版本目录、CI、Lint、Detekt、签名配置、依赖校验、最小应用 | Debug/Release 可安装；Miuix、`miuix-blur`、`miuix-nav`、Hilt、KSP、Room 全部构建通过 |
| M3 协议纵向切片 | 7–10 天 | 官方 WebView 登录、Cookie 隔离、一个账号课程列表、一项视频、一项阅读、一项只读校园数据 | 端到端真实账号验证通过；无 Root/服务端依赖；失败能分类 |
| M4 基础架构与 UI 框架 | 8–10 天 | 主题、五个 Tab、`FloatingNavigationBar`/`NavigationRail`、`FloatingActionButton`、玻璃修饰层、Room/DataStore/错误体系、演示数据和截图测试 | API 29/31/33/最新版玻璃降级通过；导航、FAB 和语义正确 |
| M5 账号与校园只读 | 8–12 天 | 5 账号管理、账号切换、全部只读信息、消息中心、三级提醒、本地统计 | 多账号不串号；精确/近似提醒、时区和登录失效测试通过 |
| M6 签到系统 | 10–15 天 | 先完成轮询基线，再接 IM；七类签到、确认页、状态机、去重、幂等和安全恢复 | 无未确认提交；重复请求不导致重复签到；单账号失效不影响其他账号 |
| M7 学习引擎 | 8–12 天 | 每账号课程选择与拖动队列、视频心跳、阅读、倍速、策略、暂停恢复、可见 WebView 回退 | 全局只运行一个账号；测验/直播/音频/文档被正确阻断；断点可恢复 |
| M8 系统集成 | 6–10 天 | 两类前台服务、Boot Receiver、WorkManager、通知动作、小组件、磁贴、ICS、OEM 引导 | Doze、重启、网络切换、通知拒绝、精确闹钟撤销和 6 小时限制均有可解释状态 |
| M9 稳定化与 1.0 发布 | 10–15 天 | 7 天稳定性、R8、Baseline Profile、安全审计、备份/更新、发布签名和文档 | 阻断缺陷为零；敏感日志为零；APK、哈希、许可证、故障排查和安装说明齐全 |

总投入约为 **67–98 个工作日**。一名熟悉 Android、Compose 和协议逆向的开发者预计需要 **14–20 周**；平台大幅改版、真实签到实例不足或设备验证延误会增加时间，不能以压缩测试替代进度。

阶段必须顺序执行。M2 依赖闸门失败时先解决版本组合；M3 证明登录或核心协议不可实施时暂停后续开发并重新评估接入路径。M6 必须先交付轮询签到，再接入 IM，避免长连接阻塞基础签到。

## 测试、验收与运行假设

核心测试和验收标准：

- 依赖：干净环境可从零构建 Debug/Release，依赖校验、R8、资源压缩和四个 API 等级安装测试通过。
- UI：截图覆盖手机、平板、折叠屏、浅深色、动态色、三级玻璃、四档动效、省电和减少动画；200% 字体无截断，TalkBack 可完成登录、签到确认、暂停和恢复。
- 性能：API 33 参考设备 Release 冷启动 P95 低于 3 秒，核心列表卡顿帧低于 5%，前台峰值内存目标低于 250 MB；后台、省电和减少动画时停止持续 `miuix-blur` 着色器。
- 电量：屏幕关闭、8 小时无学习时，1 账号后台耗电目标不超过 6%，5 账号不超过 10%；结果在固定参考设备记录并作为后续回归基线。
- 协议：覆盖 Cookie 过期、验证码、429、5xx、HTML 改版、域名迁移、限流、空数据和字段缺失；解析失败返回明确状态，不猜测数据。
- 多账号：连续切换 5 个账号并进行并发请求，课程、Cookie、签到、通知和学习任务不得串号；WebView 串行锁必须经过压力测试。
- 签到：覆盖七种类型、过期、重复发现、部分账号失败、无定位、拒绝相机、二维码失败、网络超时和结果未知；同一事件只能成功提交一次，未经确认不能自动提交。
- 学习：覆盖 1x、1.1x、2x、可控时钟、断网、后台、暂停恢复、WebView 回退和数据同步服务超时；同一时刻只能存在一个学习运行。
- 通知：覆盖 72/24/2 小时、精确权限允许/拒绝/撤销、时区变化、夏令时、重复重建、免打扰和锁屏隐私；日程修改后旧闹钟不得残留。
- 后台：覆盖进程终止、系统重启、Doze、网络切换、强制停止和 HyperOS 清理。强制停止后不自动启动是预期行为；重启后签到服务尽力恢复，学习队列保持暂停。
- 安全：确认密码不落盘、Cookie 加密、日志脱敏、WebView 白名单、应用备份关闭、数据库迁移不丢数据、错误密码和篡改备份无法解密。
- 更新：覆盖无更新、断网、GitHub 限流、哈希不符、包名不符、签名指纹不符和系统拒绝安装；任何验证失败都不得打开安装器。
- 发布：Baseline Profile、Macrobenchmark、Schema 迁移测试、第三方许可证报告和签名 APK SHA-256 进入发布包。
- 7 天持续测试要求：无崩溃、无无限重试、无 Token 泄漏、无账号串扰、无重复签到、无错误完成不支持的任务；服务恢复后签到事件和学习队列状态正确。

最终假设与边界：

- 项目仅面向用户自己的账号、个人研究和普通侧载，不公开到应用商店；10 级以上 Android 为支持范围。
- 学习通内部端点没有兼容性承诺，任何“实时签到”都只能尽力而为；应用必须显示 IM 连接、轮询、精确提醒和 OEM 后台限制的真实状态。
- GitHub Release 仓库必须公开可读；若仓库保持私有，应用内检查更新自动隐藏，只提供项目主页入口。
- 首版仅提供中文界面，所有提交类操作必须由用户确认。
- 备份会包含学习记录但不会包含登录状态；恢复后需要重新登录账号。
- 若后续公开分发，必须重新审查平台条款、`specialUse` 前台服务用途、精确闹钟声明、隐私说明和分发主体；这些不属于 1.0 个人侧载范围。
