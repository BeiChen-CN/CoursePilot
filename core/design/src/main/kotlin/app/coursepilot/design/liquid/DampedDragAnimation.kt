package app.coursepilot.design.liquid

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.time.TimeSource

class DampedDragAnimation(
    private val animationScope: CoroutineScope,
    initialValue: Float,
    private val valueRange: ClosedRange<Float>,
    private val visibilityThreshold: Float,
    private val initialScale: Float,
    private val pressedScale: Float,
    private val animationScale: Float = 1f,
    private val onDragStarted: DampedDragAnimation.(position: Offset) -> Unit,
    private val onDragStopped: DampedDragAnimation.() -> Unit,
    private val onDragCancelled: DampedDragAnimation.() -> Unit,
    private val onDrag: DampedDragAnimation.(position: Offset, dragAmount: Offset) -> Unit,
) {
    private val valueSpec = spring<Float>(1f, 1000f, visibilityThreshold)
    private val pressSpec = spring<Float>(1f, 1000f, 0.001f)
    private val scaleXSpec = spring<Float>(0.6f, 250f, 0.001f)
    private val scaleYSpec = spring<Float>(0.7f, 250f, 0.001f)
    private val valueAnimation = Animatable(initialValue, visibilityThreshold)
    private val velocityAnimation = Animatable(0f, 5f)
    private val pressAnimation = Animatable(0f, 0.001f)
    private val scaleXAnimation = Animatable(initialScale, 0.001f)
    private val scaleYAnimation = Animatable(initialScale, 0.001f)
    private val velocityTracker = VelocityTracker()
    private val startMark = TimeSource.Monotonic.markNow()
    private var valueJob: Job? = null
    private var pressJob: Job? = null
    private var releaseJob: Job? = null
    private var requestedValue = initialValue

    val value: Float get() = valueAnimation.value
    val targetValue: Float get() = requestedValue
    val pressProgress: Float get() = pressAnimation.value
    val scaleX: Float get() = scaleXAnimation.value
    val scaleY: Float get() = scaleYAnimation.value
    val velocity: Float get() = velocityAnimation.value

    // Key the detector to its owner: a density/direction/motion change must not
    // leave the previous animation instance installed in the pointer coroutine.
    val modifier: Modifier = Modifier.pointerInput(this) {
        var dragging = false
        try {
            detectHorizontalDragGestures(
                onDragStart = { position ->
                    dragging = true
                    press()
                    onDragStarted(position)
                },
                onDragEnd = {
                    dragging = false
                    onDragStopped()
                    release()
                },
                onDragCancel = {
                    dragging = false
                    onDragCancelled()
                    release()
                },
            ) { change, amount ->
                onDrag(change.position, Offset(amount, 0f))
            }
        } finally {
            if (dragging) {
                onDragCancelled()
                release()
            }
        }
    }

    private fun press() {
        if (animationScale <= 0f) return
        releaseJob?.cancel()
        pressJob?.cancel()
        velocityTracker.resetTracking()
        pressJob = animationScope.launch {
            launch { pressAnimation.animateTo(1f, pressSpec) }
            launch { scaleXAnimation.animateTo(pressedScale, scaleXSpec) }
            launch { scaleYAnimation.animateTo(pressedScale, scaleYSpec) }
        }
    }

    private fun release() {
        if (animationScale <= 0f) return
        releaseJob?.cancel()
        releaseJob = animationScope.launch {
            awaitFrame()
            val threshold = ((valueRange.endInclusive - valueRange.start) * 0.025f)
                .coerceAtLeast(visibilityThreshold)
            snapshotFlow { valueAnimation.value }.first { abs(it - requestedValue) <= threshold }
            pressJob?.cancel()
            launch { pressAnimation.animateTo(0f, pressSpec) }
            launch { scaleXAnimation.animateTo(initialScale, scaleXSpec) }
            launch { scaleYAnimation.animateTo(initialScale, scaleYSpec) }
            launch { velocityAnimation.animateTo(0f, spring(0.5f, 300f, visibilityThreshold * 10f)) }
        }
    }

    fun updateValue(value: Float) {
        requestedValue = value.coerceIn(valueRange)
        valueJob?.cancel()
        valueJob = animationScope.launch(start = CoroutineStart.UNDISPATCHED) {
            valueAnimation.animateTo(requestedValue, if (animationScale <= 0f) snap() else valueSpec) {
                if (animationScale > 0f) updateVelocity()
            }
        }
    }

    fun animateToValue(value: Float) {
        val target = value.coerceIn(valueRange)
        if (target == requestedValue && target == this.value) return
        press()
        updateValue(target)
        release()
    }

    private fun updateVelocity() {
        velocityTracker.addPosition(startMark.elapsedNow().inWholeMilliseconds, Offset(value, 0f))
        val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-6f)
        val targetVelocity = velocityTracker.calculateVelocity().x / span
        animationScope.launch(start = CoroutineStart.UNDISPATCHED) {
            velocityAnimation.snapTo(targetVelocity)
        }
    }
}
