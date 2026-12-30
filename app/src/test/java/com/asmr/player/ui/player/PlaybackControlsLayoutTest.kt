package com.asmr.player.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.IconButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.asmr.player.i18n.AppLanguage
import com.asmr.player.ui.createEaraComposeRule
import com.asmr.player.ui.common.FloatingLyricsControl
import com.asmr.player.ui.common.ThemedDropdownMenuPositionProvider
import com.asmr.player.ui.theme.AsmrPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w800dp-h600dp-land")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlaybackControlsLayoutTest {
    @get:Rule val composeRule = createEaraComposeRule()

    @Test
    fun resizingLandscapeKeepsAllActionsVisibleAndStacksWhenNeeded() {
        val width = mutableStateOf(640.dp)
        composeRule.setContent {
            AsmrPlayerTheme {
                Box(Modifier.width(width.value).testTag("pane")) {
                    PlaybackControlsLayout(
                        landscapeControls = true,
                        compactLayout = false,
                        actionButtonCount = 5,
                        actionButtonSize = 48.dp,
                        coreButtonSize = 52.dp,
                        playButtonSize = 76.dp,
                        modifier = Modifier.heightIn(min = 80.dp),
                        actions = { buttonSize ->
                            repeat(5) { index ->
                                IconButton(onClick = {}, modifier = Modifier.size(buttonSize).testTag("action$index")) {}
                            }
                        },
                        core = {
                            repeat(5) { index ->
                                IconButton(onClick = {}, modifier = Modifier.size(if (index == 2) 76.dp else 52.dp).testTag("core$index")) {}
                            }
                        },
                    )
                }
            }
        }
        // 覆盖大平板、1024dp 全屏右栏、2/3 分屏右栏及最小可用宽度，并返回大窗口。
        for (availableWidth in listOf(640.dp, 596.dp, 506.dp, 480.dp, 311.dp, 284.dp, 640.dp)) {
            composeRule.runOnIdle { width.value = availableWidth }
            val pane = composeRule.onNodeWithTag("pane").assertWidthIsEqualTo(availableWidth).fetchSemanticsNode().boundsInRoot
            for (index in 0..4) {
                val button = composeRule.onNodeWithTag("core$index")
                button.assertIsDisplayed().assertWidthIsEqualTo(if (index == 2) 76.dp else 52.dp)
                val bounds = button.fetchSemanticsNode().boundsInRoot
                assertTrue(bounds.left >= pane.left && bounds.right <= pane.right + 1f)
            }
            val actionSize = with(composeRule.density) {
                minOf(48.dp, (availableWidth.roundToPx() / 5).toDp())
            }
            for (index in 0..4) {
                composeRule.onNodeWithTag("action$index").assertIsDisplayed().assertWidthIsEqualTo(actionSize)
            }
            val actions = composeRule.onNodeWithTag("action0").fetchSemanticsNode().boundsInRoot
            val play = composeRule.onNodeWithTag("core2").fetchSemanticsNode().boundsInRoot
            if (availableWidth < 596.dp) assertTrue("width=$availableWidth actions=$actions play=$play", actions.bottom < play.top)
            else assertTrue("width=$availableWidth pane=$pane actions=$actions play=$play", kotlin.math.abs(actions.center.y - play.center.y) <= 1f)
        }
    }

    @Test
    fun fiveActionsFitInNarrowPortraitPane() {
        composeRule.setContent {
            AsmrPlayerTheme {
                Box(Modifier.width(232.dp).testTag("pane")) {
                    PlaybackControlsLayout(
                        landscapeControls = false,
                        compactLayout = false,
                        actionButtonCount = 5,
                        actionButtonSize = 48.dp,
                        coreButtonSize = 48.dp,
                        playButtonSize = 72.dp,
                        actions = { buttonSize ->
                            repeat(5) { index ->
                                IconButton(onClick = {}, modifier = Modifier.size(buttonSize).testTag("action$index")) {}
                            }
                        },
                        core = {}
                    )
                }
            }
        }

        val pane = composeRule.onNodeWithTag("pane").getUnclippedBoundsInRoot()
        val rounding = with(composeRule.density) { 1.toDp() }
        repeat(5) { index ->
            val bounds = composeRule.onNodeWithTag("action$index").assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue(
                "action=$index bounds=$bounds pane=$pane",
                bounds.left >= pane.left - rounding && bounds.right <= pane.right + rounding
            )
            assertTrue(bounds.right - bounds.left >= 44.dp)
        }
    }

    @Test
    fun moreMenuTogglesSlicePlaybackAndFloatingLyricsWithTimerOutside() {
        val selectedActions = mutableListOf<String>()
        val floatingLyrics = mutableStateOf(false)
        val sliceMode = mutableStateOf(false)
        val labels = listOf("音效", "切片播放", "标签", "替换歌词", "悬浮字幕")
        composeRule.setContent {
            AsmrPlayerTheme {
                Row {
                    PlaybackActionButtons(
                        isFavorite = false,
                        onToggleFavorite = {},
                        onShowPlaylistPicker = {},
                        onShowQueue = {},
                        onShowSleepTimer = { selectedActions += "定时" },
                        actionButtonSize = 48.dp,
                        actionIconSize = 24.dp,
                        contentColor = Color.White,
                        moreActions = { buttonSize, iconSize, iconColor ->
                            PlayerMoreActions(
                                buttonSize = buttonSize,
                                iconSize = iconSize,
                                iconColor = iconColor,
                                onReplaceLyrics = { selectedActions += "替换歌词" },
                                onShowEqualizer = { selectedActions += "音效" },
                                onToggleSliceMode = {
                                    sliceMode.value = !sliceMode.value
                                    selectedActions += "切片播放"
                                },
                                sliceModeEnabled = sliceMode.value,
                                onManageTags = { selectedActions += "标签" },
                                floatingLyricsControl = FloatingLyricsControl(floatingLyrics.value) { enabled ->
                                    floatingLyrics.value = enabled
                                    selectedActions += "悬浮字幕"
                                }
                            )
                        }
                    )
                }
            }
        }

        val actions = listOf("收藏", "添加到播放列表", "当前播放队列", "定时", "更多操作")
        val bounds = actions.map {
            composeRule.onNodeWithContentDescription(it).assertIsDisplayed().getUnclippedBoundsInRoot()
        }
        assertTrue(bounds.zipWithNext().all { (left, right) -> left.right <= right.left })
        composeRule.onNodeWithContentDescription("专辑详情").assertDoesNotExist()
        labels.forEach { selected ->
            composeRule.onNodeWithContentDescription("更多操作").performClick()
            labels.forEach { composeRule.onNodeWithText(it).assertIsDisplayed() }
            composeRule.onNodeWithText("定时").assertDoesNotExist()
            composeRule.onNodeWithText(selected).performClick()
            composeRule.onNodeWithText(selected).assertDoesNotExist()
        }
        composeRule.runOnIdle { assertEquals(labels, selectedActions) }
        composeRule.onNodeWithContentDescription("更多操作").performClick()
        composeRule.onNodeWithText("切片播放").assertIsOn().performClick()
        composeRule.onNodeWithContentDescription("更多操作").performClick()
        composeRule.onNodeWithText("切片播放").assertIsOff()
        composeRule.onNodeWithText("悬浮字幕").assertIsOn().performClick()
        composeRule.onNodeWithContentDescription("更多操作").performClick()
        composeRule.onNodeWithText("悬浮字幕").assertIsOff().performClick()
        composeRule.onNodeWithContentDescription("定时").assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals("定时", selectedActions.last()) }
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-port")
    fun englishMoreMenuShowsFullLabelsOnOneLine() {
        RuntimeEnvironment.setQualifiers("+en-rUS")
        AppLanguage.refresh()
        try {
            composeRule.setContent {
                AsmrPlayerTheme {
                    Box(Modifier.width(320.dp), contentAlignment = Alignment.TopEnd) {
                        PlayerMoreActions(
                            onReplaceLyrics = {},
                        onShowEqualizer = {},
                            onToggleSliceMode = {},
                            sliceModeEnabled = true,
                            onManageTags = {},
                            floatingLyricsControl = FloatingLyricsControl(checked = true) {},
                        )
                    }
                }
            }

            composeRule.onNodeWithContentDescription("More actions").performClick()
            for (label in listOf("Sound effects", "Slice play", "Tag", "Replace lyrics", "Floating subtitles")) {
                val layouts = mutableListOf<TextLayoutResult>()
                composeRule.onNodeWithText(label, useUnmergedTree = true)
                    .assertIsDisplayed()
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                val layout = layouts.single()
                assertEquals(label, 1, layout.lineCount)
                assertTrue(label, !layout.isLineEllipsized(0))
            }
        } finally {
            RuntimeEnvironment.setQualifiers("+zh-rCN")
            AppLanguage.refresh()
        }
    }

    @Test
    fun moreMenuAlignsToTrailingEdgeAndPrefersSpaceAbove() {
        val position = ThemedDropdownMenuPositionProvider(
            gap = 6,
            margin = 12,
            horizontalAlignment = Alignment.End,
            preferAbove = true
        )
        val window = IntSize(360, 640)
        val menu = IntSize(144, 128)
        assertEquals(
            IntOffset(196, 246),
            position.calculatePosition(IntRect(292, 380, 340, 428), window, LayoutDirection.Ltr, menu)
        )
        assertEquals(
            IntOffset(196, 84),
            position.calculatePosition(IntRect(292, 30, 340, 78), window, LayoutDirection.Ltr, menu)
        )
        assertEquals(
            IntOffset(20, 246),
            position.calculatePosition(IntRect(20, 380, 68, 428), window, LayoutDirection.Rtl, menu)
        )
    }
}
