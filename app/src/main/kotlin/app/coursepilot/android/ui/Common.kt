package app.coursepilot.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.TabRow
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

// Scroll content clears the overlay initially while the viewport still extends behind it.
val LocalScreenTopInset = compositionLocalOf { 0.dp }

@Composable
fun ScreenContentPadding(bottom: Dp): PaddingValues = PaddingValues(
    start = 16.dp,
    end = 16.dp,
    top = LocalScreenTopInset.current + 8.dp,
    bottom = bottom,
)

@Composable
fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.footnote1,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
fun ScreenTabs(
    labels: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val minWidth = (maxWidth / labels.size.coerceAtLeast(1)).coerceAtMost((104 * fontScale).dp)
        TabRow(
            tabs = labels,
            selectedTabIndex = selectedIndex,
            onTabSelected = onSelected,
            modifier = Modifier.fillMaxWidth(),
            height = (48 * fontScale).dp,
            minWidth = minWidth,
            maxWidth = (160 * fontScale).dp,
        )
    }
}

@Composable
fun InfoCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            content()
        }
    }
}

@Composable
fun KeyValueRow(label: String, value: String) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        if (maxWidth < 300.dp || fontScale > 1.3f) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(label, style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                Text(value, style = MiuixTheme.textStyles.body1)
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, modifier = Modifier.weight(0.4f), style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                Text(value, modifier = Modifier.weight(0.6f), style = MiuixTheme.textStyles.body1)
            }
        }
    }
}

private val timeFormatter = java.text.SimpleDateFormat("M月d日 HH:mm", java.util.Locale.CHINA)

fun formatTime(timestamp: Long): String = timeFormatter.format(java.util.Date(timestamp))

fun cacheLabel(cachedAt: Long, stale: Boolean): String =
    "缓存于 ${formatTime(cachedAt)}" + if (stale) " · 可能已过期" else ""
