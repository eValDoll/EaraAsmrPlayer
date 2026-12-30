package com.asmr.player.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.asmr.player.ui.createEaraComposeRule
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w400dp-h800dp-port")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BottomSheetMotionTest {
    @get:Rule val compose = createEaraComposeRule()

    @Test
    fun onlyUnusedUpwardVelocityIsConsumed() = runBlocking {
        val upward = Velocity(450f, -8000f)
        val downward = Velocity(450f, 8000f)
        with(SheetListScrollConnection) {
            assertEquals(Velocity.Zero, onPreFling(upward))
            assertEquals(Velocity(0f, -8000f), onPostFling(Velocity(0f, -500f), upward))
            assertEquals(Velocity.Zero, onPostFling(Velocity.Zero, downward))
        }
    }

    @Test
    fun queueStaysAttachedAfterFastFlingAtEnd() = checkSheet { onDismiss, content ->
        PlayerModalSheet(onDismissRequest = onDismiss) { _, dismiss -> content(dismiss) }
    }

    @Test
    fun playlistStaysAttachedAfterFastFlingAtEnd() = checkSheet { onDismiss, content ->
        RoundedTopSheet(onDismissRequest = onDismiss, content = content)
    }

    private fun checkSheet(
        sheet: @Composable (onDismiss: () -> Unit, content: @Composable (dismiss: () -> Unit) -> Unit) -> Unit
    ) {
        var dismissed = false
        lateinit var close: () -> Unit
        compose.setContent {
            sheet({ dismissed = true }) { dismiss ->
                close = dismiss
                LazyColumn(
                    modifier = Modifier.fillMaxSize().testTag("list"),
                    state = rememberLazyListState(initialFirstVisibleItemIndex = 49),
                    flingBehavior = rememberCalmScrollableFlingBehavior()
                ) {
                    items(50) { Box(Modifier.height(56.dp)) }
                }
            }
        }
        val list = compose.onNodeWithTag("list")
        val resting = list.getUnclippedBoundsInRoot()
        compose.mainClock.autoAdvance = false
        list.performTouchInput { swipeUp(durationMillis = 80) }
        repeat(24) {
            compose.mainClock.advanceTimeByFrame()
            assertEquals(resting, list.getUnclippedBoundsInRoot())
        }
        compose.runOnIdle { close() }
        compose.mainClock.advanceTimeBy(64)
        assertFalse(dismissed)
        assertTrue(list.getUnclippedBoundsInRoot().top > resting.top)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertTrue(dismissed)
    }
}
