package com.asmr.player.ui.asmrone

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.asmr.player.ui.createEaraComposeRule
import com.asmr.player.ui.theme.AsmrPlayerTheme
import com.asmr.player.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w320dp-h640dp")
class CloudGroupActionsTest {
    @get:Rule val compose = createEaraComposeRule()

    private var history by mutableStateOf(false)
    private var playlist by mutableStateOf<String?>(null)
    private var busy by mutableStateOf(false)
    private val actions = mutableListOf<String>()
    private var progress by mutableStateOf("all")

    private fun showActions(mode: ThemeMode, fontScale: Float = 1f) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AsmrPlayerTheme(mode = mode) {
                    Column {
                        CloudGroupActions(
                            historySelected = history,
                            playlistTitle = playlist,
                            busy = busy,
                            syncBlocked = false,
                            onOpenHistory = {
                                history = true
                                progress = "all"
                            },
                            onShowPlaylists = {
                                history = false
                                playlist = null
                            },
                            onSubscribe = { actions += "收藏" },
                            onCreate = { actions += "新建" },
                            onSync = { actions += "同步" },
                        )
                        if (history) CloudHistoryFilter(progress) { progress = it }
                    }
                }
            }
        }
    }

    @Test
    fun bothTabsAndSyncStayInPlaceWhileSelectionChanges() {
        showActions(ThemeMode.Light)
        val playlists = compose.onNodeWithText("播放列表")
        val listening = compose.onNodeWithText("收听记录")
        val tab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        playlists.assert(tab).assertIsSelected().assertHasClickAction()
        listening.assert(tab).assertIsNotSelected().assertHasClickAction()
        val anchors = listOf(
            playlists,
            listening,
            compose.onNodeWithText("播放列表", useUnmergedTree = true),
            compose.onNodeWithText("收听记录", useUnmergedTree = true),
            compose.onNodeWithContentDescription("同步"),
        )
        val bounds = anchors.map { it.getUnclippedBoundsInRoot() }
        assertTrue(bounds[0].right <= bounds[1].left)
        compose.mainClock.autoAdvance = false
        fun checkTransition() {
            repeat(12) {
                compose.mainClock.advanceTimeByFrame()
                assertEquals(bounds, anchors.map { it.getUnclippedBoundsInRoot() })
            }
        }

        listening.performClick()
        checkTransition()
        listening.assertIsSelected()
        playlists.assertIsNotSelected()
        compose.onNodeWithContentDescription("返回播放列表").assertDoesNotExist()
        compose.onNodeWithContentDescription("新建云端播放列表").assertDoesNotExist()
        compose.onNodeWithContentDescription("收藏播放列表").assertDoesNotExist()
        playlists.performClick()
        checkTransition()
        playlists.assertIsSelected()
        listening.assertIsNotSelected()
        compose.onNodeWithText("收听状态").assertDoesNotExist()
        compose.onNodeWithContentDescription("新建云端播放列表").assertIsEnabled()
    }

    @Test
    fun historyFilterReflectsSelectionAndRetappingHistoryPreservesIt() {
        showActions(ThemeMode.Dark)
        val historyTab = compose.onNodeWithText("收听记录")
        val filter = compose.onNodeWithText("收听状态")
        historyTab.performClick()
        val anchor = filter.assertHasClickAction().getUnclippedBoundsInRoot()
        assertEquals(16.dp, anchor.left)
        filter.performClick()
        filter.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "已展开"))
        compose.onNode(hasText("全部") and isSelected()).assertExists()
        compose.onNodeWithText("在听").assertIsNotSelected().performClick()
        assertEquals("listening", progress)
        filter.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "已折叠"))
        historyTab.performClick()
        compose.onNodeWithText("在听").assertExists()
        filter.performClick()
        compose.onNode(hasText("在听") and isSelected()).assertExists()
        compose.onNodeWithText("全部").performClick()
        assertEquals("all", progress)
        assertEquals(anchor, filter.getUnclippedBoundsInRoot())
    }

    @Test
    fun largeHistoryLabelWrapsWithoutClippingOrMovingOnEntry() {
        showActions(ThemeMode.Light, fontScale = 1.8f)
        val button = compose.onNodeWithText("收听记录")
        val label = compose.onNodeWithText("收听记录", useUnmergedTree = true)
        val layouts = mutableListOf<TextLayoutResult>()
        label.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(2, layouts.single().lineCount)
        assertFalse(layouts.single().hasVisualOverflow)
        val initial = button.getUnclippedBoundsInRoot()
        val text = label.getUnclippedBoundsInRoot()
        assertTrue(text.top > initial.top && text.bottom < initial.bottom)
        button.performClick()
        assertEquals(initial, button.assertIsSelected().getUnclippedBoundsInRoot())
        assertEquals(text, label.getUnclippedBoundsInRoot())
    }

    @Test
    fun busyStateDisablesCloudWritesButKeepsNavigationAvailable() {
        showActions(ThemeMode.Dark)
        val subscribe = compose.onNodeWithContentDescription("收藏播放列表")
        val create = compose.onNodeWithContentDescription("新建云端播放列表")
        val sync = compose.onNodeWithContentDescription("同步")
        val historyButton = compose.onNodeWithText("收听记录")
        val initial = historyButton.getUnclippedBoundsInRoot()
        val subscribeBounds = subscribe.getUnclippedBoundsInRoot()
        val createBounds = create.getUnclippedBoundsInRoot()
        val syncBounds = sync.getUnclippedBoundsInRoot()
        assertEquals(48.dp, subscribeBounds.right - subscribeBounds.left)
        assertEquals(48.dp, createBounds.right - createBounds.left)
        compose.runOnIdle { busy = true }
        assertEquals(subscribeBounds, subscribe.assertIsNotEnabled().getUnclippedBoundsInRoot())
        assertEquals(createBounds, create.assertIsNotEnabled().getUnclippedBoundsInRoot())
        assertEquals(syncBounds, sync.assertIsNotEnabled().getUnclippedBoundsInRoot())
        assertEquals(initial, historyButton.assertIsEnabled().getUnclippedBoundsInRoot())
        historyButton.performClick()
        compose.onNodeWithText("播放列表").assertIsEnabled().performClick()
        compose.runOnIdle { busy = false }
        subscribe.assertIsEnabled().performClick()
        create.assertIsEnabled().performClick()
        sync.assertIsEnabled().performClick()
        assertEquals(listOf("收藏", "新建", "同步"), actions)
    }

    @Test
    fun playlistCanGoBackBeforeTitleLoadsAndLongTitlesLeaveRoomForSync() {
        playlist = ""
        showActions(ThemeMode.SoftDark)
        val back = compose.onNodeWithContentDescription("返回播放列表")
        val start = back.assertIsEnabled().getUnclippedBoundsInRoot().left
        compose.onNodeWithText("播放列表").assertDoesNotExist()
        compose.onNodeWithText("收听记录").assertDoesNotExist()
        val syncBounds = compose.onNodeWithContentDescription("同步").getUnclippedBoundsInRoot()
        compose.runOnIdle { playlist = "很长的播放列表标题".repeat(5) }
        val bounds = back.getUnclippedBoundsInRoot()
        assertEquals(start, bounds.left)
        assertTrue(bounds.right <= syncBounds.left)
        back.performClick()
        compose.onNodeWithText("收听记录").assertIsNotSelected()
    }
}
