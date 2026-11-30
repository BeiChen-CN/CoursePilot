# CoursePilot 决策记录（ADR）

- 基线：`docs/PLAN.md`（M0 冻结）
- 本文件只做两件事：记录被废弃的方案，关闭终审计划中尚未给出确定值的实现级选择。
- 规则：ADR 一旦标注“已冻结”，变更必须写明取代它的新 ADR 与影响范围；不得静默修改。

## ADR-000 废弃旧只读助手方案与旧计划

- 状态：已废弃（2026-10-21）
- 决策：`FEASIBILITY_AND_PLAN.md` 所描述的“纯只读助手”定位作废，由 `docs/PLAN.md` 完整取代。
- 废弃原因：
  1. 定位过时：只读浏览无法覆盖签到与学习任务，产品价值不足。
  2. 缺少多账号会话隔离、签到幂等、后台模型、依赖版本闸门，无法直接实施。
  3. 依赖清单缺少 KSP、WebKit、Glance、Profile Installer，工程无法构建。
- 保留内容：官方 WebView 登录、Cookie 导出、只读校园信息的思路被终审版吸收。
- 迁移动作：仓库当前为空，无代码需要迁移；旧文档不保留副本，只保留本条废弃记录。

## ADR-001 技术路线：原生 Kotlin + Compose

- 状态：已冻结
- 决策：Android 原生 Kotlin + Jetpack Compose（Compose Multiplatform UI 制品），单 Activity。
- 否决：KMP（无 Windows/macOS 客户端需求，收益不足）；Flutter（削弱 Miuix、`miuix-blur`、WebView、前台服务、小组件与 OEM 诊断能力）。
- 影响：所有 UI、服务、系统集成均按 Android 原生能力实现。

## ADR-002 应用身份、分发与仓库形态

- 状态：已冻结
- 决策：
  - 包名 `app.coursepilot.android`，不可变更（变更即视为新产品，签名与升级链断开）。
  - 正式显示名为「课栈」。显示名独立于包名和签名。
  - 源码和 Releases 统一发布到 [GitHub 仓库](https://github.com/BeiChen-CN/CoursePilot-Releases)。Releases 提供签名 APK、SHA-256 和第三方许可清单。
  - 不发布到任何应用商店。
- 推论：应用内更新检查可用（UPD-01..04）；若届时公开 Releases 不可行，则按 UPD-05 隐藏入口。
- 应用自身源码公开可查阅，暂未采用开源许可证。第三方组件依各自许可证使用。

## ADR-003 依赖基线与回退规则

- 状态：已冻结
- 决策：以 `docs/PLAN.md` 版本表为准，全部稳定版、无动态版本。
- 回退规则（按顺序尝试，命中即锁定）：
  1. Compose：`1.12.2` 通过 ABI/资源/运行时测试则保留，否则统一降到 `1.12.0`。
  2. KSP/Kotlin：`2.3.12 + 2.4.21` 通过最小 KSP 与 Hilt 生成则保留，否则回退 `2.3.10 + 2.4.20`。
  3. 导航：`miuix-nav 0.9.4` 通过返回栈与手势测试则保留，否则回退 androidx Navigation 3 `1.2.0`。
  4. UI 模块：Miuix 各模块版本必须一致（同一 `0.9.4`），不允许混用 `miuix-ui` 与 `miuix-blur` 的不同版本。
  5. 禁止 KAPT；禁止 alpha/beta/RC 依赖。
- 产物：Gradle 依赖校验元数据 + 版本目录 + 锁文件，全部入库。

## ADR-004 前台服务拆分

- 状态：已冻结
- 决策：
  - `AttendanceMonitorService`：`specialUse`，承载最多 5 账号签到监控，用户显式授权后启动。
  - `StudyRunnerService`：`dataSync`，承载唯一学习运行；接近 6h/24h 限额时保存断点、停止、通知。
  - 启动来源：Boot Receiver 只恢复 `specialUse`；`dataSync` 只由用户点击“继续”启动。
- 理由：Android 15 起 `dataSync` 受每日时长限制且不允许从 `BOOT_COMPLETED` 启动，混在一个服务里会同时失去签到恢复能力和学习时长额度。

## ADR-005 签到提交安全模型

- 状态：已冻结
- 决策：
  - 状态机严格为 `Discovered → AwaitingConfirmation → Submitting → Succeeded | Failed | Expired | Unknown`；`Succeeded/Failed/Expired` 为终态，`Unknown` 只能通过上游回查离开。
  - `Submitting` 必须先原子落库（含事件版本与确认记录 ID），之后才发请求。
  - `Unknown` 回查：最多 3 次，间隔 5s / 15s / 45s；全部失败则保持 `Unknown` 并标记“需人工处理”，禁止自动重提。
  - 人工重试只允许在回查明确返回“未签到”后，由用户再次确认。
- 理由：唯一比“漏签”更糟的结果是“跨账号签错”或“重复签到”。

## ADR-006 签到事件指纹

- 状态：已冻结
- 决策：无稳定 `upstreamEventId` 时，指纹字段固定为
  `type | courseId | activityId | utcMinuteBucket(±5min) | teacherOrLocationSignature`，
  全部规范化后取 SHA-256；指纹在落库后不可变。
- 冲突处理：同一指纹但上游字段显著不同（如位置不同）时保留两条，交由用户选择，不做自动合并。
- 理由：字段一旦变动就会导致重复事件或漏判，必须在 M6 前冻结。

## ADR-007 WebView 会话隔离

- 状态：已冻结
- 决策：全局单例互斥锁串行所有 WebView 操作；每次进入前显式设置 Cookie 上下文并在退出后清空；每账号独立 OkHttp CookieJar。
- 禁止：两个账号同时持有 WebView、跨账号复用 CookieManager 状态、在 WebView 中注入 JavaScript 桥。
- 验证：5 账号并发登录/浏览压力测试作为 M5 闸门。

## ADR-008 备份信封与 Argon2 实现

- 状态：已冻结
- 决策：
  - `BackupEnvelopeV1`：随机 256-bit 主密钥；主密钥分别用 Argon2id 密码键与 256-bit 恢复码封装；负载 AES-256-GCM + 认证头。
  - Argon2id 采用 BouncyCastle `Argon2BytesGenerator`（纯 JVM，无 NDK），参数在参考机实测后固定并写入信封头，保证跨版本可解。
  - 恢复码一次性展示，应用不保存恢复码明文；恢复码可离线解锁对应备份文件。
- 理由：Android 平台无内置 Argon2 API；bcprov 可在 minSdk 29 下运行且无原生构建负担。

## ADR-009 提醒精度与重建

- 状态：已冻结
- 决策：有 `SCHEDULE_EXACT_ALARM` 时用精确闹钟；无权限时用 `setAndAllowWhileIdle` 近似，并在设置页显示当前精度。系统时间、时区、DST、应用升级后从数据库全量重建；PendingIntent 使用稳定 requestCode + 数据 URI 作为身份。
- 请求时机：仅在用户首次创建课堂提醒且进入提醒设置页时引导，不主动重复弹窗。

## ADR-010 ICS 导出权限边界

- 状态：已冻结
- 决策：ICS 以文件形式生成，经 `FileProvider` + `ACTION_SEND` 交给用户；不申请 `READ_CALENDAR`/`WRITE_CALENDAR`，不直接写系统日历。

## ADR-011 `specialUse` 前台服务声明

- 状态：已冻结
- 决策：manifest 中除 `FOREGROUND_SERVICE_SPECIAL_USE` 权限外，必须声明
  `<property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" android:value="attendance-monitoring" />`。
- 理由：Android 14+ 对 `specialUse` 类型要求该 property，缺失会启动失败；与是否上架无关。

## ADR-012 玻璃渲染边界

- 状态：部分被 ADR-021 取代（组件来源与依赖改为 Miuix 独占；采样根、降级时机、性能约束继续有效）
- 决策（具体实现由 ADR-021 承接）：内容区仅一个 `rememberLayerBackdrop()` 采样根；玻璃层不采样自身；卡片与列表项不逐项模糊。降级按 API 33+/32/29–31。后台、省电、减少动画、帧时间超阈值时关闭持续着色器。
- 视觉参数（颜色、字号、圆角、玻璃强度映射、断点取值）不在 M0 冻结，由 M1 原型冻结。

## ADR-013 恢复后缺失会话的账号状态

- 状态：已冻结
- 决策：新增 `SessionState = Active | Expired | Missing`。备份恢复产生的账号为 `Missing`，界面显示“需重新登录”，后台不发起任何请求，可删除或重新登录。`Missing` 账号不计入签到监控的有效账号集合。

## ADR-014 生物识别边界

- 状态：已冻结
- 决策：应用锁使用 BiometricPrompt。API 30+ 允许 `DEVICE_CREDENTIAL` 兜底；API 29 仅 `BIOMETRIC_STRONG`。无生物识别硬件时不提供替代密码锁。应用锁只保护 UI，不停止已授权的前台服务。

## ADR-015 第三方代码边界

- 状态：已冻结
- 决策：`cxOrz/chaoxing-signin`（MIT，已归档）仅参考协议思路与交互，不整体引入；`chaoxing-sign-app` 等 GPL-3.0 仓库不复制任何代码。所有第三方依赖生成 NOTICE 与许可证清单。

## ADR-016 数据保留与时间基准

- 状态：已冻结
- 决策：全部时间以 UTC 存储，展示按系统时区换算；上游无时区信息时按 `Asia/Shanghai` 解析。保留周期：诊断原始记录 30 天、消息中心 90 天、学习与签到历史 365 天。课程缓存过期后继续可读，但必须显示缓存时间与“可能已过期”。

## ADR-017 参考设备与性能口径

- 状态：已冻结
- 决策：
  - 玻璃降级与观感：API 29、31、33 各一台设备（模拟器可用于 29/31，33 优先物理机）。
  - 性能与电量基线：仅在一台 API 33 物理参考机记录，机型在 M4 开始时写入 ADR 附录；所有数字只在同一设备比较。
  - 最新 API 模拟器仅用于安装与崩溃冒烟，不参与性能结论。

## ADR-018 通知渠道标识

- 状态：已冻结
- 决策：渠道 ID 固定为 `attendance`、`deadline`、`study`、`service`、`session`。ID 一旦发布不可改名，只能新建渠道并迁移开关状态。

## ADR-019 无遥测

- 状态：已冻结
- 决策：应用不包含任何分析 SDK、崩溃上报或远程日志；诊断数据仅本地保存与本地导出。

## ADR-020 语言与文案

- 状态：已冻结
- 决策：首版仅 `zh-CN`，默认资源即中文；不提供英文占位。所有错误文案必须包含“发生了什么 + 下一步能做什么”。

## ADR-021 视觉层 Miuix 独占，玻璃仅用 miuix-blur

- 状态：已冻结（2026-10-21，用户指令）
- 决策：
  1. 视觉层只允许 Miuix `0.9.4`。所有页面骨架、控件、卡片、列表、表单、设置、导航、弹窗、抽屉、徽标必须使用 Miuix 组件；禁止自研 `Glass*` 组件、禁止第二套设计语言、禁止绕过 Miuix 主题 token 自定配色。
  2. 移除 Backdrop `2.0.1` 依赖。玻璃只由 `miuix-blur-android 0.9.4` 的 Modifier 实现：`textureBlur`、`drawBackdrop`、`progressiveTextureBlur`、`Highlight`。
  3. 玻璃 Modifier 只能包在 Miuix 容器外层；不得改变组件内部排版、字号、配色与交互。
  4. 组件映射：`Scaffold` 为唯一页面骨架并承载全部弹层；首页顶部 `TopAppBar`（大标题、滚动折叠），二级页 `SmallTopAppBar`；手机底栏 `FloatingNavigationBar`；FAB `FloatingActionButton`；平板 `NavigationRail(state = rememberNavigationRailState())` 可展开；内容 `Card`/`Surface`；表单 `TextField`/`Switch`/`Slider`/`NumberPicker`/`*Preference`；弹层 `OverlayDialog`/`OverlayBottomSheet`/`OverlayListPopup`；状态 `Badge`/`Tooltip`/`Snackbar`。
  5. 悬浮栏与 FAB 的玻璃做法：`FloatingNavigationBar(color = Color.Transparent)` 与 `FloatingActionButton(containerColor = Color.Transparent)` 外层套 `textureBlur(backdrop, shape, highlight = Highlight.GlassStrokeMiddleLight/Dark)`；纯色背景会遮挡模糊，必须置空或低 alpha。顶部不使用悬浮胶囊，`FloatingToolbar` 不充当标题栏。
  6. 能力分级：API 33+ 模糊 + 高光（`isRuntimeShaderSupported()`）；API 32 仅 `drawBackdrop` + colorFilter（`isRenderEffectSupported()`）；API 29–31 无采样，使用半透明 `surfaceContainer` + 阴影 + 描边。任何模糊调用必须 gate，否则低版本崩溃。
  7. 视觉参数（圆角、字号、间距、玻璃强度映射、断点取值）仍由 M1 原型冻结；默认值直接取 Miuix `*Defaults`（如 `FloatingNavigationBarDefaults.HorizontalOutSidePadding = 36.dp`、`FloatingToolbarDefaults.CornerRadius = 50.dp`），覆盖值必须写入设计 Token。
- 理由：用户要求 UI 必须使用 Miuix、不得采用自定义视觉；miuix-blur 是 Miuix 官方玻璃实现，能同时满足“液态玻璃”和“单一设计语言”。
- 影响：`core:design` 不再包含自研玻璃组件，只保留 Miuix 主题包装、玻璃 Modifier 封装与能力判断；`GlassCapability` 改为对 `isRenderEffectSupported()` / `isRuntimeShaderSupported()` 的封装。

## ADR-022 导航运行时使用 miuix-nav

- 状态：已冻结
- 决策：使用 `miuix-nav 0.9.4`（零依赖 androidx.navigation3），路由层级标注 `@Serializable` 并继承 `NavKey`，`rememberNavBackStack<Route>(Route.Home)` 必须传路由超类型。
- 回退：若 M2 中 `miuix-nav` 的返回栈恢复、系统返回或预测返回测试失败，回退 androidx Navigation 3 `1.2.0` + NavigationEvent Compose `1.2.0`，并删除 miuix-nav 依赖；不允许两套导航并存。
- 理由：0.9.4 已移除 `miuix-navigation3-ui`，继续使用 Navigation 3 会多一层适配且与 Miuix 的转场/手势不一致。
- 约束：主导航 Tab 切换不使用 `miuix-nav` 的滑动转场，避免与“禁止横滑换页”冲突。

## ADR-023 主导航结构、首页层级与侧轨展开策略

- 状态：已冻结（2026-10-21）
- 决策：
  1. 五个 Tab 固定为 **首页 / 课程 / 签到 / 任务 / 我的**，图标依次为 `MiuixIcons.Home`、`Notes`、`Location`、`Tasks`、`Contacts`；消息中心不做第六个 Tab。
  2. 首页信息块顺序固定为：全局状态条 → 账号切换 → 签到紧急横幅 → 学习运行卡片 → 近期截止 → 本周概览 → 空状态。
  3. 玻璃强度默认“自动”；自动档按 API 33+/32/29–31 三档，连续 3 秒帧时间 P90 > 12ms 即降档。
  4. **对“可展开 NavigationRail”的修正**：仅 `≥840dp` 使用可展开重载并默认展开 240dp；`600–839dp` 使用固定收起重载（80dp），不提供展开按钮。
- 理由（第 4 条）：700dp 屏幕展开 240dp 侧轨后，内容区约剩 430dp，双栏无法成立，列表会退化为单栏；默认展开会直接破坏 M4 的响应式验收。保留可展开能力，但限制在真正宽屏。
- 影响：`docs/UI_BASELINE.md` 成为 M1 的结构基线；M1 只补视觉参数，不再改变 Tab、顺序与断点行为。

## ADR-024 底栏显示模式三档与形态切换

- 状态：已冻结（2026-10-21）
- 事实：`FloatingNavigationBarItem` 的 `label` 仅作为 `contentDescription`，不渲染文字；`NavigationBarDisplayMode` 仅有 `IconOnly`、`IconAndText`、`IconWithSelectedLabel`，不存在纯文字模式（已核对 v0.9.4 源码）。
- 决策：
  1. 设置项提供三档：仅图标（默认，`FloatingNavigationBar`，悬浮 + 玻璃）、图标+文字（`NavigationBar`，`IconAndText`，贴底 + 玻璃）、仅选中项文字（`NavigationBar`，`IconWithSelectedLabel`，贴底 + 玻璃）。
  2. 形态随模式切换；切换保留当前 Tab 与返回栈，使用 150–200ms 淡入，不做位移。
  3. 固定栏模式必须 `color = Color.Transparent`、`showDivider = false`，外层套 `textureBlur`；顶部圆角 24dp。
  4. 不实现纯文字模式；若后续坚持，必须另立 ADR 豁免 Miuix 独占约束。
- 理由：三档全部落在 Miuix 原生 API 内，既满足“可读性可选”，又不引入自绘导航项。

## ADR-025 视觉 Token：单一种子色、零字号覆盖、默认圆角

- 状态：已冻结（2026-10-21）
- 决策：
  1. 关键色只开放一个 seed，默认 `#3482FF`，由 `ThemeController(keyColor, TonalSpot, Spec2021)` 派生亮/暗两套 56 个语义色；不手写 `lightColorScheme`/`darkColorScheme`。
  2. 自定义色 + 跟随明暗必须使用 `ColorSchemeMode.MonetSystem`：源码中 `System` 分支直接返回 `lightColors/darkColors`，完全忽略 `keyColor`。
  3. 字号零覆盖，全部使用 `MiuixTheme.textStyles` 的 14 档；只维护控件到档位的映射。
  4. 卡片不传 `cornerRadius`，使用 `CardDefaults.CornerRadius = 16.dp`；对话框用默认 32dp。
  5. 所有 `Card` 必须显式 `insideMargin = PaddingValues(16.dp)`，因为 `CardDefaults.InsideMargin` 实际为 `PaddingValues(0.dp)`。
- 理由：56 个语义色手写不可维护且极易破坏对比度；覆盖字号会让组件内外同一档位不一致；圆角覆盖没有任何收益。
- 影响：`core:design` 只保留 `ThemeController` 配置、档位映射常量与 Card 包装，不产生新色板或新字阶。

## ADR-026 页面结构五项选择

- 状态：已冻结（2026-10-21）
- 决策：
  1. 课程详情：概要卡 + `TabRow` 六项（任务点/资料/作业/考试/成绩/讨论），标签横向可滚动。
  2. 签到确认：单页表单 + 底部固定提交栏；事件、发现账号、载荷、结果同屏。
  3. 任务页：`TabRow` 三项（运行中/队列/历史）。
  4. “我的”：单页分组 `Preference` 列表，不使用九宫格。
  5. 首页账号切换：单行 `ArrowPreference` + `OverlayListPopup`。
- 理由：手机首屏路径最短；课程六类信息需要显式分区而不是无限滚动；签到提交必须让“账号 + 事件 + 载荷”同时可见以降低错签风险；设置项数量不足以支撑九宫格。
- 影响：`docs/UI_PAGES.md` 成为页面级基线；M1 原型必须逐页覆盖，M4 实现不得改变分区方式。

## ADR-027 底栏项目可配置，默认四项

- 状态：已冻结（2026-10-21）
- 决策：
  1. 底栏项目从五个固定项改为可配置集合，默认显示：首页、课程、签到、任务。
  2. “我的”默认不在底栏，改为顶栏头像入口常驻；用户可自行把它加回底栏。
  3. 可配置范围 2–5 项；首页不可关闭；顺序固定，不开放拖拽。
  4. 当前选中的 Tab 被关闭时立即回退首页。
  5. 签到不在底栏时，待处理数量合并到顶栏头像 `Badge`；登录失效同样合并。
- 理由：四项宽度 252dp，360dp 屏余 54dp，彻底消除五项的窄屏压力；设置是低频入口，放顶栏不损失可达性；保留 5 项能力满足“全部显示”的用户。
- 影响：`UI_BASELINE.md` 的 Tab 表增加“默认显示”列；`UI_PAGES.md` 所有一级页顶栏增加头像入口；“我的 → 外观”增加底栏项目开关。

## ADR-028 M1 原型确认与玻璃验收转移

- 状态：已冻结（2026-10-22，用户确认）
- 决策：
  1. M1 原型通过。用户接受：文字模式贴底栏的形态跳变、底栏标签固定 11px、840dp 展开侧轨挤压双列、签到确认页隐藏导航。
  2. 玻璃的“液态”真实观感**不在 M1 验收范围**：HTML 的 `backdrop-filter` 无法代表 `miuix-blur` 的 RuntimeShader。M1 只验证三档行为（有模糊 / 无采样 / 无模糊）与信息层级。
  3. 玻璃强度与折射效果的最终验收转移到 M2/M4 真机：M2 闸门确认 API 33 设备可渲染，M4 按 UI-07/UI-08/UI-19 验收。
  4. `prototype/` 作为结构基线保留，不再迭代视觉；后续修改只能来自真机验收结论。
- 影响：M1 退出闸门关闭；M2 可以开始。若真机上玻璃观感不达预期，按 ADR-021 调整 `blurRadius` 与 `Highlight`，不回改原型。

## ADR-029 Gradle 版本调整为 9.7.1

- 状态：已冻结（2026-10-22）
- 决策：Gradle Wrapper 使用 `9.7.1`，替代计划中的 `9.6.0`。
- 理由：
  1. `9.6.0` 的 distribution 在本机下载超时（wrapper 10s 超时，重试仍失败），本地只有空 `.part`。
  2. `9.7.1` 已完整缓存（149–163MB，含 `.ok`），且正是 Miuix `0.9.4` 官方发布所用的 Gradle 版本。
  3. 属于补丁级调整，符合 ADR-003 的“经过完整测试的稳定版本”原则；AGP `9.4.1` 与 JDK 21 不变。
- 影响：`PLAN.md` 构建行更新为 `9.7.1`；其余版本不动。若 9.7.1 构建失败，回退本地已缓存的 `9.5.1`。

## ADR-030 项目路径必须是 ASCII

- 状态：已冻结（2026-10-22）
- 事实：AGP 9.4.1 在包含中文目录名的工程路径下抛出 `StopExecutionException: Your project path contains non-ASCII characters`，构建在配置阶段终止。
- 决策：Windows 下将工程放在仅含 ASCII 字符的路径，例如 `C:\dev\CoursePilot`。
- 否决：`android.overridePathCheck=true` 只是压制检查，官方明确说明非 ASCII 路径会导致构建失败，aapt2、资源合并、R8 与 JNI 阶段仍可能出问题。
- 影响：`local.properties` 与新路径一致；`prototype/` 与 `docs/` 一并迁移；不再从中文路径构建。

## ADR-031 AGP 9 内置 Kotlin 与 Miuix 的版本冲突

- 状态：已冻结（2026-10-22，临时方案）
- 事实：
  1. AGP 9.0+ 默认启用内置 Kotlin，拒绝 `org.jetbrains.kotlin.android` 插件。
  2. AGP 9.4.1 捆绑 KGP `2.2.10`；Miuix `0.9.4` 用 Kotlin `2.4.20` 编译，Kotlin 2.2 编译器无法读取 2.4 metadata。
  3. 官方没有提供覆盖内置 Kotlin 版本的属性。
- 决策：设置 `android.builtInKotlin=false` 与 `android.newDsl=false`，保留 Kotlin `2.4.21` 插件、Compose 插件与 KSP `2.3.12`。
- 后果：这是 AGP 10 会移除的临时开关。M9 发布前必须二选一：升级到内置 Kotlin ≥2.4 的 AGP，或整体迁移到内置 Kotlin 并同步升级 Miuix 的编译基线。
- 记录：风险 R-31。

## ADR-032 玻璃采样根与覆盖层必须分离

- 状态：已冻结（2026-10-22，实测）
- 事实：把 `Scaffold.bottomBar` 直接放进 `layerBackdrop` 子树，会让玻璃栏被采样进自己的 backdrop，RenderThread 递归渲染后 `SIGSEGV / SEGV_ACCERR`，应用启动即崩溃。
- 决策：
  1. `Modifier.layerBackdrop(backdrop)` 只包裹页面内容（`Scaffold` 无 `bottomBar`、无 `floatingActionButton`）。
  2. 悬浮底栏与 FAB 作为采样根的**兄弟节点**，用 `textureBlur(backdrop, shape, ...)` 绘制。
  3. 任何玻璃层不得位于采样根内部；底部内容用 padding 避让，不用 `bottomBar`。
- 影响：`CoursePilotApp` 的结构成为后续所有玻璃页面的模板；M4 的 `GlassChromeScaffold` 必须遵守。
- 已知限制：`FloatingNavigationBar` 内置 36dp 底部间距，`textureBlur` 的 shape 会包含这段空白，胶囊下方出现一块模糊矩形。M2 接受；M4 通过自绘容器或裁剪修正，组件与颜色仍来自 Miuix。

## ADR-033 miuix-blur 的 minSdk 冲突处理

- 状态：已冻结（2026-10-22）
- 事实：`miuix-blur-android:0.9.4` 的 AndroidManifest 声明 `minSdk 33`，项目 `minSdk 29` 时 manifest merger 直接失败。
- 决策：manifest 使用 `<uses-sdk tools:overrideLibrary="top.yukonga.miuix.kmp.blur" />` 强制合并；所有模糊调用必须经过 `GlassCapability.canBlur`（`isRuntimeShaderSupported()`），低于 API 33 不触碰 blur 运行时。
- 代价：override 绕过了库的 minSdk 检查，gate 一旦遗漏就会在旧设备崩溃。CI 需增加静态检查（M2 后补）。
- 记录：风险 R-32。

## ADR-034 悬浮底栏的 36dp 内置间距不可配置

- 状态：已冻结（2026-10-22，用户确认保持 48dp）
- 事实：`FloatingNavigationBar` 内部固定 `bottomPadding = 36.dp`（无导航栏 inset 时）或 `26.dp + inset`，没有任何参数可以关闭。胶囊本身只有 48dp 高，36dp 是组件自带的底部留白。
- 决策：
  1. 接受该间距：胶囊底边距屏幕约 48dp（36 + 我们额外 12dp）。这与 UI 基线的 18dp 不一致，但属于 Miuix 组件行为。
  2. 玻璃背景使用 `matchParentSize().padding(bottom = 36.dp)` 对齐胶囊，避免把 36dp 空白也糊成一块。
  3. 若后续要求 18dp 贴底，唯一路径是自绘底栏容器并复用 `FloatingNavigationBarItem`，需要新 ADR 豁免 ADR-021 的“仅 Miuix 容器”约束。
- 影响：M4 的视觉验收以“胶囊对齐、无额外模糊矩形”为准，不以距底数值为准。

## ADR-035 M4 视觉基准改为 Miuix 成品项目

- 状态：已冻结（2026-10-22，用户指令）
- 决策：
  1. M2 已知 UI 偏差（底栏玻璃、FAB、间距、大标题折叠）**暂不返工**，冻结在当前状态。
  2. M4 开始时以用户提供的 Miuix 成品项目为视觉基准：布局、间距、组件组合、玻璃用法直接参考成品实现，不再以 `prototype/` 的像素为准。
  3. `prototype/` 只保留信息结构与页面清单的作用；与成品项目冲突时，以成品项目为准。
- 理由：HTML 无法还原 miuix-blur 的真实渲染，自创玻璃参数会持续偏离 Miuix 设计语言。
- 影响：M4 的 UI-01/UI-02/UI-07 等验收改为“与参考项目一致”，而不是“与原型一致”。

## ADR-036 协议实现优先采用开源实现，记录来源与许可证

- 状态：已冻结（2026-10-22，用户指令）
- 决策：
  1. 每个上游功能先检索开源实现；有可用实现则按其协议与参数接入，不独立逆向；没有才自研。
  2. 仅采用 MIT / Apache-2.0 代码或协议细节；GPL 项目（如 `chaoxing-sign-app`）只参考交互与字段名，不复制代码。
  3. 采用的端点、参数、选择器必须在代码注释与本 ADR 中标注来源仓库。
- 已采用的来源：
  - `cxOrz/chaoxing-signin`（MIT，已归档）：
    - 课程列表：`POST https://mooc1-1.chaoxing.com/visit/courselistdata`，body `courseType=1&courseFolderId=0&courseFolderSize=0`，HTML 中 `course_<courseId>_<classId>`。
    - 用户信息：`GET https://passport2.chaoxing.com/mooc/accountManage`（`messageName`）。
    - 签到活动：`GET https://mobilelearn.chaoxing.com/v2/apis/active/student/activelist`。
    - 签到提交：`GET https://mobilelearn.chaoxing.com/pptSign/stuSignajax`，预签 `newsign/preSign`。
    - 课程频道：`GET https://mooc1-api.chaoxing.com/mycourse/backclazzdata`。
- 影响：`data:chaoxing` 中的端点注释必须保留来源；后续签到/学习实现先查这些仓库。

## ADR-037 底栏容器自绘，item 仍用 Miuix

- 状态：已冻结（2026-10-22）
- 事实：`FloatingNavigationBar` 内部固定 36dp 底部 padding，导致玻璃层、胶囊视觉与点击热区三者无法对齐。实测点击胶囊上半部分无效（热区只在下方 48dp），暗色下玻璃层在胶囊左右形成深色圆角块。
- 决策：
  1. 底栏容器改为 `Row` + `clip(RoundedCornerShape(50.dp))` + `textureBlur` + `background` + `shadow(1.dp)`，`navigationBarsPadding()` 后加 12dp 外边距。
  2. 每个 item 继续使用 Miuix `FloatingNavigationBarItem`，颜色仍来自 `NavigationBarDefaults.navigationBarItemColors()`。
  3. 五段代码由同一个 Row 决定尺寸、圆角与点击区域，玻璃、背景、热区严格重合。
  4. 首页图标使用 `VerticalSplit`，任务使用 `ListView`，避免 `Home`/`Tasks` 的实心图标与线性图标混排。
  5. 二级页（课程详情、确认、设置子页）隐藏底栏；系统返回键通过 `BackHandler` 回到上一级或首页。
- 影响：ADR-034 的“接受 36dp”结论被本 ADR 取代；ADR-021 的“仅 Miuix 容器”对底栏豁免，其余页面仍只用 Miuix 组件。

## ADR-038 玻璃效果做成三档可选项，FAB 回归 Miuix 默认

- 状态：已冻结（2026-10-22）
- 背景：底栏此前只有半透明着色，没有真正的模糊/折射；FAB 叠加 `textureBlur` 后出现双层光晕和过重阴影；外观页是四个互不相关的开关，文案与分组混乱。
- 决策：
  1. 新增 `GlassStyle`：`Liquid`（液体玻璃）、`Blur`（只模糊）、`Off`（纯色）。默认 `Liquid`。
  2. `Liquid` 由 `Modifier.liquidGlass` 实现：`drawBackdrop` + 双向 `blur(26dp)` + `colorControls(saturation = 1.6f, contrast = 1.04f)`，参考 Miuix 官方示例 `component/liquid/LiquidGlassNavigationBar.kt`（Apache-2.0，源自 Kyant0/AndroidLiquidGlass）。
  3. `Blur` 保留模糊但不做饱和/对比增强，`Off` 不采样、纯色胶囊。
  4. FAB 改回 Miuix 默认样式：`primary` 容器 + `onPrimary` 图标 + `shadowElevation = 4.dp`，不再叠加玻璃层。
  5. 外观页重构为四组单选：亮暗、强调色、玻璃、动效；顶部一句说明，底部注明 Android 13 的玻璃限制。
- 已接通：`AppSettings` 提升到 `CoursePilotApp` 外层，`MiuixTheme(controller)` 响应亮暗与强调色；`AnimatedContent` 按动效档位设置淡入时长（320/200/120/0ms）。强调色必须走 `Monet*` 模式，`System/Light/Dark` 会忽略 `keyColor`。
- 影响：ADR-037 的底栏容器继续有效；玻璃实现由 `core:design/LiquidGlass.kt` 统一提供。

## ADR-039 设置持久化、底栏滑动指示器与弹簧转场

- 状态：已冻结（2026-10-22）
- 决策：
  1. `AppSettings` 通过 `SettingsRepository` 写入 DataStore（`coursepilot_settings.preferences_pb`），键为 `theme_mode`、`accent_color`、`glass_style`、`motion`；启动时收集一次 Flow，修改时先更新内存再异步写盘。
  2. 底栏选中态改为滑动 pill：48dp 圆形指示器按 `index * (48 + 12) dp` 偏移，用 `animateDpAsState` 在 item 之间移动；动效档位映射为 `spring(0.62/520)`、`spring(0.85/460)`、`tween(140)`、`snap()`。
  3. 页面转场按动效档位：丰富 = 弹簧淡入 + 水平位移；均衡 = 弹簧淡入；轻量 = 120ms 淡入；关闭 = 无转场。
- 来源边界：底栏滑动指示器参考 `wxxsfxyzm/InstallerX-Revived` 的交互，但该仓库为 **GPL-3.0**，未复制任何代码；实现为独立编写的 `animateDpAsState` pill。
- 影响：设置重启后保留；底栏切换与页面转场共享同一动效档位。

## ADR-040 Room v2：账号级缓存、消息、提醒与统计

- 状态：已冻结（2026-10-22）
- 背景：M4 只定义了账号、课程与签到三张表且应用未打开数据库；M5 需要多账号缓存、消息去重、提醒重建和本地统计。
- 决策：
  1. 数据库升到 v2，新增 `academic_items`、`messages`、`reminders`、`stat_events`，并给 `accounts`/`courses` 增加 M5 字段。
  2. 所有业务表都带 `account_id`；课程、校园条目按 `(account_id, remote_id, type)` 唯一，消息按 `delivery_key` 唯一，提醒按 `(item_key, due_version, offset_minutes)` 唯一。
  3. 迁移只做 `ALTER TABLE` 与 `CREATE TABLE/INDEX`，不重建、不丢行；Debug/Release 均导出 schema，迁移测试使用 v1 真实 schema。
  4. 删除账号在单个事务内清理所有账号级表；AlarmManager 中的提醒由调度器先取消。
- 影响：备份与 M6/M7 队列可直接复用同一 `account_id` 隔离口径。

## ADR-041 每账号加密会话与活动账号指针

- 状态：已冻结（2026-10-22）
- 决策：
  1. 会话文件仍由 `EncryptedSessionStore` 管理，键改为账号 ID；同一上游身份重新登录只覆盖该账号文件。
  2. `(schoolFid, upstreamUid)` 判定重复；上限 5 个由 `AccountPolicy` 纯函数决定，便于测试。
  3. 活动账号 ID 存 DataStore 的 `active_account_id`，不进入 Room，避免数据库持有 UI 选择。
  4. 首次启动若数据库无账号而存在 M4 的 `active` 会话，先校验再接管并删除旧文件；校验失败则清理，不创建空账号。
  5. 会话缺失标记 `Missing`，只暂停该账号；`Expired` 只更新对应行并产生一条消息与通知。
- 影响：Cookie 永远不会以明文进入数据库或日志。

## ADR-042 截止提醒的身份、精度与重建

- 状态：已冻结（2026-10-22）
- 决策：
  1. 仅作业与考试参与提醒，三档固定为 72/24/2 小时；`dueVersion` 直接使用截止时刻，改期即产生全新身份。
  2. 重建时以数据库中的全部到期条目为准：不在新计划中的旧提醒取消并删除，仍在计划中的按稳定 PendingIntent 覆盖，不重复。
  3. API 31+ 用 `canScheduleExactAlarms()` 选择 `setExactAndAllowWhileIdle` 或 `setAndAllowWhileIdle`；设置页展示真实分支与待触发数量。
  4. 重建触发点：应用启动、`BOOT_COMPLETED`、`TIME_SET`、`TIMEZONE_CHANGED`、`MY_PACKAGE_REPLACED`。
  5. 触发后写消息去重并发送通知；免打扰时段静音，锁屏隐藏使用 `VISIBILITY_SECRET`。
- 已验证：`dumpsys alarm` 精确分支 `window=0 exactAllowReason=permission`，近似分支 `window=+1h flags=0x20`。

## ADR-043 校园六类只读：先缓存与界面，协议解析待真实课程

- 状态：已冻结（2026-10-22）
- 背景：M3 的真实账号没有课程，无法验证任务点、资料、作业、考试、成绩、讨论的上游结构与选择器；计划禁止猜测端点。
- 决策：
  1. M5 交付 `academic_items` 缓存、六分类详情界面、过期标记与“打开学习通官方页面”，不接入未经验证的抓取器。
  2. 课程列表仍使用已确认的 `courselistdata` 端点；空列表按成功空结果处理。
  3. 有课程账号后，按 ADR-036 的方式补充解析器与脱敏契约样本；缓存与 UI 不再改动。
  4. 应用内不提供任何写操作，详情页只跳转官方页面。
- 影响：M5 的“全部只读信息”受外部账号条件阻塞；其余 M5 项已完成并可验收。

## ADR-044 签到的开源协议选型与不可用端点

- 状态：已冻结（2026-10-22，用户要求先复用开源实现）
- 已核实来源：
  1. `cxOrz/chaoxing-signin`（MIT，2025-03-16 归档）：activelist、preSign、stuSignajax、拍照上传。
  2. `kuizuo/chaoxing-sign`（MIT，2026-02-05 归档）：`checkSignCode`、手势复用 `signCode`、位置 analysis 链路、`success2` 过期、二维码参数。
  3. `mkdir700/chaoxing_auto_sign`（Gitee，MIT）：preSign 页面文案判型与二维码外部传入。
  4. `aquamarine5/ChaoxingSignFaker`（AGPL-3.0）：仅参考 `userStatus ∈ {1,2,3,9}`、`signInId/signOutId`、二维码 `signDetail` 字段语义，未复制代码。
  5. `Aemiser/chaoxing_sign`、`Clansty/superstar-checkin`、`SSmJaE/XueXiTongSign_Electron`、`eric-gitta-moore/chaoxing-sign-app` 等 GPL/无许可证项目：只参考交互与字段，不采用代码。
  6. `CofbroTeam/Doraemon` 与 `hamoo9807/XXT_Doraemonfix`：**无 LICENSE，默认保留所有权利**，只参考字段与交互；未复制代码、资源或布局。
- 用户明确选择（2026-10-22）：
  1. 位置默认真实定位，允许用户显式切换为 preSign 中的教师坐标；不做系统 mock，也不自动替用户选择。
  2. 手势改为 3×3 Canvas 画线，路径数字串作为 `signCode`。
  3. “好友”限定为本机多账号：每个账号在本机单独登录，最多 5 个；一次确认后为选中的本机账号批量提交，各自独立 claim。
  4. 签到码与二维码仅存内存；照片按账号复制临时文件，提交后删除。
- 决策：
  1. 签到码与手势统一走 `checkSignCode → sleep 200ms → stuSignajax(signCode)`；位置走 `analysis → analysis2 → stuSignajax(validate='')`；二维码走 `enc` 参数，支持 ZXing 扫描、图片识别与手动输入。
  2. 成功文本 `success` / `您已签到过了`，`success2` 视为过期，空响应/断连为 Unknown。
  3. **签退不实现提交**：所有已审计实现都只通过 `signInId/signOutId` 跳转到签退活动，没有独立签退端点；应用内只发签退提醒并引导官方页面。
  4. **结果回查**：无专用 REST 端点；仅当 preSign 返回 `primaryAttend.status ∈ {1,2,3,9}` 时把 Unknown 升级为成功，否则保持 Unknown；最多 3 次。
  5. 轮询基线按本项目规格（活跃 20s/空闲 60s），不照搬第三方 5 分钟或 IM-only 节奏。
  6. **IM 不接入**：EaseMob token 需要登录响应中的 `imEncryptedPassword` 或已废弃的 `im.chaoxing.com/webim/me`；本项目不读取/保存密码，因此不凭密码换取 IM。继续轮询并显示真实状态。
- 影响：位置请求级替换与多账号代签均需用户每次确认；位置默认真实定位，批量默认全选本机 Active 账号但可取消。不实现系统 mock、相册选图（拍照签到）、教师视图抓码或明文 Cookie 共享。

## ADR-045 学习引擎：单任务锁、真实时间倍速与可见阅读回退

- 状态：已冻结（2026-10-22）
- 协议来源：`Samueli924/chaoxing`、`cyear/chaoxing`（均 GPL-3.0）与 `ocsjs/ocsjs`（MIT）、`qcxs/chaoxing`（MIT）、`LogicIronman/Chaoxing-Auto-Cource`（无 LICENSE）。只采用端点、参数、字段与交互事实，未复制任何代码。
- 决策：
  1. `learning_lock` 单行 + 单事务 `start()` 保证全局只有一个 Running 任务；进程重启把所有 Running 转 Paused、关闭未完成 run。
  2. 视频心跳按真实墙钟秒数 × 倍速推进 `playingTime`，不伪造“瞬间完成”；只有上游 `isPassed=true` 才标记 Completed。
  3. 心跳 `403` 暂停并标记账号失效；验证码/`validate` 进入 Blocked；其他拒绝立即 Failed，单次请求不重试。
  4. 阅读优先 `ananas/job/readv2`；失败/验证码进入 Blocked，并提供可见 WebView 官方页面回退；禁止隐藏 WebView 执行。
  5. 测验、直播、音频、普通文档在入队与 UI 双重拒绝，不会标记完成。
  6. 任务点来自 `knowledge/cards` 的 `mArg`；解析失败明确报错，不猜测。已完成任务点不进入可加入列表。
  7. `StudyRunnerService` 使用 `dataSync`，通知提供暂停/继续/停止；暂停、阻断、完成或失败后自动结束服务。
  8. 完成当前任务后不自动启动下一项，避免服务停止与自动启动竞态；由用户从队列开始。
- 影响：快进可能被服务端回滚；应用以真实时间和 `isPassed` 为准。6 小时限额在 M8 改为按当天 `stat_events` 累计并跨进程持久化。

## ADR-046 系统集成：开机只恢复签到、限额持久化与延迟维护

- 状态：已冻结（2026-10-23）
- 决策：
  1. 开机/应用升级 `BootReceiver` 只恢复 `specialUse` 签到监控；学习 Running 一律转 Paused，清锁并关闭未完成 run，等待用户继续。
  2. 学习 6 小时/24 小时限额使用 `stat_events` 当天累计分钟，跨进程持久化；服务启动前与运行中每分钟检查。
  3. WorkManager 仅做 6 小时维护：清理消息/统计、重建提醒、刷新小组件；不承担轮询或学习。
  4. 精确闹钟权限变化广播加入提醒重建接收器。
  5. 快捷设置磁贴只做一次 `checkAll`，不启动轮询服务。
  6. 桌面小组件使用 Glance，30 分钟周期 + 维护任务刷新，显示待处理签到与最近截止；不做即时推送。
  7. ICS 仅通过系统文件选择器导出，不申请日历权限。
  8. 通知的用途开关、免打扰、锁屏隐藏由 `AppNotifier` 缓存设置后统一应用；学习通知动作保持幂等。
- 影响：强制停止后不自动恢复是预期；OEM/Doze 限制只在 UI 显示真实状态，不承诺后台不被终止。服务级/设备级矩阵仍需真机补测。

## ADR-047 加密备份、原子恢复与签名更新

- 状态：已冻结（2026-10-23）
- 决策：
  1. 备份负载为 JSON（`format/schemaVersion/createdAt/settings/accounts/courses/academic/learningTasks/learningRuns/messages/attendance/stats`），经 `BackupCrypto.create` 封装为 `BackupEnvelopeV1`；密码与一次性恢复码各自封装同一随机 256-bit 主密钥，负载使用 AES-256-GCM，AAD 覆盖版本、创建时间、KDF 参数与盐/nonce。
  2. 备份明确排除登录会话、Keystore 密钥、WebView 数据，以及签到照片路径、手势路径、确认记录 ID；恢复时这些字段固定为空。
  3. 恢复先解密并校验 `schemaVersion`，再停止签到/学习前台服务，在单个 Room 事务内清空并重建账号、课程、校园项、学习任务/运行、消息、签到、统计；同时清空 `learning_lock`。事务失败时原数据不变。
  4. 提交后取消旧提醒、清除全部会话文件、把活动账号置空、写入备份设置并重建提醒；账号一律恢复为 `Missing`，必须重新登录。
  5. 恢复预览只显示版本、创建时间与各表数量；密码/恢复码错误或负载被篡改时在写入前失败。
  6. 更新检查只在用户点击时请求公开 GitHub Releases `latest`；要求 APK 与 `SHA256SUMS`（或 asset `digest`）中的 SHA-256、包名、版本名、更高 versionCode、已安装签名证书 SHA-256 全部匹配，任一失败删除下载文件且不打开安装器。
  7. Releases 仓库通过构建参数 `-Pcoursepilot.updateRepoOwner=... -Pcoursepilot.updateRepoName=...` 注入；未配置时 UI 明确隐藏/禁用检查，不做后台轮询。Debug 构建禁止安装更新。
- 影响：DataStore 设置更新不在 Room 事务内，极端磁盘错误下可能出现“数据已恢复但设置未写入”；数据库数据仍保证全有或全无。更新证书以已安装应用签名为锚，因此 release 必须使用固定签名密钥。

## ADR-048 生物识别应用锁与 ICS 导出

- 状态：已冻结（2026-10-23）
- 决策：
  1. 应用锁复用平台 `android.hardware.biometrics.BiometricPrompt`，不引入 AndroidX Biometric 依赖；API 30+ 显式要求 `BIOMETRIC_STRONG`，API 29 使用平台 `canAuthenticate()`。不提供设备凭据兜底，不做伪生物识别。
  2. `AppLockGate` 在设置加载完成前只渲染空白 surface；启用后进入/回到前台锁定 UI，后台已授权服务不受影响。设备无强生物识别时开关禁用，锁屏提供系统录入入口。
  3. ICS 导出从 `academic_items` 的作业/考试时间生成 RFC 5545 文本，经 SAF 写出，不申请日历权限；使用 UTC 时间，未实现 75 字节折行。
- 影响：应用锁状态属于本机安全设置，不进入加密备份；换机恢复后需重新启用。ICS 不包含签到事件与学习任务。

## 待定项关闭表（M0 退出依据）

| 原待定项 | 冻结结论 | ADR |
|---|---|---|
| Argon2id 无依赖 | BouncyCastle `Argon2BytesGenerator` | ADR-008 |
| `specialUse` 启动要求 | 必须声明 `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` | ADR-011 |
| `Unknown` 回查失败怎么办 | 保持 `Unknown`，人工处理，禁止自动重提 | ADR-005 |
| 无稳定 ID 的指纹字段 | 五字段规范化 + SHA-256，落库不可变 | ADR-006 |
| 备份恢复后无会话的账号 | `SessionState.Missing`，不请求，可删除或重登 | ADR-013 |
| ICS 是否需要日历权限 | 不需要，仅文件导出 | ADR-010 |
| 重启后哪些服务可自启 | 仅 `specialUse`；`dataSync` 等用户点击 | ADR-004 |
| 参考设备口径 | API 33 物理机记录性能，29/31 看降级 | ADR-017 |
| 显示名 | 课栈 | ADR-002 |
| 仓库公开范围 | 源码与 Releases 均公开 | ADR-002 |
| 应用自身许可证 | 源码公开可查阅，暂未采用开源许可证 | ADR-002 |
| 通知渠道 ID | 五个固定 ID | ADR-018 |
| 时间与时区基准 | UTC 存储，系统时区展示，上游默认 `Asia/Shanghai` | ADR-016 |
| 是否采集遥测 | 完全不采集 | ADR-019 |
| API 29 生物识别兜底 | 仅 `BIOMETRIC_STRONG`，无设备凭据 | ADR-014 |
| 视觉参数（颜色/圆角/玻璃强度） | 属 M1 交付，M0 不冻结 | ADR-012 |
| 视觉组件来源 | 仅 Miuix 0.9.4，禁止自研 Glass* 与第二套设计语言 | ADR-021 |
| 玻璃实现库 | 仅 `miuix-blur`，移除 Backdrop 依赖 | ADR-021 |
| 悬浮栏与 FAB | `FloatingNavigationBar` / `FloatingActionButton` + `textureBlur` | ADR-021 |
| 导航运行时 | `miuix-nav 0.9.4`，闸门失败回退 Navigation 3 | ADR-022 |
| 顶部栏形态 | 首页 `TopAppBar` 大标题 + 二级页 `SmallTopAppBar`，不做悬浮胶囊 | ADR-021 |
| 低版本玻璃 | `minSdk` 保持 29；API 29–31 半透明降级，不提升最低版本 | ADR-021 |
| 五个 Tab | 首页/课程/签到/任务/我的，图标与 FAB 见 UI 基线 | ADR-023 |
| 首页信息块顺序 | 状态条→账号→签到→学习→截止→概览→空状态 | ADR-023 |
| 侧轨展开范围 | 仅 ≥840dp 可展开；600–839dp 固定收起 | ADR-023 |
| 底栏显示模式 | 仅图标/图标+文字/仅选中项文字，第三档非纯文字 | ADR-024 |
| 关键色 | 单一 seed + MaterialKolor 派生亮暗两套，动态色用 MonetSystem | ADR-025 |
| 字号 | 零覆盖，沿用 14 档 `MiuixTheme.textStyles` | ADR-025 |
| 卡片圆角 | 默认 16dp，不传 `cornerRadius`；`insideMargin` 显式 16dp | ADR-025 |
| 底栏项目 | 可配置 2–5，默认首页/课程/签到/任务；我的常驻顶栏 | ADR-027 |

## 未决但显式不影响 M0 的事项

| 事项 | 为何不阻塞 | 最晚决定点 |
|---|---|---|
| 具体参考机型与序列号 | 只影响性能记录，不影响产品与安全选择 | M4 开始前 |
| 公开 Releases 仓库地址 | 只影响更新检查的 URL 常量 | M9 |
| 图标与品牌视觉 | 属 M1 设计产出 | M1 |
| 7 天稳定性测试的起止日期 | 排期问题 | M9 |
