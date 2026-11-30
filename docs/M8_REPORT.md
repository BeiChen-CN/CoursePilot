# M8 系统集成 — 开发结果

- 日期：2026-10-23
- 环境：Android 16 / API 36 模拟器
- 构建：Debug 与签名 Release

## 已实现

### 1. 后台服务与恢复

- `AttendanceMonitorService`：`specialUse`，最多 5 账号轮询；仅在通知权限允许且用户开启监控后启动。
- `StudyRunnerService`：`dataSync`，全局单学习任务；通知动作暂停/继续/停止；任务暂停、阻断、完成或失败后自动结束服务。
- **6 小时/24 小时限额**：按 `stat_events` 的当天学习分钟累计，跨进程持久化；服务启动前与运行中每分钟检查，达到 360 分钟暂停并通知。
- 开机：`BootReceiver` 只尝试恢复签到 `specialUse` 服务，并把所有 Running 学习任务转 Paused、重建提醒；学习不会自动启动。
- 强制停止：系统不会自动恢复；权限页明确说明。
- 精确闹钟权限变化：`SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED` 触发提醒重建。

### 2. WorkManager

- `MaintenanceWorker` 每 6 小时：清理消息/统计、重建提醒、刷新小组件。
- 不承担签到轮询或学习执行；`dumpsys jobscheduler` 已看到 WorkManager 任务。

### 3. 通知

- 五个固定渠道：签到、截止、学习任务、后台服务、登录状态。
- 签到/登录失效通知读取用途开关、免打扰时段与锁屏隐藏；截止提醒由调度器传入相同策略。
- 学习通知提供暂停/继续/停止，动作幂等。
- 通知拒绝时设置页显示“未允许”，监控开关会阻止启动并给出原因。

### 4. 桌面小组件与磁贴

- Glance `CoursePilotWidget`：显示待处理签到数量与最近截止时间；30 分钟周期刷新，维护任务也会刷新；点击打开应用。
- `CoursePilotWidgetReceiver` 已在 `dumpsys appwidget` 注册。
- `AttendanceTileService`：快捷设置磁贴“立即检查签到”，显示待处理数量；点击执行一次 `checkAll`，不启动轮询服务。已注册 `BIND_QUICK_SETTINGS_TILE`。

### 5. ICS 导出

- 课程详情对作业/考试提供“导出截止日历 (.ics)”，使用系统文件选择器，无日历权限。
- 内容含 `VCALENDAR/VEVENT`、UTC `DTSTART/DTEND`、转义后的标题与课程；单测验证合法性与转义。

### 6. OEM 与诊断

- 权限页新增 OEM 后台限制说明与“应用设置”入口；不调用免优化授权弹窗。
- 诊断页显示真实状态：签到服务、学习服务、IM 不可用原因、轮询间隔、精确/近似闹钟、通知授权、电池优化、本地数据。

## 验证

| 检查 | 结果 |
|---|---|
| `:app:testDebugUnitTest` | 21 个通过：学习/签到状态机、策略、ICS、提醒 |
| `:app:connectedDebugAndroidTest` | 33 个通过：学习仓库 7、签到/账号/迁移/提醒 |
| 组件注册 | `dumpsys appwidget` 有 widget provider；`dumpsys jobscheduler` 有 WorkManager；`dumpsys package` 有 TileService |
| 服务 | `StudyRunnerService` `isForeground=true types=0x1`（dataSync）；`AttendanceMonitorService` `isForeground=true types=0x40000000`（specialUse） |
| 权限审计 | Release 仅含网络、通知、精确闹钟、开机、两类 FGS、相机、前后台精确/粗略定位；WorkManager 合并了普通 `WAKE_LOCK`。无悬浮窗、无障碍、MANAGE_EXTERNAL_STORAGE、后台定位 |
| Release | 安装启动无崩溃；诊断页显示真实状态 |

Release APK：6,844,207 字节，SHA-256 `9b5c489fe639d6472a1973ba65d106d28f6cf06d5f865fc36fb8a0ec67628287`。

## 截图

| 文件 | 内容 |
|---|---|
| `shots/255-m8-release-home.png` | Release 首页 |
| `shots/256-m8-diagnostics.png` | 真实服务/轮询/闹钟状态 |
| `shots/257-m8-release-final.png` | Release 最终首页 |

## 未完成 / 未实测

1. 未实际重启设备验证 BootReceiver；仅验证注册与代码路径。
2. 未把小组件放到桌面、未把磁贴加入快捷设置，未做视觉验收；只验证 provider/service 注册。
3. 未把学习时长推到 360 分钟验证限额通知。
4. 未在 Doze、强制停止、HyperOS 清理、无通知权限、精确闹钟撤销后做整机状态矩阵。
5. 课程无数据，ICS 仅单测，未在真实课程页点击导出。
6. 小组件刷新依赖 30 分钟周期/维护任务；数据变化不会即时推送。
7. IM 仍不可用（EaseMob 需要登录密码派生的凭据）；诊断页明确显示。
