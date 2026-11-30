# 第三方组件与许可清单

本文件随 Release 包发布，作为 `docs/M9_REPORT.md` 的许可附件。实际依赖版本以 `gradle/libs.versions.toml` 与 Gradle 解析结果为准。

| 组件 | 用途 | 许可证 |
|---|---|---|
| Kotlin / kotlinx.coroutines / kotlinx.serialization | 语言与协程、JSON | Apache-2.0 |
| Compose Multiplatform UI | 声明式 UI | Apache-2.0 |
| Miuix（`compose-miuix-ui/miuix`） | UI 组件、图标、设置、模糊 | Apache-2.0 |
| AndroidX（Core、Activity、Lifecycle、Room、DataStore、WorkManager、Glance、CameraX、Profile Installer、Test） | 平台与测试基础 | Apache-2.0 |
| Android 平台 BiometricPrompt | 生物识别应用锁（系统 API，无额外库） | Android SDK 平台条款 |
| Hilt / Dagger | 依赖注入 | Apache-2.0 |
| OkHttp | HTTP 客户端 | Apache-2.0 |
| jsoup | HTML 解析 | MIT |
| BouncyCastle（`bcprov-jdk18on`） | 从备份密码派生密钥 | MIT |
| ZXing Android Embedded | 二维码扫描 | Apache-2.0 |
| JUnit / AndroidX Test / UiAutomator / Macrobenchmark | 测试与基准 | EPL-1.0 / Apache-2.0 |
| Gradle / Android Gradle Plugin | 构建 | Apache-2.0 |

## 说明

- 本项目源码公开可查阅，暂未采用开源许可证。上述清单覆盖运行时与测试直接依赖。
- 协议实现仅参考下列项目的公开端点与字段，未复制代码：`cxOrz/chaoxing-signin`（MIT）、`ocsjs/ocsjs`（MIT）、`qcxs/chaoxing`（MIT）；`Chaoxing-Auto-Cource`、`chaoxing-sign-app`、`KernelSU` 等 GPL/无许可证项目仅作交互或布局参考。
- 发布前必须用实际依赖报告核对本表；若新增依赖，同步更新本文件与 About 页。
