package com.asmr.player.ui.player

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import com.asmr.player.ui.theme.AsmrTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs

internal fun Modifier.subtitleRefreshGesture(onRefresh: () -> Unit): Modifier =
    subtitleRefreshGesture(pull = null, wholePage = true, onRefresh = onRefresh)

internal fun Modifier.pullToRefreshSubtitles(
    pull: SubtitleRefreshPullMotion,
    wholePage: Boolean,
    onRefresh: () -> Unit
): Modifier = onGloballyPositioned { pull.pageTop = it.boundsInRoot().top }
    .subtitleRefreshGesture(pull, wholePage, onRefresh)

@Composable
internal fun SubtitlePullRefreshIndicator(
    pull: SubtitleRefreshPullMotion,
    modifier: Modifier = Modifier
) {
    val visible by remember(pull) { derivedStateOf { pull.offsetPx > 0.5f } }
    if (visible) {
        CircularProgressIndicator(
            modifier = modifier.size(22.dp).graphicsLayer {
                translationY = pull.offsetPx
                alpha = (pull.offsetPx / 16.dp.toPx()).coerceIn(0f, 1f)
            },
            color = AsmrTheme.colorScheme.onSurface,
            strokeWidth = 2.dp
        )
    }
}

internal class SubtitleRefreshPullMotion(
    private val scope: CoroutineScope,
    private val isLoading: () -> Boolean
) {
    val contentModifier = Modifier.graphicsLayer { translationY = offsetPx }
    var pageTop = 0f
    private var lyricsBottom = Float.NEGATIVE_INFINITY
    val playerAreaModifier = Modifier.onGloballyPositioned { lyricsBottom = it.boundsInRoot().bottom }

    var offsetPx by mutableFloatStateOf(0f)
        private set
    private var returnJob: Job? = null

    fun canStart(startY: Float) = pageTop + startY < lyricsBottom

    fun follow(distancePx: Float, thresholdPx: Float) {
        returnJob?.cancel()
        returnJob = null
        val excess = (distancePx - thresholdPx).coerceAtLeast(0f)
        val extraTravel = thresholdPx * 0.5f
        offsetPx = 0.65f * (distancePx.coerceIn(0f, thresholdPx) + extraTravel * excess / (extraTravel + excess))
    }

    fun release(refresh: Boolean, thresholdPx: Float) {
        returnJob = scope.launch {
            if (refresh) {
                settleAt(thresholdPx * 0.65f)
                snapshotFlow(isLoading).first { !it }
            }
            settleAt(0f)
        }
    }

    private suspend fun settleAt(targetPx: Float) {
        animate(
            initialValue = offsetPx,
            targetValue = targetPx,
            animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
        ) { value, _ -> offsetPx = value }
    }
}

private fun Modifier.subtitleRefreshGesture(
    pull: SubtitleRefreshPullMotion?,
    wholePage: Boolean,
    onRefresh: () -> Unit
): Modifier = pointerInput(pull, wholePage, onRefresh) {
    val threshold = 56.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (!wholePage && pull?.canStart(down.position.y) != true) return@awaitEachGesture
        var pulling = false
        var refresh = false
        try {
            while (true) {
                val change = awaitPointerEvent().changes.singleOrNull() ?: break
                if (change.isConsumed) break

                val drag = change.position - down.position
                val distance = if (pull != null) drag.y else -drag.y
                val isVertical = distance >= abs(drag.x) * 1.15f
                val canRefresh = isVertical && distance >= threshold
                if (!change.pressed) {
                    refresh = canRefresh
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
            if (pulling) pull?.release(refresh, threshold)
        }
    }
}
