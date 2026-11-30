package app.coursepilot.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.coursepilot.design.GlassStyle
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val accentColors = listOf(
    Color(0xFF3482FF) to "蓝色",
    Color(0xFF00A6A6) to "青色",
    Color(0xFF2E9E5B) to "绿色",
    Color(0xFFE8730C) to "橙色",
    Color(0xFF7B5CD6) to "紫色",
    Color(0xFFD6467E) to "玫红",
    Color(0xFFD93A3A) to "红色",
    Color(0xFF8A6A4F) to "棕色",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppearanceScreen(
    modifier: Modifier,
    settings: AppSettings,
    onSettingsChange: (AppSettings) -> Unit,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = ScreenContentPadding(bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { SectionTitle("配色") }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                OverlayDropdownPreference(
                    title = "明暗模式",
                    summary = settings.themeMode.label,
                    showValue = false,
                    items = ThemeMode.entries.map { it.label },
                    selectedIndex = settings.themeMode.ordinal,
                    onSelectedIndexChange = { onSettingsChange(settings.copy(themeMode = ThemeMode.entries[it])) },
                )
                SwitchPreference(
                    title = "跟随系统取色",
                    summary = "Android 12 及以上使用壁纸配色，较低版本使用默认色",
                    checked = settings.useDynamicColor,
                    onCheckedChange = { onSettingsChange(settings.copy(useDynamicColor = it, accentColor = null)) },
                )
                RadioButtonPreference(
                    title = "默认蓝色",
                    selected = settings.accentColor == null && !settings.useDynamicColor,
                    onClick = { onSettingsChange(settings.copy(accentColor = null, useDynamicColor = false)) },
                )
                Column(
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        accentColors.forEach { (color, name) ->
                            val selected = settings.accentColor == color && !settings.useDynamicColor
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(48.dp)
                                    .selectable(
                                        selected = selected,
                                        role = Role.RadioButton,
                                        onClick = { onSettingsChange(settings.copy(accentColor = color, useDynamicColor = false)) },
                                    )
                                    .semantics { contentDescription = "$name，主题强调色" },
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .border(
                                            width = if (selected) 3.dp else 1.dp,
                                            color = if (selected) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            shape = CircleShape,
                                        )
                                        .padding(4.dp)
                                        .background(color, CircleShape),
                                )
                            }
                        }
                    }
                    Text(
                        text = "${if (settings.useDynamicColor) "系统配色" else accentColors.firstOrNull { it.first == settings.accentColor }?.second ?: "默认蓝色"} · 按所选颜色生成整套亮暗配色",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }
        item { SectionTitle("导航与效果") }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                OverlayDropdownPreference(
                    title = "底栏样式",
                    summary = "${settings.barStyle.label} · ${settings.barStyle.description}",
                    showValue = false,
                    items = BarStyle.entries.map { it.label },
                    selectedIndex = settings.barStyle.ordinal,
                    onSelectedIndexChange = { onSettingsChange(settings.copy(barStyle = BarStyle.entries[it])) },
                )
                OverlayDropdownPreference(
                    title = "玻璃效果",
                    summary = "${settings.glassStyle.label} · ${settings.glassStyle.description}",
                    showValue = false,
                    items = GlassStyle.entries.map { it.label },
                    selectedIndex = settings.glassStyle.ordinal,
                    onSelectedIndexChange = { onSettingsChange(settings.copy(glassStyle = GlassStyle.entries[it])) },
                )
                OverlayDropdownPreference(
                    title = "动效",
                    summary = "${settings.motion.label} · ${settings.motion.description}",
                    showValue = false,
                    items = MotionLevel.entries.map { it.label },
                    selectedIndex = settings.motion.ordinal,
                    onSelectedIndexChange = { onSettingsChange(settings.copy(motion = MotionLevel.entries[it])) },
                )
            }
        }
        item {
            Text(
                "改动立即生效。玻璃效果会按 Android 版本与设备能力自动降级。",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
        item { SectionTitle("配色预览") }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("让学习更有条理", style = MiuixTheme.textStyles.title4, color = MiuixTheme.colorScheme.primary)
                    Text("正文与界面会随主题一起变化", style = MiuixTheme.textStyles.body2)
                    Text(
                        "辅助文字预览",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }
    }
}
