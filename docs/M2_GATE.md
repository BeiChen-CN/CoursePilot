# M2 工程与依赖闸门结论

- 日期：2026-10-22
- 结论：**通过**（Debug/Release 均可构建、安装、运行；依赖组合已锁定）

## 环境

| 项 | 值 |
|---|---|
| JDK | 21.0.12 |
| Gradle | 9.7.1（本地缓存；9.6.0 下载超时，见 ADR-029） |
| AGP | 9.4.1 |
| compileSdk / targetSdk / minSdk | 37 / 37 / 29 |
| Android SDK | platforms 37.0、37.2；build-tools 36.0.0 |
| 验证设备 | 模拟器 `medium_phone`，API 36，x86_64 |

## 锁定的组合

| 依赖 | 版本 | 说明 |
|---|---|---|
| Kotlin | 2.4.21 | 需要 `android.builtInKotlin=false` + `android.newDsl=false`（AGP 9 内置 Kotlin 2.2.10 读不了 Miuix 的 2.4 metadata） |
| KSP | 2.3.12 | Room 与 Hilt 生成通过 |
| Compose Multiplatform | 1.12.2 | ABI 与运行时未发现冲突 |
| Miuix | 0.9.4 | `miuix-ui`、`miuix-icons`、`miuix-preference`、`miuix-blur`、`miuix-nav` |
| Hilt | 2.60.1 | KSP 路径 |
| Room | 2.8.5 | Schema 导出到 `core/database/schemas` |
| Gradle | 9.7.1 | 见 ADR-029 |

## 构建结果

| 产物 | 大小 | 验证 |
|---|---:|---|
| `app/build/outputs/apk/debug/app-debug.apk` | 33.9 MB | 安装启动正常 |
| `app/build/outputs/apk/release/app-release.apk` | 2.15 MB | R8 + 资源压缩 + release 签名，安装启动正常 |
| 签名 | `CN=CoursePilot Dev`，SHA-256 `1f4d38b6…a2ac8d` | `apksigner verify` 通过 |

- Release 使用本机开发密钥（`%USERPROFILE%\.coursepilot\dev-release.jks`），`keystore.properties` 不入库；正式密钥 M9 替换。
- 依赖校验：`gradle/verification-metadata.xml` 已生成，正常构建在启用校验下通过。
- Detekt：1.23.8，`config/detekt/detekt.yml`；`MagicNumber` 关闭、`FunctionNaming` 忽略 `@Composable`。
- CI：`.github/workflows/ci.yml`（assembleDebug、testDebugUnitTest、lintDebug）。

## 模块清单（15）

`app`、`core:design`、`core:model`、`core:database`、`core:network`、`core:security`、`core:notification`、`core:testing`、`data:chaoxing`、`service:runner`、`feature:home`、`feature:course`、`feature:attendance`、`feature:task`、`feature:message`、`feature:settings`、`feature:diagnostic`。

其中 `app`、`core:design`、`core:model`、`core:database` 有实现；其余为可构建的空骨架，按 M3/M4/M5 填充。

## 闸门中发现并修复的问题

| 问题 | 处理 |
|---|---|
| AGP 拒绝非 ASCII 路径 | 将工程放在仅含 ASCII 字符的路径（ADR-030） |
| AGP 9 内置 Kotlin 2.2.10 与 Miuix 2.4 metadata 冲突 | 关闭内置 Kotlin 与 new DSL，保留 Kotlin 2.4.21（ADR-031，R-31） |
| `miuix-blur` manifest 要求 minSdk 33 | `tools:overrideLibrary` + 运行时 gate（ADR-033，R-32） |
| 玻璃栏放在采样根内导致 RenderThread SIGSEGV | 采样根与覆盖层分离（ADR-032） |
| 依赖校验缺失 KSP detached 依赖 | 用 `:app:assembleDebug` 重新生成元数据 |

## 已知限制（M4 处理）

1. `FloatingNavigationBar` 内置 36dp 底部留白，胶囊距屏幕底约 48dp；用户已确认接受（ADR-034）。玻璃背景已用 `matchParentSize().padding(bottom = 36.dp)` 对齐胶囊，不再出现额外模糊矩形。
2. 首页大标题为静态，`MiuixScrollBehavior` 在 0.9.4 中无法解析（编译 Unresolved reference），折叠行为推迟到 M4。
3. 当前骨架只验证 4 项仅图标底栏；三档显示模式、折叠屏断点、暗色、200% 字体在 M4 实现并验收。
4. 空模块尚无源码，Detekt 仅在 `app` 启用，M4 推广到全部模块。

## M2 期间的 UI 对齐修正（2026-10-22）

| 问题 | 修正 |
|---|---|
| 玻璃区域包含 36dp 空白 | 改为 `matchParentSize().padding(bottom = 36.dp)` |
| 胶囊过挤 | 组件加 4dp 垂直 padding，胶囊 48 → 56dp |
| 透明度偏高 | `surfaceContainer` alpha 0.45，blur 28dp |
| FAB 压住胶囊 | `bottom` 104 → 144dp |
| FAB 图标黑色 | 显式 `tint = primary` |
| 首页无大标题 | `TopAppBar(largeTitle)` |

## 退出条件核对

| 条件 | 结果 |
|---|---|
| Debug/Release 可安装 | 通过（API 36 模拟器） |
| Miuix、miuix-blur、miuix-nav、Hilt、KSP、Room 构建通过 | 通过 |
| 依赖校验与锁文件 | 通过（verification metadata） |
| Lint / Detekt | 通过（lintVital Release、detekt app） |
