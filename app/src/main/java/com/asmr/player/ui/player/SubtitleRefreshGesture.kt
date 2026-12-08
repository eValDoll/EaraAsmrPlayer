package com.asmr.player.ui.player

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.abs

internal fun Modifier.subtitleRefreshGesture(onRefresh: () -> Unit): Modifier =
    pointerInput(onRefresh) {
        val threshold = 56.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.singleOrNull() ?: break
                if (change.isConsumed) break

                val drag = change.position - down.position
                val canRefresh = -drag.y >= threshold && -drag.y >= abs(drag.x) * 1.15f
                if (!change.pressed) {
                    if (canRefresh) onRefresh()
                    break
                }
                if (canRefresh) change.consume()
            }
        }
    }
