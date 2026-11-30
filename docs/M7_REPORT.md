# M7 学习引擎 — 开发结果

- 日期：2026-10-22
- 环境：Android 16 / API 36 模拟器
- 构建：Debug 与签名 Release

## 开源协议来源

| 仓库 | 许可证 | 采用 |
|---|---|---|
| [Samueli924/chaoxing](https://github.com/Samueli924/chaoxing) | GPL-3.0 | 只参考端点/参数/字段：`knowledge/cards` 的 `mArg`、`ananas/status`、`multimedia/log`、`ananas/job/readv2`、MD5 `enc` 公式；未复制代码 |
| [cyear/chaoxing](https://github.com/cyear/chaoxing) | GPL-3.0 | 交叉核对移动端心跳参数与 `isPassed`；未复制 |
| [ocsjs/ocsjs](https://github.com/ocsjs/ocsjs) | MIT | 页面层“完成以服务端为准”的交互事实 |
| [qcxs/chaoxing](https://github.com/qcxs/chaoxing) | MIT | 只作为约束：完成由服务端校验，快进可能被 `isRollbackStatus` 回滚 |
| [LogicIronman/Chaoxing-Auto-Cource](https://github.com/LogicIronman/Chaoxing-Auto-Cource) | 无 LICENSE | 只参考章节页 URL/选择器与 iframe 判定；未复制 |

所有端点与参数均在代码注释标注来源；GPL/无许可证项目未复制任何代码、资源或文案。

## 已实现

### 1. 队列与单任务锁

- `LearningTask` 状态：`Queued → Running → Paused|Blocked|Completed|Failed`，终态不可回退；完整迁移矩阵单测。
- 数据库 `learning_lock` + 单事务 `start()`：第二个并发启动直接拒绝；UI 与前台服务共用同一把锁。
- 队列按 `position` 持久化；长按拖动跨半行触发重排，速度、删除、开始/继续均写库。
- 进程重启：所有 `Running` 任务转 `Paused` 并关闭未完成 run，清空锁；下次由用户继续。
- 历史 `learning_runs` 记录每次开始/暂停/完成/失败、已学秒数、断点与原因。

### 2. 视频心跳

- 任务点来自 `knowledge/cards` 的 `mArg`：解析 `attachments/defaults`，映射视频、阅读、测验、直播、音频、文档；已完成或 `isPassed` 不进入可用列表。
- `ananas/status/{objectId}?k={fid}&flag=normal` 取 `dtoken`/`duration`。
- 心跳 `mooc-ans/multimedia/log/a/{cpi}/{dtoken}`，参数含 `playingTime/duration/clipTime/objectId/otherInfo/courseId/jobid/userid/isdrag/view/enc/dtype/rt`，`enc` 为文档化的 MD5 公式。
- 每 30 秒真实时间推进；播放位置 = 真实经过秒 × 倍速（1.0–2.0x）；进度实时写库。
- 上游 `isPassed=true` 才标记完成；到时长但未确认则 `Failed`，不伪造完成。
- `403` → 暂停并标记账号登录失效；验证码/`validate` → `Blocked`；`isPassed=false` 继续；无自动无限重试。
- 心跳被拒绝立即 `Failed`，请求次数只有一次。

### 3. 阅读

- 协议 `ananas/job/readv2`（`jobid/knowledgeid/jtoken/courseid/clazzid`）优先。
- 协议失败、验证码或返回失败 → `Blocked`，显示原因与“打开页面继续”。
- 可见 WebView 回退页：加载官方 `studentstudy` 页面，顶部“停止并返回”，禁用文件访问、混合内容、多窗口与 JS 桥；退出销毁并清缓存；无隐藏 WebView 执行路径。

### 4. 策略与服务

- 仅 Wi-Fi、电量下限、每日时段在每次心跳前检查；不满足 → `Paused` 并写原因。
- 倍速 `1.0–2.0x`；任务行内可单独调整，运行中读取数据库最新值。
- `StudyRunnerService` 为 `dataSync` 前台服务：通知含暂停/继续/停止；任务暂停、阻断或完成后自动结束服务；6 小时上限到达时暂停并通知。
- 测验、直播、音频、普通文档在入队与 UI 双重拒绝，不会标记完成。

## 测试

| 检查 | 结果 |
|---|---|
| `:app:testDebugUnitTest` | 20 个通过：学习状态机/策略/倍速换算、签到安全、提醒 |
| `:app:connectedDebugAndroidTest` | 32 个通过：学习仓库 6（不支持类型、单锁、重排、重启恢复、历史、mArg 解析）、签到/账号/迁移/提醒 |
| 设备 | 队列、暂停卡、历史、速度选择、拖动入口；`StudyRunnerService` `isForeground=true types=0x1`（dataSync），启动后因缺少会话自动暂停并停止 |
| 构建 | Debug/Release 签名构建通过 |

Release APK：5,839,158 字节，SHA-256 `8ef3a3a0bbbd632d110589bf63937a1f8b3ef07bedc909a8a9da8b6e569fc90b`。

## 截图

| 文件 | 内容 |
|---|---|
| `shots/247-m7-tasks-running.png` | 运行中/暂停任务卡 |
| `shots/248-m7-tasks-queue.png` | 队列、拖动手柄、倍速、开始/删除 |
| `shots/249-m7-tasks-history.png` | 学习历史 |
| `shots/250-m7-release-tasks.png` | Release 空任务页 |
| `shots/252-m7-learning-service.png` | dataSync 前台服务运行 |
| `shots/254-m7-release-final.png` | Release 最终任务页 |

## 阻塞与边界

1. **真实课程/账号**：没有可用的课程会话，任务点抓取、视频心跳 `isPassed`、阅读 `readv2` 无法做真实端到端验证；解析失败会明确报错，不猜测。
2. **阅读完成判定**：协议 200 且无 error 视为成功（与参考实现一致），未二次核对章节 `已完成`；失败会回退可见页面。
3. **自动下一任务**：当前完成后需手动开始队列下一项，避免前台服务停止与自动启动竞态；这是安全取舍，不是自动连播。
4. **快进/倍速风险**：平台可能通过服务端回滚快进进度；应用按真实经过时间推进并只信 `isPassed`。
5. **6 小时限制**：服务级计时，未持久化跨进程 24 小时累计；M8 继续完善。
6. 图片/视频渲染、直播、音频与普通文档不在首版学习范围。
