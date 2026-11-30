# M6 签到系统 — 开发结果

- 日期：2026-10-22
- 环境：Android 16 / API 36 模拟器
- 构建：Debug（`app.coursepilot.android.debug`）与签名 Release

## 开源实现尽调（先查后用）

| 仓库 | 许可证 | 结论 | 采用 |
|---|---|---|---|
| [cxOrz/chaoxing-signin](https://github.com/cxOrz/chaoxing-signin) | MIT，2025-03-16 归档 | activelist、preSign、stuSignajax、七类参数、网盘上传 | 采用协议事实 |
| [kuizuo/chaoxing-sign](https://github.com/kuizuo/chaoxing-sign) | MIT，2026-02-05 归档 | `checkSignCode`、手势复用 `signCode`、位置 analysis 链路、`success2` 过期、二维码参数 | 采用协议事实 |
| [mkdir700/chaoxing_auto_sign](https://gitee.com/mkdir700/chaoxing_auto_sign) | MIT | `pcStuSignController/preSign`、页面文案判型、5 分钟轮询 | 参考；轮询按本项目 20/60 秒规格 |
| [aquamarine5/ChaoxingSignFaker](https://github.com/aquamarine5/ChaoxingSignFaker) | AGPL-3.0 | `userStatus` 已签集合 `{1,2,3,9}`；`signInId/signOutId`；二维码 `signDetail` | 仅参考字段语义，未复制代码 |
| [Aemiser/chaoxing_sign](https://github.com/Aemiser/chaoxing_sign) | GPL-3.0 | 七类含“指定位置二维码” | 仅参考，未复制 |
| [Clansty/superstar-checkin](https://github.com/Clansty/superstar-checkin) | GPL-3.0 | IM 推送、二维码 OCR | 仅参考 |
| [eric-gitta-moore/chaoxing-sign-app](https://github.com/eric-gitta-moore/chaoxing-sign-app) | GPL-3.0 | uni-app，无 CameraX；activelist | 仅参考 |
| [CofbroTeam/Doraemon](https://github.com/CofbroTeam/Doraemon) | **无 LICENSE（保留所有权利）** | 九宫格手势、preSign 教师坐标、本机多账号代签、LeanCloud 好友 Cookie 共享 | 仅参考字段/交互，未复制代码 |
| [hamoo9807/XXT_Doraemonfix](https://github.com/hamoo9807/XXT_Doraemonfix) | **无 LICENSE** | Doraemon 二次开发；移除好友/IM，保留本机多账号 | 仅参考，未复制 |
| 其余 Python/Java 仓库 | 无 LICENSE 或 GPL | 无签退、无状态查询 | 仅参考字段 |

**全量结论**：没有找到“签退专用提交端点”。各实现都把签退视为另一个活动（`signInId/signOutId` 关联），实际提交仍是 `stuSignajax`；也没有“个人签到结果”专用 REST 端点。二维码 `enc` 只能来自扫码/粘贴或活动详情。

用户确认的产品取舍：位置默认真实定位、可选教师位置；手势为 3×3 画线；好友即本机多账号一键全签；提交一次确认所有选中账号；优先做 IM、签退提醒、位置范围、统计导出、二维码图片识别。

## 已实现

### 1. 状态机与幂等

- `Discovered → AwaitingConfirmation → Submitting → Succeeded|Failed|Expired|Unknown`，终态不可回退；完整迁移矩阵单测。
- `Submitting` 通过单条 SQL `UPDATE ... WHERE state IN ('Discovered','AwaitingConfirmation') AND 未过期` 原子落库，双击只有一个 claim。
- 执行器只接受 `AttendanceClaim`；缺少 claim 无法提交。提交前再次校验 `confirmation_id` 与 `Submitting`，进程重启或重复调用不会二次请求上游。
- 应用在 `Submitting` 时被杀：启动时统一转为 `Unknown`，禁止自动重提。
- `Unknown` 回查最多 3 次（5/15/45 秒），失败保持 `Unknown`；只有用户勾选“已在官方页面确认未签到”才回到确认页。
- 上游返回 `success`/`您已签到过了` 视为成功；`success2` 视为过期；超时/断连/空响应为 `Unknown`。

### 2. 七类载荷

| 类型 | 实现 |
|---|---|
| 普通 | `stuSignajax` 公共参数 |
| 签到码 | `checkSignCode` 校验 → 200ms → `stuSignajax` 带 `signCode` |
| 手势 | 3×3 Canvas 连续画线（至少 4 个不重复点）→ `signCode` 为路径数字串 |
| 位置 | 默认真实定位；可切换为 preSign HTML 中的教师坐标（`#locationLatitude/#locationLongitude/#locationText`，范围可选）；显示距离与范围，缺范围时明确说明。提交走 `analysis/analysis2` + `address/lat/lon/ifTiJiao/validate` |
| 拍照 | CameraX 现场拍摄 → 网盘 token/upload 取 `objectId` → `stuSignajax`；提交后删除缓存照片 |
| 二维码 | ZXing 扫描、相册/截图图片识别、手动输入三条路径 → 提取 `enc` → `stuSignajax` |
| 签退 | 识别 `signInId` 关联的签退活动，发送“签退提醒”；不提交，提供“打开官方页面” |

- 签到码与二维码载荷不写入数据库；签到码仅存在页面内存。
- 位置无权限/无定位、相机拒绝、手势不足 4 点、二维码为空时提交按钮禁用并给出原因。
- 未实现虚拟定位、相册选图、伪造照片。

### 3. 轮询 / 前台服务

- `AttendanceMonitorService`（`specialUse`）承载最多 5 个账号独立循环，按账号错峰 2.5 秒。
- 活跃 20 秒、空闲 60 秒 + 随机抖动；429/网络失败指数退避 30 秒起、上限 10 分钟；网络恢复立即重置并检查。
- 登录失效只暂停对应账号；其他账号继续。
- 通知渠道 `attendance`，同一事件固定通知 ID；结果更新同一条通知。
- 设置页显示“监控运行中/未启动/需通知授权”，开关即时启停服务。`dumpsys` 验证 `isForeground=true`、`types=0x40000000`、停止动作存在。

### 4. 发现与去重

- `activelist`（`fid=0`、课程/班级）→ `getPPTActiveInfo` 判定 `otherId/ifphoto`。
- 只接受 `status=1`、`otherId 0..5`、开始 2 小时内。
- 唯一键 `accountId + upstreamEventId` 与 `accountId + fingerprint`；重复扫描 `INSERT IGNORE`，不重置状态。
- 无稳定 ID 时按 ADR-006 五字段 SHA-256 指纹。
- 发现即写一条待处理消息并发送通知；重复发现不新增消息。

### 5. UI 与批量

- 签到列表：监控状态、立即检查、待处理/历史、统计卡（待处理/成功/失败/未知/过期）、剩余时间、发现账号、结果原因。
- 确认页：事件信息、账号归属说明、七类表单、载荷摘要二次确认、提交中禁止返回、Unknown 回查/人工确认。
- **本机多账号一键全签**：发现账号必选；其他 Active 本机账号默认全选、可取消；一次确认后为每个账号建立独立事件/claim，复用同一载荷并行提交。照片为每个账号复制临时文件，避免首次删除影响其他账号。Expired/Missing 账号禁用。
- **位置**：进入页面加载教师要求位置；开关默认关闭（真实定位），开启后使用教师坐标；显示教师地址/范围、真实定位距离及是否在范围内。
- **历史**：CSV 导出（系统文件选择器，UTF-8 BOM），列含账号、课程、标题、类型、状态、发现时间、结果。
- 200% 字体；CameraX 预览、真实定位、画线手势、二维码扫描/图片识别均打开验证。

## 测试

| 检查 | 结果 |
|---|---|
| `:app:testDebugUnitTest` | 通过：状态机全矩阵、载荷校验、指纹稳定性、轮询/退避 |
| `:app:connectedDebugAndroidTest` | 25 个通过：账号隔离 7、签到仓库 10、批量代签 2、迁移 2、提醒 3、界面种子 1 |
| 真机/模拟器 | 签到列表/统计、签到码、真实定位、相机预览、画线手势、二维码扫描与图片入口、批量账号选择、Unknown、历史导出、FGS 通知 |
| 构建 | Debug/Release 签名构建通过 |

Release APK：5,724,398 字节，SHA-256 `ad72fde34fe52d0cda75b365a9f5765893d20d47116d3d60e0265fda67b561f8`。

## 阻塞与边界

1. **真实端到端签到**：没有可用课程/活动账号，无法验证上游真实响应；协议严格按 MIT 实现落地，失败会分类显示。
2. **签退**：所有已审计开源实现都只做活动跳转，没有独立提交端点；本版不提交签退，明确引导官方页面。
3. **结果回查**：无专用端点；仅当 preSign 返回 `primaryAttend.status ∈ {1,2,3,9}` 时升级为成功，否则保持 Unknown。该字段语义来自 AGPL 项目，仅作字段事实参考。
4. **IM 长连接**：未接入。当前 Chaoxing 的 EaseMob token 需要 `imEncryptedPassword`（登录响应中的加密密码）或已废弃的 `im.chaoxing.com/webim/me`；本项目 WebView 登录明确不读取密码，无法安全取得该凭据。继续轮询基线，不保存密码换取 IM。
5. **指定位置二维码**：`ifopenAddress` 需要活动详情字段，当前未缓存该字段。
6. 模拟器 CameraX 预览期间曾导致整个模拟器退出；相机预览已确认，但长时间采集稳定性需真机验证。二维码扫描使用 ZXing `CaptureActivity`，入口与权限流程已验证；该模拟器以 `-camera-back none` 启动，扫码页显示相机不可用，真机需实测。
7. 二维码扫描依赖 `com.journeyapps:zxing-android-embedded 4.3.0`（Apache-2.0）。

## 截图

| 文件 | 内容 |
|---|---|
| `shots/226-m6-release-attendance.png` | 未开启监控的空状态 |
| `shots/213-m6-attendance-list.png` | 待处理列表 |
| `shots/214-m6-confirm-code.png` | 签到码确认 |
| `shots/216-m6-confirm-dialog.png` | 二次确认 |
| `shots/217-m6-confirm-location.png` | 位置表单 |
| `shots/219-m6-location-state.png` | 真实定位与地址 |
| `shots/221-m6-confirm-photo.png` | 二维码表单 |
| `shots/223-m6-camera-preview.png` | CameraX 预览 |
| `shots/229-m6-confirm-gesture.png` | 手势表单 |
| `shots/230-m6-gesture-filled.png` | 手势路径 |
| `shots/232-m6-confirm-unknown.png` | 结果未知 |
| `shots/233-m6-manual-check-dialog.png` | 人工确认未签到 |
| `shots/234-m6-history.png` | 历史 |
| `shots/236-m6-qr-scanner.png` | 二维码扫描权限 |
| `shots/237-m6-qr-scanner-open.png` | 扫描页（模拟器无相机） |
| `shots/228-m6-monitor-running.png` | 前台监控运行 |
| `shots/238-m6-attendance-stats.png` | 签到统计卡 |
| `shots/243-m6-gesture-real-path.png` | 连续画线手势 |
| `shots/244-m6-qr-image-option.png` | 二维码扫描/图片识别 |
| `shots/245-m6-history-export.png` | 历史 CSV 导出 |
| `shots/246-m6-release-final.png` | Release 最终签到页 |
