# M9 稳定化与 1.0 发布报告

日期：2026-10-23

## 交付

- **加密备份与恢复**：`core:security` 的 `BackupEnvelopeV1`（Argon2id 密码键 + 一次性恢复码封装 256-bit 主密钥，AES-256-GCM + AAD）；`BackupRepository` 生成 JSON 负载、预览、事务内原子替换；UI 支持创建、一次性恢复码确认、SAF 保存、文件选择、密码/恢复码预览与确认恢复。
- **恢复语义**：账号恢复为 `Missing`；清除全部会话文件、学习锁与旧提醒；普通/学习前台服务在恢复前停止；运行中的学习历史关闭为 `Paused`；备份排除 Cookie、Keystore、WebView、手势、签到照片路径与确认记录 ID。
- **更新检查**：仅用户点击访问公开 GitHub Releases `latest`；校验 SHA-256（asset digest 或 `SHA256SUMS`）、包名、版本名、更高 versionCode、已安装 APK 签名证书 SHA-256；任一失败删除文件且不打开安装器；Debug 构建禁止安装更新；未配置仓库时明确提示。
- **发布构建**：R8 + 资源压缩开启；`REQUEST_INSTALL_PACKAGES`、受限 `FileProvider`、可选相机硬件声明；Release 签名配置从仓库外 `keystore.properties` 注入。
- **应用品牌**：正式显示名为「课栈」，版本名为 `v1.0.0`。启动图标为深青底的叠放课程卡片，支持 Android 自适应遮罩和主题图标。
- **GitHub 发布**：「关于」提供[公开发布仓库](https://github.com/BeiChen-CN/CoursePilot-Releases)和检查更新入口。默认构建使用同一仓库，在 `gradle.properties` 中配置。
- **生物识别应用锁**：`MeScreen` 可启用；平台 `BiometricPrompt` 仅接受强生物识别，进入/返回前台时锁定界面，不阻止已授权后台服务；设置加载完成前不渲染主界面，避免锁屏前内容闪现。
- **ICS 导出**：`CalendarIcs` 从作业/考试时间生成 RFC 5545 日历，通过 SAF 写出，不申请日历权限；无日期数据时明确提示。
- **Baseline Profile**：新增 `:baselineprofile` 模块与 `BaselineProfileGenerator`，在 API 36 模拟器生成 21,170 行规则并打入 Release APK 的 `assets/dexopt/baseline.prof(.profm)`。

## 验证结果

| 项目 | 命令/证据 | 结果 |
|---|---|---|
| 单元测试 | `:app:testDebugUnitTest`（含 `UpdateVerifierTest` 5 项、`UpdateCheckerTest`） | 通过 |
| 设备测试 | `:app:connectedDebugAndroidTest`，API 36 模拟器 | 38 项通过，0 失败 |
| Lint | `:app:lintDebug` | 通过（0 error） |
| Release 构建 | `:app:assembleRelease` | 通过，已发布签名 APK。SHA-256 `62021483a1f7b0758dba4d43768e4ce7e93d5cbb6d88b0cea26731f384e06139` |
| 版本校验 | `:app:testDebugUnitTest`（仅 `UpdateCheckerTest` 和 `UpdateVerifierTest`） | 通过，覆盖带 `v` 前缀的版本比较和 APK 版本校验 |
| Profile 生成 | `:app:generateReleaseBaselineProfile` | 通过，规则 21,170 行 |
| 备份往返 | `BackupRepositoryTest`：创建→预览→恢复、错误密码不改库、高 Schema 拒绝、会话清除、敏感字段排除 | 通过 |
| UI 冒烟 | API 36 Release/Debug 实机截图：备份创建显示恢复码、恢复页可选文件 | 通过 |
| 应用锁 | 编译与权限检查；模拟器未录入生物识别，实际解锁/取消流程需真机 | 部分验证 |
| ICS 导出 | `CalendarIcsTest`：事件、转义、UTC 时间与结构 | 通过 |
| 敏感日志扫描 | `grep` 匹配 Cookie/password/token/signCode/gesture/session 日志、`println`、`HttpLoggingInterceptor` | 无命中 |

## 后续验证与已知限制

1. [GitHub v1.0.0 发布页](https://github.com/BeiChen-CN/CoursePilot-Releases/releases/tag/v1.0.0)提供签名 APK、SHA-256 和第三方许可清单。
2. 已发布版本使用当前本机签名密钥，后续覆盖升级需使用同一密钥。
3. 在 API 29/31/33 物理参考机复测玻璃降级、TalkBack、200% 字体与后台限制。
4. 7 天持续稳定性与 8 小时待机耗电尚未执行，需按 `docs/PLAN.md` 记录参考设备基线。
5. `DataStore` 设置写入不在 Room 事务内；极端写入失败可能留下“数据已恢复、设置未写入”，数据库本身仍原子。
6. 诊断页仍以运行状态与数据库计数为主，尚未接入可保留 30 天的原始事件日志；UI 明确显示该能力未接入，不伪装为正常。
7. ICS 事件以 UTC 写入、由日历应用按本地时区展示；未做 RFC 5545 的 75 字节折行，主流日历应用仍可解析。
