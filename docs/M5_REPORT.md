# M5 账号与校园只读 — 开发结果

- 日期：2026-10-22
- 环境：Android 16 / API 36 模拟器，1080×2400、420dpi
- 构建：Debug（`app.coursepilot.android.debug`）与签名 Release（`app.coursepilot.android`）

## 已完成并验证

### 1. 多账号与隔离

| 项 | 实现 |
|---|---|
| 账号上限 | `AccountPolicy` 纯规则：5 个上限、`(schoolFid, upstreamUid)` 唯一；重复账号更新会话而不新增 |
| 会话存储 | 每账号一个 Keystore AES-256-GCM 文件；Cookie 不进入 Room；M4 的单会话在首次启动时校验并接管 |
| 账号切换 | 活动账号 ID 存 DataStore；切换后校验会话并同步该账号课程 |
| 失效隔离 | 只把对应账号标为 `Expired` 并发送消息与通知；其他账号状态不变 |
| 删除级联 | 会话、课程缓存、校园条目、消息、提醒、统计、签到历史与 AlarmManager 提醒一并清理 |
| 登录串行 | `WebViewGate` 新增整屏租约；同一进程只能打开一个官方登录页 |
| 恢复备份 | 无加密会话的账号标为 `Missing`，不发起上游请求 |

### 2. 数据层

Room 升级到 v2，保留 v1 数据：

- 新表：`academic_items`、`messages`、`reminders`、`stat_events`。
- 新列：`accounts.last_validated_at`；`courses.teacher / progress_percent / class_id`。
- 迁移 `MIGRATION_1_2` 逐列/逐表新增，Room 导出 `1.json`、`2.json`，迁移测试通过。
- 课程缓存按账号保存；同步成功才替换，失败保留旧快照。24 小时后标记“可能已过期”，空课程列表也记录同步时间。
- 修复空课程账号被误判为解析失败：`channelList: []` 与“暂无课程”按成功空列表处理。

### 3. 消息中心

- 真实事件写入：登录失效、课程同步失败；`delivery_key` 唯一索引去重。
- 90 天保留，启动时清理；账号、类型、未读筛选；单条已读与全部已读；顶部胶囊未读徽标。
- 消息类型共 5 类，类型筛选改为下拉，避免 6 个标签挤出屏幕。

### 4. 截止提醒

- 72 / 24 / 2 小时三档；唯一身份 `itemKey + dueVersion + offsetMinutes`，改期后旧提醒取消、新提醒生成。
- 精确闹钟可用时 `setExactAndAllowWhileIdle`；不可用时 `setAndAllowWhileIdle`，设置页显示当前精度与待触发数量。
- 开机、改时间、改时区、应用升级、应用启动时从数据库重建；PendingIntent 使用稳定 data URI。
- 触发后写消息并发送通知；重复广播幂等；免打扰时段静音，锁屏隐藏时使用 `VISIBILITY_SECRET`。
- 五类通知渠道已创建：签到、截止日期、学习任务、后台服务、登录状态。

### 5. 本地统计

- 本周学习分钟、签到总数/成功数、失败分类（网络、服务响应、解析、登录失效、请求频繁、其他）。
- 数据来自 `stat_events` 与签到表；M6/M7 未接入前对应项显示“暂无记录”，不伪造数据。

### 6. 界面

- 首页：账号状态、需重新登录提示、本地统计、课程缓存时间与过期标记。
- 账号：2/5 计数、活动账号、状态色、切换、删除二次确认、添加/重新登录入口。
- 课程：缓存时间/过期提示；详情六分类读取本地缓存条目，并提供“打开学习通官方页面”。
- 消息、通知、自动化、诊断接入真实数量与提醒精度。
- 首页移除了会遮挡“同步课程”的 FAB；该入口将在 M7 学习队列可用时恢复。
- 分页宽度按可用宽度自适应，200% 字体下不再被裁切。

## 构建与测试

| 检查 | 结果 |
|---|---|
| `:app:testDebugUnitTest` | 通过：提醒三档/改期/幂等、账号策略、空课程与课程解析 |
| `:app:connectedDebugAndroidTest` | 12 个通过：账号隔离与级联（7）、迁移（1）、提醒调度（3）、界面种子（1） |
| 平台闹钟 | `dumpsys alarm` 显示 4 条包名告警；允许精确闹钟时 `window=0 exactAllowReason=permission`，撤销后 `window=+1h flags=0x20` |
| 通知 | 授予通知权限后触发提醒，`dumpsys notification` 出现 `channel=deadline vis=SECRET` |
| 界面 | 登录失效首页、2 账号列表、删除确认、消息已读与筛选、课程缓存/六分类、200% 字体、提醒精度三态 |
| Release | 签名 Release 构建、覆盖安装、启动无崩溃 |

Debug 变体使用测试数据检查界面（截图 189–210）；Release 数据未被注入或清除。

Release APK：3,944,441 字节，SHA-256 `e88dfbc5c1e88b368354ceeb1eb954b11ec8736e8f6ff87a60b325e1b6b3d7b1`。

## 阻塞

**校园六类只读的协议来源仍缺失。** M3 已确认账号没有课程，无法验证任务点、资料、作业、考试、成绩、讨论的端点与选择器；计划明确禁止猜测上游结构。M5 已交付缓存表、详情界面、官方页面入口与失败分类，但实际抓取需要至少一门真实课程。拿到有课程的账号后按 `docs/DECISIONS.md` ADR-036 的方式补充解析器与脱敏契约样本即可接入，无需改动 UI 或数据库。

其余 M6/M7 项（签到提交、学习执行、IM 轮询、后台服务）不在 M5 范围。

## 关键截图

| 文件 | 内容 |
|---|---|
| `shots/189-m5-home-seeded.png` | 登录失效首页与本地统计 |
| `shots/190-m5-accounts.png` | 2/5 账号、状态与切换 |
| `shots/191-m5-delete-dialog.png` | 删除账号二次确认 |
| `shots/192-m5-courses.png` | 课程缓存与过期标记 |
| `shots/193-m5-course-detail-tasks.png` | 课程详情任务点 |
| `shots/194-m5-course-detail-assignments.png` | 作业截止时间与已提交 |
| `shots/197-m5-messages.png` | 消息中心与未读 |
| `shots/203-m5-message-type-popup.png` | 类型下拉筛选 |
| `shots/206-m5-messages-font200-fixed.png` | 200% 字体消息页 |
| `shots/207-m5-accounts-font200-fixed.png` | 200% 字体账号页 |
| `shots/209-m5-automation-reminders.png` | 近似提醒状态 |
| `shots/210-m5-automation-exact.png` | 精确提醒状态 |

## 尚未验收

- 真机玻璃性能、Android 10/12 低版本降级（M4 遗留）。
- 平板/折叠屏上的账号与消息布局。
- 真实双账号切换（当前无第二个可用账号；隔离由 Room/AccountManager 测试覆盖）。
- TalkBack 完整流程。
