package com.asmr.player.ui.player

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.asmr.player.data.settings.NowPlayingHomeLayoutMode
import com.asmr.player.ui.createEaraComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [28], qualifiers = "w500dp-h900dp-mdpi")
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
    fun lyricsPagePullShowsIndicatorAndRefreshesOnceOnRelease() {
        var refreshes = 0
        val loading = mutableStateOf(false)
        compose.setContent {
            val scope = rememberCoroutineScope()
            val motion = remember { SubtitleRefreshPullMotion(scope) { loading.value } }
            val gesture = if (loading.value) Modifier else {
                Modifier.pullToRefreshSubtitles(motion, wholePage = true) {
                    refreshes++
                    loading.value = true
                }
            }
            Box(Modifier.size(180.dp).testTag("subtitle-area").then(gesture)) {
                Box(motion.contentModifier.size(24.dp).testTag("empty-lyrics"))
                SubtitlePullRefreshIndicator(motion, Modifier.testTag("pull-indicator"))
            }
        }

        val area = compose.onNodeWithTag("subtitle-area")
        val emptyState = compose.onNodeWithTag("empty-lyrics")
        val indicator = compose.onNodeWithTag("pull-indicator")
        val restingTop = emptyState.getUnclippedBoundsInRoot().top
        area.performTouchInput { swipeUp() }
        area.performTouchInput { swipeDown(startY = height * 0.2f, endY = height * 0.3f) }
        compose.runOnIdle { assertEquals(0, refreshes) }
        assertEquals(restingTop, emptyState.getUnclippedBoundsInRoot().top)
        indicator.assertDoesNotExist()

        area.performTouchInput {
            down(Offset(centerX, height * 0.15f))
            moveBy(Offset(0f, height * 0.45f))
        }
        assertTrue(emptyState.getUnclippedBoundsInRoot().top > restingTop)
        indicator.assertExists()
        compose.runOnIdle { assertEquals(0, refreshes) }
        area.performTouchInput { up() }
        compose.runOnIdle { assertEquals(1, refreshes) }
        indicator.assertExists()
        area.performTouchInput { swipeDown() }
        compose.runOnIdle { assertEquals(1, refreshes) }
        compose.runOnIdle { loading.value = false }
        compose.waitForIdle()
        assertEquals(restingTop, emptyState.getUnclippedBoundsInRoot().top)
        indicator.assertDoesNotExist()
    }

    @Test
    fun playerPullStartsOnCoverOrLyricsAndLeavesPlaybackControlsAlone() {
        var refreshes = 0
        var coverTaps = 0
        val layout = mutableStateOf(NowPlayingHomeLayoutMode.Expanded)
        compose.setContent {
            val scope = rememberCoroutineScope()
            val motion = remember { SubtitleRefreshPullMotion(scope) { false } }
            Column(Modifier.pullToRefreshSubtitles(motion, wholePage = false) { refreshes++ }) {
                Column(motion.playerAreaModifier) {
                    Box(
                        Modifier.size(180.dp).testTag("cover").nowPlayingHomeLayoutSwipeGesture(
                            enabled = true,
                            currentMode = layout.value,
                            pullDownRefreshEnabled = true,
                            onModeChange = { layout.value = it }
                        ).clickable { coverTaps++ }
                    )
                    Box(Modifier.size(180.dp).testTag("lyrics"))
                }
                Box(Modifier.size(180.dp).testTag("playback-controls"))
            }
        }

        compose.onNodeWithTag("playback-controls").performTouchInput { swipeDown() }
        compose.runOnIdle { assertEquals(0, refreshes) }
        compose.onNodeWithTag("lyrics").performTouchInput { swipeDown() }
        compose.onNodeWithTag("cover").performTouchInput { swipeDown() }
        compose.runOnIdle {
            assertEquals(2, refreshes)
            assertEquals(NowPlayingHomeLayoutMode.Expanded, layout.value)
        }
        compose.onNodeWithTag("cover").performTouchInput { swipeUp() }
        compose.runOnIdle {
            assertEquals(2, refreshes)
            assertEquals(NowPlayingHomeLayoutMode.Classic, layout.value)
            assertEquals(0, coverTaps)
        }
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
