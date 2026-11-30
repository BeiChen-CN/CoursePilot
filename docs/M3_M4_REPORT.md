# M3 / M4 开发结果

- 日期：2026-10-22
- 范围：协议纵向切片（M3）与 UI 重写（M4）

## M3 已完成并实测

| 项 | 结果 |
|---|---|
| 官方 WebView 登录 | 完成。移动 UA、仅允许 `chaoxing.com` 及子域、禁用文件/内容访问、禁用混合内容、无 JS 桥 |
| Cookie 导出与清理 | 登录成功后导出 Cookie；关闭 WebView 时清 Cookie、历史、缓存 |
| 会话校验 | `i.chaoxing.com/base` 解析姓名，实测返回“姜北尘” |
| 会话加密存储 | Keystore AES-256-GCM，按账号哈希文件名；应用重启后自动恢复并校验成功 |
| 课程列表协议 | 采用 `cxOrz/chaoxing-signin`（MIT）端点：`POST mooc1-1.chaoxing.com/visit/courselistdata`，body `courseType=1&courseFolderId=0&courseFolderSize=0`，解析 `course_<courseId>_<classId>` |
| 空账号处理 | 实测账号返回 `channelList: []` 与“无课程”页面，应用按空列表处理并展示空状态 |
| Cookie 隔离单测 | 4 个用例通过：账号隔离、过期过滤、同名覆盖、清空 |

## M3 未完成（阻塞）

- **视频心跳、阅读完成、只读校园数据**：没有课程可验证，未编写解析器，避免凭空猜测端点。协议来源已记录在 ADR-036，拿到有课程的账号后可接。
- **签到活动与提交**：活动遍历依赖课程列表，同样被空账号阻塞；端点已确认（`mobilelearn.chaoxing.com`）。

## M4 UI 当前实现与本次修订

页面统一使用 Miuix 的 `Card`、`ArrowPreference`、`SwitchPreference`、`ListPreference`、`SmallTitle`、`TabRow`、`TextField` 与 `SuperBottomSheet`；各页面通过 `ScreenTabs` 复用分页。主导航提供悬浮玻璃与标准底栏两种样式，均显示图标与文字。

| 页面 | 当前行为 |
|---|---|
| 首页 / 我的 | 未登录时展示登录入口和说明；不填充示例学习记录 |
| 课程 | 搜索、完成状态筛选与空状态；筛选在主导航切换后保留 |
| 签到 | 待处理 / 历史分页、签到方式说明与输入练习；明确说明练习不会提交 |
| 任务 | 运行 / 队列 / 历史分页，空状态与学习策略入口 |
| 消息 | 全部 / 未读分页、账号文本与类型筛选，当前无消息时显示空状态 |
| 外观 | 明暗、动态取色、8 色板、底栏样式、玻璃效果与动效；选择通过 DataStore 保存 |
| 通知 | 五类提醒偏好、免打扰开关及起止时间、锁屏摘要隐藏；不修改系统勿扰模式 |
| 自动化 | Wi-Fi、电量下限、每日时段等本机偏好；说明当前没有接入任务执行与后台签到监控 |
| 登录 | 官方 WebView；返回或取消先显示退出确认，可继续登录或确认退出 |

配置变更修复：设置 DataStore 为进程内单例，继续使用原 `files/coursepilot_settings.preferences_pb` 路径，防止 Activity 重建时重复打开同一个文件；返回栈保存页面名称，字体变更后仍能返回原父页面。分页尺寸随系统字体增大，文字较多时横向滚动。

## 本次构建与运行验证

- `:app:assembleDebug :app:assembleRelease --quiet` 成功；签名 Release 覆盖安装成功。
- 实际点击检查课程、签到、签到方式、任务、我的、外观、通知、自动化与消息页面。
- 悬浮玻璃 / 标准底栏切换生效；课程“未完成”筛选在离开并返回后仍为选中状态。
- 免打扰开关与起始时间修改后，强制停止、覆盖安装并重新启动，设置仍保留；验证后还原原值。
- 前台反复切换 100% / 200% 字体，进程 PID 保持不变；200% 字体下检查设置说明、分页与两种底栏；配置变更后从通知页返回“我的”。
- 官方登录页实际加载；“继续登录”关闭确认框，“退出登录”返回“我的”。未在本次验证中输入账号凭据。
- 检查暗色外观、签到与消息页面；完成后还原跟随系统、100% 字体与默认悬浮底栏。

本次截图位于 `prototype/shots/`：`134-miuix-bar-selector.png`、`136-miuix-standard-courses.png`、`140-miuix-font200-navigation-options.png`、`142-miuix-font200-floating-courses.png`、`146-miuix-login-exit-dialog.png`、`147-miuix-automation.png`、`148-miuix-dark-appearance.png`、`150-miuix-dark-messages.png`、`151-miuix-final-home.png`。

## 悬浮导航修复验收（2026-10-22）

- **竖条硬边**：Tab 的默认矩形按压反馈与液态指示器叠加。关闭该默认 indication，保留点击、键盘和选择语义，按压反馈统一使用液态高光。主胶囊、彩色采样副本与指示器分别显式裁剪最终输出；缩放位于裁剪外层，采样保留对应反变换。
- **横向拖拽**：手势放在公共祖先，彩色采样副本只绘制、不接收触控；拖拽使用绝对位置计算页坐标，松手提交最终页面，取消则恢复当前选中页。关闭动效时仍可拖拽，仅取消弹性和橡皮筋动画。
- **玻璃样式**：对照 [KernelSU 悬浮底栏](https://github.com/tiann/KernelSU/blob/6d31a61370838380177dc5c46fb838f6ba7d639a/manager/app/src/main/java/me/weishu/kernelsu/ui/component/FloatingBottomBar.kt) 的胶囊比例、4dp 内边距、透镜、双峰高光和按压形变，保持本应用五项导航；外侧边距为24dp。
- **真正悬浮的顶栏**：浮动模式移除 Scaffold 顶栏占位。17个滚动页面通过列表 contentPadding 避让胶囊，滚动视口可进入胶囊背后；仅保留系统状态栏与显示缺口安全区。胶囊高度随文字实际测量，标题区域消费点击，避免点穿下方设置项。

验证环境：Android 16 / API 36 模拟器，1080×2400、420dpi。Debug / 签名 Release 构建成功，Release 覆盖安装成功。实际完成浅色与暗色的完整慢拖、松手及点击过程抓帧，指示器边界保持圆弧；验证拖拽切换、关闭动效拖拽、左侧越界、切后台取消拖拽、200%字体变更后拖拽、标准底栏切换、顶栏背后滚动、下拉菜单、返回操作及顶栏点击不修改下方偏好。完成后恢复跟随系统、默认蓝色、均衡动效、液态玻璃和100%系统字体。真机玻璃性能仍待验收。

最终截图：`prototype/shots/178-nav-verified-dark-motion.png`、`181-nav-verified-light-motion.png`、`182-nav-verified-top-overlay.png`、`184-nav-verified-font200.png`、`185-nav-verified-final-home.png`、`187-nav-verified-tap-motion.png`。

Release APK SHA-256：`e164e845e6f5622f6e5d6dc9ebc5b1a2bef0b7fee983eb574867eb8656efec9d`。

## 已知限制

1. 协议层仍只完成登录、会话与课程列表；没有有课程的账号可验证视频、阅读、校园详情和签到提交。
2. 通知与自动化页面保存偏好，后台监控、提醒调度及学习执行尚未接入。
3. 页面未接入完整 Room 数据流；备份、恢复、更新和课程日历导出尚不可用，页面应按真实状态说明。
4. 200% 字体仅在当前模拟器检查；平板、折叠屏、TalkBack、低 API 玻璃降级及真机性能仍未验收。

## 早期版本截图（非本次验收）

| 文件 | 内容 |
|---|---|
| `shots/25-m4-home.png` | 首页亮色 |
| `shots/26-m4-attendance.png` | 签到页 |
| `shots/27-m4-me.png` | 我的 |
| `shots/28-m4-appearance.png` | 外观 |
| `shots/29-m4-confirm.png` | 确认签到 |
| `shots/30-m4-dark.png` | 首页暗色 |
| `shots/31-m4-courses.png` | 课程空状态 + 示例 |
| `shots/32-m4-release.png` | Release 构建运行 |
| `shots/33-m4-final.png` | Release 最终首页 |
| `shots/38-m4-courses.png` | 课程列表（修复点击后） |
| `shots/39-m4-detail.png` | 课程详情（二级页隐藏底栏） |
| `shots/40-m4-tasks.png` | 任务页 |
| `shots/43-m4-bar.png` | 自绘玻璃底栏（亮色） |
| `shots/44-m4-bar-dark.png` | 自绘玻璃底栏（暗色） |
| `shots/45-m4-bar-final.png` | 底栏最终态 |
| `shots/46-m4-release-final.png` | Release 最终运行 |
| `shots/49-m5-appearance.png` | 重构后的外观页 |
| `shots/51-m5-glass-off.png` | 玻璃关闭（纯色底栏） |
| `shots/54-m5-final.png` | 液体玻璃 + 默认 FAB |
| `shots/55-m5-dark-liquid.png` | 暗色液体玻璃 |
| `shots/56-m5-release.png` | Release 最终构建 |
