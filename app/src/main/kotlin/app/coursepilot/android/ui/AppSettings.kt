package app.coursepilot.android.ui

import androidx.compose.ui.graphics.Color
import app.coursepilot.design.GlassStyle
import top.yukonga.miuix.kmp.theme.ColorSchemeMode

enum class ThemeMode(val label: String) {
    System("跟随系统"),
    Light("亮色"),
    Dark("暗色"),
}

enum class BarStyle(val label: String, val description: String) {
    Floating("悬浮玻璃", "轻盈的浮动导航，默认样式"),
    Standard("标准底栏", "贴合屏幕底部，图标与文字并列可见"),
}

enum class MotionLevel(
    val label: String,
    val description: String,
    val durationMs: Int,
) {
    Rich("丰富", "舒展的页面过渡", 320),
    Balanced("均衡", "适中的过渡速度，默认选项", 200),
    Light("轻量", "缩短过渡时间", 120),
    Off("关闭", "直接切换页面", 0),
}

data class NotificationSettings(
    val attendance: Boolean = true,
    val deadlines: Boolean = true,
    val study: Boolean = true,
    val services: Boolean = true,
    val session: Boolean = true,
    val quietHours: Boolean = false,
    val quietStartHour: Int = 23,
    val quietEndHour: Int = 7,
    val hideLockScreenContent: Boolean = true,
)

data class AutomationSettings(
    val monitorRequested: Boolean = false,
    val wifiOnly: Boolean = true,
    val stopWhenDone: Boolean = true,
    val minimumBattery: Int = 20,
    val startHour: Int = 0,
    val endHour: Int = 0,
    val speed: Float = 1f,
)

fun AutomationSettings.toLearningSettings(): app.coursepilot.model.LearningSettings =
    app.coursepilot.model.LearningSettings(
        speed = speed,
        wifiOnly = wifiOnly,
        minimumBattery = minimumBattery,
        startHour = startHour,
        endHour = endHour,
        stopWhenDone = stopWhenDone,
    )

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.System,
    val accentColor: Color? = null,
    val glassStyle: GlassStyle = GlassStyle.Liquid,
    val motion: MotionLevel = MotionLevel.Balanced,
    val barStyle: BarStyle = BarStyle.Floating,
    val useDynamicColor: Boolean = false,
    val appLockEnabled: Boolean = false,
    val notifications: NotificationSettings = NotificationSettings(),
    val automation: AutomationSettings = AutomationSettings(),
) {
    /**
     * Miuix only honors keyColor in Monet modes; plain Light/Dark/System return
     * the default palette and silently ignore it.
     */
    fun colorSchemeMode(): ColorSchemeMode = when (themeMode) {
        ThemeMode.System -> if (accentColor != null || useDynamicColor) ColorSchemeMode.MonetSystem else ColorSchemeMode.System
        ThemeMode.Light -> if (accentColor != null || useDynamicColor) ColorSchemeMode.MonetLight else ColorSchemeMode.Light
        ThemeMode.Dark -> if (accentColor != null || useDynamicColor) ColorSchemeMode.MonetDark else ColorSchemeMode.Dark
    }
}
