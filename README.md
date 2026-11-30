# 课栈（CoursePilot）

课栈是面向个人侧载的非官方 Android 课程工具，可查看学习通课程、整理学习任务、人工确认签到和设置截止提醒。支持 Android 10 及以上。

## 下载

[GitHub Releases](https://github.com/BeiChen-CN/CoursePilot-Releases/releases) 提供签名 APK、`SHA256SUMS` 和第三方许可清单。安装后可在「我的 → 关于」打开本仓库或检查更新。

## 从源码构建

使用 JDK 21、Android SDK 37 和仓库自带的 Gradle Wrapper。在 Windows 上请将项目放在 ASCII 路径下。

```sh
bash ./gradlew :app:assembleDebug
```

Windows 使用 `.\gradlew.bat :app:assembleDebug`。调试 APK 输出到 `app/build/outputs/apk/debug/app-debug.apk`，应用 ID 为 `app.coursepilot.android.debug`。

## 许可

源码公开可查阅，项目自身暂未采用开源许可证。第三方组件依各自许可证使用，详见 [第三方组件与许可清单](docs/THIRD_PARTY_NOTICES.md)。
