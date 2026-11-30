# CoursePilot 页面规格（M1 基线）

- 依据：`docs/UI_BASELINE.md`、ADR-021～025。
- 本文件冻结每个页面的**结构、组件、状态与关键交互**。视觉参数（间距微调、插画、图标尺寸）由 M1 原型产出。
- 边界：列表与网格容器使用 Compose foundation 的 `LazyColumn` / `LazyVerticalGrid`（Miuix 已移除自己的 `LazyColumn`），内部元素仍是 Miuix 组件；九宫格手势与拖拽排序属于交互实现，颜色、圆角、按压反馈必须取 Miuix token。

## 1. 登录与账号

路由：`Route.Accounts`；添加账号为独立全屏路由 `Route.AccountLogin`（无底栏）。

### 账号列表

- 顶部 `SmallTopAppBar("账号")`，`actions`：`IconButton(MiuixIcons.Add)`。
- `LazyColumn`，每个账号一张 `Card(insideMargin = PaddingValues(16.dp))`：
  - 第一行：`title4` 姓名 + 学校（`body2`）；右侧 `Badge`：正常（无）/ 已过期（数字）/ 需重新登录（Missing）。
  - 第二行：`footnote1` “上次同步 · 10:24” + “课程 12”。
  - 点击打开 `OverlayBottomSheet`：重新登录、清除缓存、删除账号（红色文字）。
- 空态：`MiuixIcons.Contacts` 大图标 + `title3`“还没有账号” + `body2` 说明 + `Button("添加账号")`。
- 达到 5 个账号时添加按钮禁用，点击显示 `Tooltip`“最多 5 个账号”。

### 添加账号

1. 学校选择：`SearchBar` + 结果列表（`ArrowPreference`）；输入少于 2 字符不请求。
2. 登录 WebView：全屏，顶部 `SmallTopAppBar("登录")`，返回需 `OverlayDialog` 确认；WebView 仅白名单域名。
3. 成功页：`Card` 显示姓名、学校、会话校验结果；按钮“完成”“继续添加”。
4. 失败页：错误分类（网络 / 验证码 / 协议变更 / 未知）+ `Button("重试")` + “打开官方页面”。

约束：登录前后都不得把密码写入任何状态；WebView 关闭时同步清空 Cookie/历史/缓存。

## 2. 首页

路由：`Route.Home`。顶部 `TopAppBar("首页", largeTitle = "首页")`，`actions`：消息入口（`MiuixIcons.Messages` + 未读 `Badge`）、头像入口（`MiuixIcons.Contacts` + 未读/失效合并 `Badge`，始终可进“我的”）。

内容 `LazyColumn`，顺序固定：

| 序 | 组件 | 细节 |
|---:|---|---|
| 0 | 状态条 `Card` | 仅异常出现；登录失效用 `errorContainer`，后台受限用 `secondaryContainer`；`Icon` + `body2` + 右侧箭头 |
| 1 | 账号行 `ArrowPreference` | title = 当前账号姓名，summary = 学校；点击 `OverlayListPopup`（账号列表 + “添加账号”） |
| 2 | 签到紧急 `Card` | `primaryContainer`；`title3` 事件名、`headline2` 倒计时、`body2` 课程 + 发现账号；`Button("去确认")` |
| 3 | 学习运行 `Card` | 课程名、任务点、`ProgressIndicator`、已用时长；按钮行暂停/继续/停止；`Blocked` 时显示原因卡与“打开官方页面” |
| 4 | 近期截止 | `SmallTitle("近期截止")` + 最多 3 个 `ArrowPreference`，summary = 课程 · 剩余 23 小时 |
| 5 | 本周概览 | `Row` 两个 `Card`：`headline1` 数字 + `footnote1` 标签（学习时长 / 签到成功） |
| 6 | 空态 | 无账号 → 添加；有账号无课程 → 同步 |

- 下拉刷新使用 `PullToRefresh`，刷新课程与截止，不触发签到提交。
- FAB：`Play`（开始/继续）↔ `Pause`（暂停）；无任务时点击进入课程选择。
- 平板 `≥840dp`：左列 0–3，右列 4–5。

## 3. 课程

### 列表

路由：`Route.Courses`。`SmallTopAppBar("课程")`，`actions`：消息入口（`Messages` + 未读 `Badge`）、头像入口、`MiuixIcons.Search` 切换 `SearchBar`。刷新只由 FAB 承担，避免同一操作两处入口。

- `Card` 列表项：课程名 `title4`、教师 `body2`、`ProgressIndicator`、待办 `Badge`。
- 筛选：`OverlayDropdownMenu`（全部 / 有任务点 / 有截止 / 有未读）。
- 平板：`LazyVerticalGrid` 2 列（`≥840dp` 3 列），卡片组件不变。
- 空态：无课程 → “同步课程”；同步失败 → 错误分类 + 重试。

### 详情

路由：`Route.CourseDetail(courseId)`。`SmallTopAppBar(课程名)`，`actions`：刷新、打开官方页面。

1. 概要 `Card`：总进度、任务点完成数/总数、最近截止；数据来自缓存时显示“缓存于 10:24 · 可能已过期”。
2. `TabRow` 六项（横向可滚动）：任务点 / 资料 / 作业 / 考试 / 成绩 / 讨论。选中项写入 `SavedStateHandle`。
3. Tab 内容：
   - 任务点：行 = 类型图标 + 名称 + 状态（未开始/进行中/已完成/不支持）+ 进度；不支持类型（测验/直播/音频/文档）显示 `Badge("首版不支持")`。
   - 资料：`ArrowPreference`（文件名、大小）；点击只提供“打开官方页面”。
   - 作业 / 考试：行 = 标题、截止、状态（未提交/已提交/已过期）；点击进只读详情。
   - 成绩：`Card` 内表格（项目 / 成绩 / 占比）；无数据用空态。
   - 讨论：行 = 标题、作者、回复数；点击进只读详情。

只读详情页统一：`SmallTopAppBar(标题)` + 内容 `Card` + 底部 `Button("打开官方页面")`；不提供任何应用内编辑。

## 4. 签到

### 列表

路由：`Route.Attendance`。`SmallTopAppBar("签到")`，`actions`：消息入口、头像入口。检查只由 FAB 承担。

- `TabRow` 两项：待处理 / 历史。
- 待处理 `Card`：类型图标、`title4` 事件名、`body2` 课程 + 剩余时间、账号 `Badge`、`Button("去确认")`；`Unknown` 状态按钮改为“查看状态”。
- 历史：按日期 `SmallTitle` 分组，行 = 结果图标（成功/失败/过期/未知）+ 事件名 + 时间 + 账号。
- FAB：`Refresh` 立即检查；徽标数字 = 待处理数量。
- 空态：从未监控 → 引导开启；监控中无事件 → “暂无待处理签到”。

### 详情 / 确认

路由：`Route.AttendanceConfirm(eventId)`。`SmallTopAppBar("确认签到")`；返回时若已进入 `Submitting` 则禁止返回并提示。

结构（单页 + 固定提交栏）：

1. 事件 `Card`：课程、事件名、类型、剩余有效时间、**发现账号**。
2. 账号说明：`body2`“该事件由 账号 A 收到；其他账号未收到，不能提交”。其他账号不显示为可选项。
3. 载荷区（按类型渲染）：
   - 普通：无输入，显示提交说明。
   - 签到码：`TextField`，数字键盘，长度校验。
   - 位置：地图卡（静态预览）+ 当前定位状态 + `Button("重新定位")`；定位失败禁用提交。
   - 拍照：CameraX 预览 + 快门 + 重拍；不读取相册。
   - 手势：3×3 点选路径，支持重置；少于 4 点禁用提交。
   - 二维码：扫描预览 + 切换“手动输入载荷”。
   - 签退：无输入，文案“确认签退”。
4. 结果区：`Submitting` 显示 `ProgressIndicator` + “提交中，请勿退出”；`Unknown` 显示 `errorContainer` 卡 + `Button("重新查询")`；`Failed` 显示原因 + 仅在回查确认未签到后出现“重新提交”。

底部固定栏：`Button("确认提交")`（`primary`）；点击先弹 `OverlayDialog` 二次确认（含账号、类型、载荷摘要）；提交中按钮禁用并显示 loading。

## 5. 任务

路由：`Route.Tasks`。`SmallTopAppBar("任务")`，`actions`：消息入口、头像入口、策略设置。

- `TabRow` 三项：运行中 / 队列 / 历史。
- 运行中：
  - 无任务：`MiuixIcons.Play` + “没有正在运行的任务” + `Button("去选择课程")`。
  - 有任务：大 `Card`（课程、任务点、进度条、已用时长）+ 按钮行（暂停/继续/停止）；`Blocked` 时上方插入阻断原因 `Card`。
- 队列：LazyColumn；每行左侧拖拽手柄（长按拖动重排），中间课程名 + 任务点数 + 预计时长，右侧删除 `IconButton`；重排立即写库。
- 历史：按日期分组，行 = 课程、任务点、结果、时长；支持下拉刷新。
- FAB：`Pause`/`Play`，与运行状态同步。

## 6. 消息中心

路由：`Route.Messages`。`SmallTopAppBar("消息")`，`actions`：全部已读。

- `TabRow` 两项：全部 / 未读。
- 筛选行：账号、类型（`OverlayDropdownMenu`）。
- 列表行：类型图标、`title4` 标题、`body2` 摘要、`footnote1` 相对时间、未读圆点；点击跳转对应页面（签到事件、课程详情、诊断）。
- 空态：“没有消息”；筛选无结果：“没有符合条件的消息” + 清除筛选。

## 7. 我的

路由：`Route.Me`。`SmallTopAppBar("我的")`，`actions`：消息入口。

- 顶部账号 `Card`：当前账号、学校、会话状态；点击切换。
- 分组 `Preference` 列表（`SmallTitle` 分隔）：
  - 外观：底栏项目（5 个 `SwitchPreference`，首页开关禁用）、底栏样式、玻璃强度、动效、主题色、明暗模式。
  - 通知：五个渠道开关、免打扰、锁屏摘要。
  - 自动化：签到监控、学习策略、精确提醒。
  - 权限与后台：通知、相机、定位、精确闹钟、电池白名单、自启动。
  - 数据：备份、恢复、导出诊断、清除缓存。
  - 关于：版本、开源许可、检查更新、项目主页。

## 8. 权限

路由：`Route.Permissions`。每行 `ArrowPreference`：title、状态 summary（已授予/未授予/已撤销）、右侧 `Button("去设置")` 或箭头。

- 精确闹钟额外显示“精确 / 近似”与说明。
- 电池与自启动仅跳转系统页，应用不调用免优化弹窗。

## 9. 外观

路由：`Route.Appearance`。

- 主题色：8 个 `ColorPalette` 预设 + `ColorPicker`；“跟随系统取色”开关。
- 明暗：`RadioButtonPreference`（跟随系统/亮/暗）。
- 底栏样式：三项单选，选中“图标+文字”时下方提示“将改为贴底栏”。
- 玻璃强度：自动/强烈/均衡/克制。
- 动效：丰富/均衡/轻量/关闭。
- 顶部或底部放实时预览卡（玻璃 FAB + 底栏缩略）。

## 10. 通知

路由：`Route.Notifications`。

- 五个 `SwitchPreference`：签到、截止日期、学习任务、后台服务、登录失效。
- 免打扰：开关 + 起止时间（`OverlaySpinnerPreference` 选小时）。
- 锁屏摘要隐藏：`SwitchPreference`。
- 每项下方 `footnote1` 说明用途；关闭签到渠道时提示“监控仍会运行，但不会通知”。

## 11. 自动化

路由：`Route.Automation`。

- 签到监控：`SwitchPreference`；开启前检查通知权限与账号状态。
- 学习策略：仅 Wi-Fi、电量下限（`SliderPreference`）、每日时段起止、完成后停止。
- 精确提醒：显示当前精度与跳转按钮。
- 每项变更立即写 DataStore，服务读取同一数据源。

## 12. 诊断

路由：`Route.Diagnostic`。

- 服务状态 `Card`：两个前台服务状态、IM 连接、轮询间隔、精确提醒精度、最近错误。
- 协议健康：最近 24h 成功率、429/5xx 计数。
- 失败分类：按类型折叠列表。
- 操作历史：可筛选（账号/类型/时间），`paragraph` 展示脱敏详情。
- 导出：`Button("导出诊断")`，本地加密文件，不自动上传。

## 13. 备份

路由：`Route.Backup`。

创建：

1. 密码 `TextField` ×2 + 强度提示。
2. 生成恢复码：一次性展示 `Card`，提供复制；`CheckboxPreference("我已保存恢复码")` 未勾选不能继续。
3. 导出：系统文件选择器保存 `.cpbak`。

恢复：

1. 选择文件 → 输入密码或恢复码。
2. 预览：版本、账号数、课程/历史条数、创建时间。
3. 确认 `OverlayDialog("将替换当前数据")` → 临时库校验 → 原子替换 → 重启应用。
4. 失败：错误密码/篡改/高版本分别提示，原数据不变。

警告卡常驻：“备份不含登录状态，恢复后需重新登录”。

## 14. 更新

路由：`Route.Update`。

- 当前版本、检查按钮；仅点击时联网。
- 有更新：版本号、更新说明、文件大小、`Button("下载")`。
- 下载后逐项显示校验：SHA-256 / 包名 / 版本号 / 签名指纹；全部通过才出现“安装”。
- 任一失败：`errorContainer` 卡 + 失败项 + “重新下载”；不打开安装器。
- 仓库不可用：显示“检查更新不可用”，不重试轮询。

## 15. 全局状态

- 空状态：`Icon` + `title3` + `body2` + 可选 `Button`；不使用插画图片。
- 错误状态：按 `OperationResult` 分类（网络 / 登录失效 / 协议变更 / 权限 / 服务受限 / 未知），每类固定文案 + 下一步动作。
- 登录失效：顶部状态条 + 对应账号 `Badge`；不影响其他账号页面。
- 加载：`ProgressIndicator` 居中，超过 1 秒才显示，避免闪烁。
- Snackbar 用于一次性结果（已复制、已保存），不用于需要处理的错误。

## 16. 页面与需求映射

| 页面 | 需求 |
|---|---|
| 登录/账号 | ACCT-01、ACCT-02、ACCT-11 |
| 首页 | UI-15、NTF-08 |
| 课程列表/详情 | ACA-01、ACA-02、ACA-03 |
| 签到列表/确认 | ATT-03、ATT-07、ATT-08、ATT-09、ATT-10 |
| 任务三 Tab | LRN-01、LRN-07、LRN-11 |
| 消息中心 | NTF-08 |
| 我的/权限/外观/通知/自动化 | UI-10、BKG-06、NTF-04、SEC-04 |
| 诊断 | OPS-01、SYS-04 |
| 备份/更新 | BAK-01、BAK-05、UPD-02、UPD-03 |
