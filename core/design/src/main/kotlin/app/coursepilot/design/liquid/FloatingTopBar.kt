package app.coursepilot.design.liquid

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.blur
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Uses the floating bottom bar's material; stays outside its sampled content layer. */
@Composable
fun FloatingTopBar(
    title: String,
    backdrop: Backdrop,
    isBlurEnabled: Boolean,
    modifier: Modifier = Modifier,
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    liquidEnabled: Boolean = true,
    animationScale: Float = 1f,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val surface = MiuixTheme.colorScheme.surfaceContainer
    val container = if (isBlurEnabled) surface.copy(alpha = 0.4f) else surface
    val highlight = rememberGravityRotatedHighlight(iosIndicatorSpecular, -45f,
        active = liquidEnabled && animationScale > 0f && isBlurEnabled)
    val height = (56 + 10 * (LocalDensity.current.fontScale - 1).coerceAtLeast(0f)).dp
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = height)
            .dropShadow(CircleShape, Shadow(radius = 10.dp, color = Color.Black, alpha = if (dark) 0.2f else 0.1f))
            .then(if (isBlurEnabled) Modifier.drawBackdrop(
                backdrop = backdrop,
                shape = { CircleShape },
                effects = {
                    padding = maxOf(padding, 40.dp.toPx())
                    if (liquidEnabled) vibrancy()
                    blur(4.dp.toPx(), 4.dp.toPx())
                    if (liquidEnabled) lens(24.dp.toPx(), 24.dp.toPx())
                },
                highlight = { highlight.value.copy(alpha = 0.75f) },
                onDrawSurface = { drawRect(container) },
            ) else Modifier.background(container, CircleShape))
            .pointerInput(Unit) { detectTapGestures(onTap = {}) }
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides MiuixTheme.colorScheme.onSurface) {
            Box(Modifier.width(48.dp), contentAlignment = Alignment.Center) { navigationIcon?.invoke() }
            Text(title, modifier = Modifier.weight(1f), style = MiuixTheme.textStyles.title4,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Box(Modifier.widthIn(min = 48.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, content = actions)
            }
        }
    }
}
