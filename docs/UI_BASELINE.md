# CoursePilot UI 基线（M1 前置冻结）

- 依据：`docs/PLAN.md` UI 节、ADR-021、ADR-022。
- 本文件冻结**结构与信息层级**，不冻结视觉参数。颜色、字号、圆角覆盖值、玻璃强度映射的最终取值仍由 M1 原型产出。
- 所有组件必须来自 Miuix `0.9.4`；本文件出现的图标均为 `MiuixIcons` 实际存在的名称（已在 v0.9.4 图标清单中核对）。

## 1. 主导航

可选项目固定为五个，顺序固定；底栏默认显示其中四个（首页、课程、签到、任务），用户可在设置中增减到 2–5 项。消息中心从顶部栏进入。

| # | 名称 | 图标 | 路由 | 默认显示 | 徽标 | FAB |
|---:|---|---|---|---|---|---|
| 1 | 首页 | `MiuixIcons.Home` | `Route.Home` | 是（不可关闭） | 无 | `Play` 开始/继续学习；运行中变 `Pause` |
| 2 | 课程 | `MiuixIcons.Notes` | `Route.Courses` | 是 | 无 | `Refresh` 刷新课程 |
| 3 | 签到 | `MiuixIcons.Location` | `Route.Attendance` | 是 | 待处理事件数（数字 Badge） | `Refresh` 立即检查 |
| 4 | 任务 | `MiuixIcons.Tasks` | `Route.Tasks` | 是 | 运行/暂停状态点（无数字） | `Pause`/`Play` 暂停或继续 |
| 5 | 我的 | `MiuixIcons.Contacts` | `Route.Me` | 否（顶栏头像常驻） | 登录失效账号数（数字 Badge） | 无 |

规则：

- 默认四项宽度 `4×48 + 3×12 + 24 = 252dp`；360dp 屏左右各余 54dp，悬浮观感正常。
- 用户可在“我的 → 外观 → 底栏项目”增减项目，范围 2–5 项；**首页不可关闭**；“我的”即使不在底栏，也永远可从顶栏头像进入。
- 顺序不开放拖拽，按固定顺序过滤；减少状态组合与拖拽交互成本。
- 当前选中的 Tab 被用户关闭时，立即回退到首页，不保留不可达路由。
- 签到不在底栏时，待处理数量合并到顶栏头像 Badge；登录失效同样合并，避免提醒丢失。
- 手机默认使用 `FloatingNavigationBar`，仅图标；`label` 仍必须传入，用于 TalkBack 与长按 `Tooltip`。
- 徽标使用 Miuix `Badge`；数字为 0 时不显示，不显示“99+”，超过 9 显示 `9+`。
- 只点击切换，不横滑；`miuix-nav` 转场只用于 stack push/pop。
- 当前选中项颜色使用 `MiuixTheme.colorScheme.primary`，未选中使用默认 0.4 alpha，不自定义。
- FAB 使用 `FabPosition.End`，位于底栏上方；滚动时不移除、不缩小。

### 1.1 五项宽度预算

`FloatingNavigationBar` 官方支持 2–5 项，五项可以显示，但有硬性宽度需求（v0.9.4 源码实测）：

| 组成 | 值 |
|---|---|
| 单项宽 | `IconSize 28dp + IconPadding 10dp × 2 = 48dp` |
| 5 项 | 240dp |
| 项间距 | `ItemSpacing 12dp × 4 = 48dp` |
| 内边距 | `HorizontalPadding 12dp × 2 = 24dp` |
| **最小总宽** | **312dp** |

- 360dp 屏：左右各余 24dp，悬浮感正常。
- 320dp 屏：左右各余 4dp，几乎贴边，悬浮观感明显减弱。
- `<312dp`（小屏 + 系统“显示大小”放大）：Row 无横向滚动，会被裁切。
- 兜底：`screenWidthDp < 316` 时自动改用 `NavigationBar(mode = IconOnly)` 固定栏；固定栏 `Arrangement.SpaceBetween`，5×48dp 在 320dp 下可靠放下。此降级只影响极窄设备，不影响 360dp 以上。
- 注意：`horizontalOutSidePadding = 36dp` 只在 `horizontalAlignment = Start/End` 时生效；默认 `CenterHorizontally` 不占外部边距，因此不能靠它制造留白。

### 1.2 底栏显示模式（设置项，三选一）

源码事实：`FloatingNavigationBarItem` 的 `label` 只写入 `contentDescription`，不渲染文字；`NavigationBarDisplayMode` 只有 `IconOnly`、`IconAndText`、`IconWithSelectedLabel`，没有纯文字模式。因此三档映射如下，形态随模式切换：

| 设置项 | 组件 | 形态 | 玻璃 |
|---|---|---|---|
| 仅图标（默认） | `FloatingNavigationBar` | 悬浮胶囊，四周留白 | `textureBlur` + `Highlight`，圆角 50dp |
| 图标 + 文字 | `NavigationBar(mode = IconAndText)` | 贴底固定栏 | `NavigationBar(color = Color.Transparent)` 外层 `textureBlur`，顶部圆角 24dp |
| 仅选中项文字 | `NavigationBar(mode = IconWithSelectedLabel)` | 贴底固定栏 | 同上 |

约束：

- 切换在“我的 → 外观 → 底栏样式”中完成，立即生效；切换时保留当前选中 Tab，不重建返回栈。
- 形态切换使用 150–200ms 的 Miuix 默认淡入，不做位移动画，避免底栏“飞入”。
- 固定栏模式必须保留 `showDivider = false`，否则分隔线会切断玻璃边缘。
- 三档都必须保证 48dp 最小触控区与可读 label；固定栏的 label 字号沿用 `NavigationBarDefaults.LabelFontSize`，不覆盖。
- 悬浮模式仍是默认与推荐项；设置项描述必须明确写出“带文字将改为贴底栏”，避免用户误判为 bug。

## 2. 响应式布局

| 宽度 | 导航 | 内容 |
|---|---|---|
| `<600dp` | `FloatingNavigationBar` | 单栏 |
| `600–839dp` | `NavigationRail` 固定收起（80dp） | 双栏 |
| `≥840dp` | `NavigationRail(state = rememberNavigationRailState())`，默认展开 240dp，可收起 | 多栏 |

**对“可展开侧轨”的修正**：600–839dp 区间禁止默认展开。700dp 屏展开 240dp 后内容仅剩约 430dp（扣除边距），低于双栏可用宽度，列表会退化为单列并频繁换行。因此该区间使用固定收起重载，不提供展开按钮；仅 ≥840dp 使用可展开重载。这是对原决定的收窄，不是取消。

顶部：

- 首页 `TopAppBar`：大标题“首页”，`scrollBehavior = MiuixScrollBehavior()`，随内容折叠。
- 二级页 `SmallTopAppBar`：标题为页面名，`navigationIcon` 为 `MiuixIcons.Back`，右侧 `actions` 放消息入口（`MiuixIcons.Messages`）与页面级操作。
- 顶部不做悬浮胶囊；不使用 `FloatingToolbar` 充当标题栏。

## 3. 首页信息块顺序

从上到下，顺序即优先级，不可随意互换：

| 序 | 区块 | 出现条件 | 内容 |
|---:|---|---|---|
| 0 | 全局状态条 | 仅异常时 | 登录失效、后台受限、精确提醒降级、离线、DB 迁移失败；每条一行，可点进诊断 |
| 1 | 账号切换 | 始终 | 当前账号名 + 学校；点击展开账号列表（`OverlayListPopup`）；≤1 个账号时仍显示，用于添加入口 |
| 2 | 签到紧急横幅 | 存在 `AwaitingConfirmation` 或 `Unknown` | 事件名、课程、收到时间、剩余有效时间、发现账号；主按钮“去确认”；`Unknown` 时主按钮为“查看状态” |
| 3 | 学习运行卡片 | 存在 `Queued/Running/Paused/Blocked` | 当前账号、课程、任务点、进度、暂停/继续/停止；`Blocked` 显示阻断原因与“打开官方页面” |
| 4 | 近期截止 | 72h 内存在未提交作业/考试 | 最多 3 条，按截止时间升序；每条含课程、标题、倒计时、官方页面入口 |
| 5 | 本周概览 | 有历史数据 | 两个并排 `Card`：学习时长、签到成功/发现；点击进入统计 |
| 6 | 空状态 | 无账号或无课程 | 无账号 → “添加账号”；有账号无课程 → “同步课程” |

排序理由：

1. 异常状态必须先解释“为什么功能不可用”，否则后续卡片全部不可信。
2. 账号是全部数据的归属前提，切换成本最低。
3. 签到的时间窗以分钟计，是唯一会因延迟直接损失的事件。
4. 学习是用户主动启动的长任务，可控但需要显式状态。
5. 截止以小时计，允许滞后一屏。
6. 统计只用于回顾，放最后。

平板 `≥840dp`：左列放 0–3，右列放 4–5；`600–839dp` 保持单列顺序，仅统计两卡并排。

## 4. 玻璃与动效默认值

- 玻璃强度默认“自动”。
- 自动档映射：
  - API 33+ 且非省电、非减少动画：`textureBlur(blurRadius = 24f)` + `Highlight.GlassStrokeMiddleLight`（暗色 `...MiddleDark`）。
  - API 32：`drawBackdrop` + `colorControls(brightness = 0.02f)`，无模糊。
  - API 29–31：`surfaceContainer` alpha `0.82f` + 1dp 描边 + 阴影，不调用采样。
- 自动降级：连续 3 秒帧时间 P90 > 12ms，或进入后台/省电/减少动画，立即置 `enabled = false` 并回退到对应低档；恢复前台后 10 秒再尝试升级。
- 动效默认“均衡”；`MotionLevel` 只控制 Miuix 自带转场与玻璃按压反馈，不新增自定义动画。
- 玻璃只作用于 `FloatingNavigationBar`、固定 `NavigationBar`（贴底模式）、`FloatingActionButton` 和 M1 确认的悬浮层；`TopAppBar`、卡片、列表项一律不模糊。

## 5. 视觉 Token（已冻结）

### 5.1 关键色

- 只开放**一个**关键色（seed），默认 `#3482FF`。预设 8 个：`#3482FF` 蓝、`#00A6A6` 青、`#2E9E5B` 绿、`#E8730C` 橙、`#7B5CD6` 紫、`#D6467E` 玫红、`#D93A3A` 红、`#8A6A4F` 棕；另提供 Miuix `ColorPicker` 自选。
- 实现固定为 `ThemeController(keyColor = seed, paletteStyle = TonalSpot, colorSpec = Spec2021)`，亮/暗两套共 56 个语义色全部由 MaterialKolor 派生，不手写任何 `lightColorScheme`/`darkColorScheme` 参数。
- 模式映射（源码行为，必须照此实现）：
  - 自定义关键色 + 跟随系统明暗 → `ColorSchemeMode.MonetSystem` + `keyColor = seed`。
  - 跟随系统取色（Monet）→ `ColorSchemeMode.MonetSystem` + `keyColor = null`。
  - Miuix 默认蓝 → `ColorSchemeMode.System`（`keyColor` 在该模式下不生效）。
  - 固定亮/暗 → `Light`/`Dark`（默认蓝）或 `MonetLight`/`MonetDark`（自定义/动态）。
- 注意：`ColorSchemeMode.System` 会忽略 `keyColor`，因此“自定义色 + 跟随明暗”必须用 `MonetSystem`，不能写 `System`。
- 设置页文案必须写明“按所选颜色生成整套亮/暗配色”，因为最终主色经过 HCT 色调调整，不保证等于所选十六进制值。

### 5.2 字号

- **零覆盖**。14 档全部沿用 `MiuixTheme.textStyles`，不构造自定义 `TextStyles`，不传 `textStyles` 参数。
- 控件到档位映射（M1 只验证映射，不改字号）：

| 档位 | 用途 |
|---|---|
| `title1` | 首页 `TopAppBar` 大标题 |
| `title2` | 页面区块标题（近期截止、本周概览） |
| `title3` | 卡片标题（课程名、签到事件名） |
| `title4` | 列表项主标题 |
| `headline1` | 统计大数字（学习时长、签到数） |
| `headline2` | 次级数字、倒计时 |
| `subtitle` | 副标题、课程副信息 |
| `body1` | 正文 |
| `body2` | 次要正文、描述 |
| `paragraph` | 长段落（诊断详情、协议说明） |
| `main` | 默认文本 |
| `button` | 按钮文字 |
| `footnote1` | 辅助说明、时间戳 |
| `footnote2` | 最小注释、Badge 文本 |

### 5.3 圆角与内边距

- 卡片一律使用 `CardDefaults.CornerRadius`（16dp），代码中不传 `cornerRadius`。
- 对话框沿用 Miuix 默认（居中 32dp；底部附着 32–48dp 随屏幕圆角）。
- **实现坑**：`CardDefaults.InsideMargin` 实际是 `PaddingValues(0.dp)`，Card 内容默认贴边。所有 Card 必须显式传 `insideMargin = PaddingValues(16.dp)`（或内部 Column 自加同样的 padding），不允许依赖默认值。
- 底栏/工具栏圆角仍用 `FloatingToolbarDefaults.CornerRadius`（50dp）；固定底栏顶部圆角 24dp（ADR-024）。

### 5.4 其余 Token

- 间距：4dp 网格、页面 16dp、列表项垂直 12dp。
- 断点：600dp、840dp。
- 不写入 Token：组件内部 padding、图标尺寸、选中透明度——全部沿用 Miuix 默认。

## 6. 验收映射

| 本文件条款 | 需求 ID |
|---|---|
| 五 Tab 名称、图标、徽标、FAB | UI-04、UI-06 |
| 底栏三档显示模式与形态切换 | UI-23 |
| 600–839 固定收起、≥840 可展开 | UI-04、UI-09 |
| 首页信息块顺序 | UI-15 |
| 玻璃默认自动与降级阈值 | UI-07、UI-08、UI-19 |
| 仅 Miuix 组件与 token | UI-01、UI-02、UI-18、UI-20 |
