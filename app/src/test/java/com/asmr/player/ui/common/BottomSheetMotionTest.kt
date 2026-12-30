package com.asmr.player.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.asmr.player.data.settings.EqualizerSettings
import com.asmr.player.ui.createEaraComposeRule
import com.asmr.player.ui.theme.AsmrPlayerTheme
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
    fun equalizerUsesPlayerBackdropUntilDismissed() {
        val backdrop = PlayerSheetBackdrop()
        val open = mutableStateOf(true)
        lateinit var close: () -> Unit
        compose.setContent {
            AsmrPlayerTheme {
                CompositionLocalProvider(LocalPlayerSheetBackdrop provides backdrop) {
                    Box(Modifier.fillMaxSize().playerSheetBackdrop(backdrop).testTag("page")) {
                        if (open.value) {
                            PlayerModalSheet(onDismissRequest = { open.value = false }) { _, dismiss ->
                                close = dismiss
                                EqualizerPanel(
                                    settings = EqualizerSettings(),
                                    customPresets = emptyList(),
                                    onSettingsChanged = {},
                                    onSavePreset = {},
                                    onDeletePreset = {},
                                    modifier = Modifier.fillMaxSize().testTag("equalizer")
                                        .verticalScroll(rememberScrollState())
                                )
                            }
                        }
                    }
                }
            }
        }
        compose.onNodeWithTag("equalizer").assertIsDisplayed()
        val height = compose.onNodeWithTag("page").fetchSemanticsNode().size.height.toFloat()
        compose.runOnIdle {
            assertEquals(1f, checkNotNull(backdrop.progress)(height), 0.01f)
            close()
        }
        compose.runOnIdle { assertEquals(null, backdrop.progress) }
    }

    @Test
    fun emptyAndLongListsShareHeightAndReleaseBackdropOnDismiss() {
        val backdrop = PlayerSheetBackdrop()
        val empty = mutableStateOf(true)
        val open = mutableStateOf(true)
        lateinit var close: () -> Unit
        compose.setContent {
            CompositionLocalProvider(LocalPlayerSheetBackdrop provides backdrop) {
                Box(Modifier.fillMaxSize().playerSheetBackdrop(backdrop).testTag("page")) {
                    if (open.value) {
                        PlayerListSheet(onDismissRequest = { open.value = false }) { dismiss ->
                            close = dismiss
                            Box(Modifier.fillMaxSize().testTag("panel")) {
                                if (!empty.value) {
                                    LazyColumn { items(50) { Box(Modifier.height(56.dp)) } }
                                }
                            }
                        }
                    }
                }
            }
        }
        val panel = compose.onNodeWithTag("panel")
        val resting = panel.getUnclippedBoundsInRoot()
        val windowHeight = compose.onNodeWithTag("page").fetchSemanticsNode().size.height.toFloat()
        compose.runOnIdle {
            assertEquals(1f, checkNotNull(backdrop.progress)(windowHeight), 0.01f)
            empty.value = false
        }
        assertEquals(resting, panel.getUnclippedBoundsInRoot())
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { close() }
        compose.mainClock.advanceTimeBy(64)
        compose.runOnIdle {
            val progress = checkNotNull(backdrop.progress)(windowHeight)
            assertTrue(progress > 0f && progress < 1f)
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(null, backdrop.progress) }
    }

    @Test
    fun playerListStaysAttachedAfterFastFlingAtEnd() {
        var dismissed = false
        lateinit var close: () -> Unit
        compose.setContent {
            PlayerListSheet(onDismissRequest = { dismissed = true }) { dismiss ->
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
