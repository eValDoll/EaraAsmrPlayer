package com.asmr.player.ui.player

import android.app.Application
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.asmr.player.ui.createEaraComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [28])
class SubtitleRefreshGestureTest {
    @get:Rule val compose = createEaraComposeRule()

    @Test
    fun upwardSwipeOutsideScrollableLyricsRefreshesOnce() {
        var refreshes = 0
        compose.setContent {
            Box(Modifier.size(180.dp).testTag("subtitle-area").subtitleRefreshGesture { refreshes++ })
        }

        val area = compose.onNodeWithTag("subtitle-area")
        area.performTouchInput { swipeDown() }
        area.performTouchInput { swipeUp() }

        compose.runOnIdle { assertEquals(1, refreshes) }
    }

    @Test
    fun emptyLyricsFollowsDownwardPullAndRefreshesOnceOnRelease() {
        var refreshes = 0
        val loading = mutableStateOf(false)
        compose.setContent {
            EmptyLyricsRefreshArea(
                isLoading = loading.value,
                onRefresh = { refreshes++ },
                modifier = Modifier.size(180.dp).testTag("subtitle-area")
            ) { motion ->
                Box(motion.size(24.dp).testTag("empty-lyrics"))
            }
        }

        val area = compose.onNodeWithTag("subtitle-area")
        val emptyState = compose.onNodeWithTag("empty-lyrics")
        val restingTop = emptyState.getUnclippedBoundsInRoot().top
        area.performTouchInput { swipeUp() }
        area.performTouchInput { swipeDown(startY = height * 0.2f, endY = height * 0.3f) }
        compose.runOnIdle { assertEquals(0, refreshes) }
        assertEquals(restingTop, emptyState.getUnclippedBoundsInRoot().top)

        area.performTouchInput {
            down(Offset(centerX, height * 0.15f))
            moveBy(Offset(0f, height * 0.45f))
        }
        assertTrue(emptyState.getUnclippedBoundsInRoot().top > restingTop)
        compose.runOnIdle { assertEquals(0, refreshes) }
        area.performTouchInput { up() }
        compose.runOnIdle { assertEquals(1, refreshes) }
        assertEquals(restingTop, emptyState.getUnclippedBoundsInRoot().top)

        compose.runOnIdle { loading.value = true }
        area.performTouchInput { swipeDown() }
        compose.runOnIdle { assertEquals(1, refreshes) }
    }

    @Test
    fun scrollingLyricsDoesNotRefresh() {
        var refreshes = 0
        compose.setContent {
            Box(Modifier.subtitleRefreshGesture { refreshes++ }) {
                Box(
                    Modifier
                        .size(180.dp)
                        .testTag("lyrics-list")
                        .scrollable(rememberScrollableState { it }, Orientation.Vertical)
                )
            }
        }

        compose.onNodeWithTag("lyrics-list").performTouchInput { swipeUp() }

        compose.runOnIdle { assertEquals(0, refreshes) }
    }
}
