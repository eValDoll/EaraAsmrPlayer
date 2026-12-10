package com.asmr.player.ui.player

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

internal fun Modifier.subtitleRefreshGesture(onRefresh: () -> Unit): Modifier =
    subtitleRefreshGesture(pull = null, onRefresh = onRefresh)

@Composable
internal fun EmptyLyricsRefreshArea(
    isLoading: Boolean,
    onRefresh: (() -> Unit)?,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable (Modifier) -> Unit
) {
    val scope = rememberCoroutineScope()
    val pull = remember(scope) { SubtitleRefreshPullMotion(scope) }
    Box(
        modifier = if (onRefresh != null && !isLoading) {
            modifier.subtitleRefreshGesture(pull, onRefresh)
        } else {
            modifier
        },
        contentAlignment = contentAlignment
    ) {
        content(Modifier.graphicsLayer { translationY = pull.offsetPx })
    }
}

private class SubtitleRefreshPullMotion(private val scope: CoroutineScope) {
    var offsetPx by mutableFloatStateOf(0f)
        private set
    private var returnJob: Job? = null

    fun follow(distancePx: Float, thresholdPx: Float) {
        returnJob?.cancel()
        returnJob = null
        val excess = (distancePx - thresholdPx).coerceAtLeast(0f)
        val extraTravel = thresholdPx * 0.5f
        offsetPx = 0.65f * (distancePx.coerceIn(0f, thresholdPx) + extraTravel * excess / (extraTravel + excess))
    }

    fun release() {
        returnJob = scope.launch {
            animate(
                initialValue = offsetPx,
                targetValue = 0f,
                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
            ) { value, _ -> offsetPx = value }
        }
    }
}

private fun Modifier.subtitleRefreshGesture(
    pull: SubtitleRefreshPullMotion?,
    onRefresh: () -> Unit
): Modifier = pointerInput(pull, onRefresh) {
    val threshold = 56.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var pulling = false
        try {
            while (true) {
                val change = awaitPointerEvent().changes.singleOrNull() ?: break
                if (change.isConsumed) break

                val drag = change.position - down.position
                val distance = if (pull != null) drag.y else -drag.y
                val isVertical = distance >= abs(drag.x) * 1.15f
                val canRefresh = isVertical && distance >= threshold
                if (!change.pressed) {
                    if (canRefresh) onRefresh()
                    break
                }
                if (pull != null) {
                    pulling = pulling || (isVertical && distance >= viewConfiguration.touchSlop)
                    if (pulling) {
                        pull.follow(distance, threshold)
                        change.consume()
                    }
                } else if (canRefresh) {
                    change.consume()
                }
            }
        } finally {
            if (pulling) pull?.release()
        }
    }
}
