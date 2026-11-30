package app.coursepilot.android.ui.attendance

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.min

/**
 * A 3×3 lock-pattern surface. The pointer draws a continuous path across the dots and reports
 * the visited dots as digits `1`..`9` (row-major). Dots are never reported twice inside one
 * gesture; each new gesture that starts on a dot replaces the previous path.
 *
 * The committed value is owned by the caller through [pattern] so a reset only needs to clear it.
 */
@Composable
fun GesturePatternView(
    pattern: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onPatternChanged: (String) -> Unit,
) {
    val currentPattern by rememberUpdatedState(pattern)
    val currentOnPatternChanged by rememberUpdatedState(onPatternChanged)
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var cursor by remember { mutableStateOf<Offset?>(null) }
    var dragging by remember { mutableStateOf(false) }

    val activeColor = if (enabled) MiuixTheme.colorScheme.primary
    else MiuixTheme.colorScheme.onSurfaceVariantSummary
    val idleColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
        .copy(alpha = if (enabled) 0.5f else 0.25f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(20.dp))
            .background(MiuixTheme.colorScheme.surfaceVariant)
            .onSizeChanged { canvasSize = it }
            .pointerInput(enabled, canvasSize) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val size = canvasSize
                    if (size.width <= 0 || size.height <= 0) {
                        down.consume()
                        return@awaitEachGesture
                    }

                    fun hitTest(position: Offset): Int? {
                        val centers = patternCenters(size.width.toFloat(), size.height.toFloat())
                        val hitRadius = min(size.width, size.height) / 3f * 0.5f
                        var nearest: Int? = null
                        var nearestDistance = Float.MAX_VALUE
                        centers.forEachIndexed { index, center ->
                            val delta = position - center
                            val distance = kotlin.math.sqrt(delta.x * delta.x + delta.y * delta.y)
                            if (distance <= hitRadius && distance < nearestDistance) {
                                nearest = index + 1
                                nearestDistance = distance
                            }
                        }
                        return nearest
                    }

                    val selected = mutableListOf<Int>()
                    var dragStarted = false
                    hitTest(down.position)?.let { digit ->
                        selected += digit
                        dragStarted = true
                        currentOnPatternChanged(selected.joinToString(""))
                    }
                    down.consume()
                    cursor = down.position
                    dragging = dragStarted
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        cursor = change.position
                        hitTest(change.position)?.let { digit ->
                            if (digit !in selected) {
                                selected += digit
                                dragStarted = true
                                dragging = true
                                currentOnPatternChanged(selected.joinToString(""))
                            }
                        }
                        change.consume()
                    }
                    cursor = null
                    dragging = false
                }
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val minDimension = min(size.width, size.height)
            val centers = patternCenters(size.width, size.height)
            val ringRadius = minDimension * 0.068f
            val dotRadius = minDimension * 0.026f
            val lineWidth = 4.dp.toPx()
            val selectedDigits = currentPattern.mapNotNull { it.digitToIntOrNull() }
                .filter { it in 1..9 }
                .map { it - 1 }

            selectedDigits.zipWithNext().forEach { (from, to) ->
                drawLine(
                    color = activeColor.copy(alpha = 0.85f),
                    start = centers[from],
                    end = centers[to],
                    strokeWidth = lineWidth,
                    cap = StrokeCap.Round,
                )
            }
            if (dragging && cursor != null && selectedDigits.isNotEmpty()) {
                drawLine(
                    color = activeColor.copy(alpha = 0.45f),
                    start = centers[selectedDigits.last()],
                    end = cursor!!,
                    strokeWidth = lineWidth,
                    cap = StrokeCap.Round,
                )
            }
            centers.forEachIndexed { index, center ->
                val selected = index in selectedDigits
                if (selected) {
                    drawCircle(
                        color = activeColor.copy(alpha = 0.18f),
                        radius = ringRadius * 1.7f,
                        center = center,
                    )
                }
                drawCircle(
                    color = if (selected) activeColor else idleColor,
                    radius = ringRadius,
                    center = center,
                    style = Stroke(width = 2.dp.toPx()),
                )
                drawCircle(
                    color = if (selected) activeColor else idleColor,
                    radius = dotRadius,
                    center = center,
                )
            }
        }
    }
}

/** Dot centers in row-major order (`1` = top-left, `9` = bottom-right). */
private fun patternCenters(width: Float, height: Float): List<Offset> {
    val margin = min(width, height) * 0.16f
    val spanX = (width - margin * 2f).coerceAtLeast(1f)
    val spanY = (height - margin * 2f).coerceAtLeast(1f)
    return (0..2).flatMap { row ->
        (0..2).map { column ->
            Offset(
                x = margin + spanX * column / 2f,
                y = margin + spanY * row / 2f,
            )
        }
    }
}
