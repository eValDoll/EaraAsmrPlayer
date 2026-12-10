package com.asmr.player.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.asmr.player.data.settings.LyricsPageSettings
import com.asmr.player.data.settings.PlayerBackgroundMode
import com.asmr.player.ui.createEaraComposeRule
import com.asmr.player.ui.theme.AsmrPlayerTheme
import com.asmr.player.ui.theme.AsmrTheme
import com.asmr.player.ui.theme.LocalAsmrColorScheme
import com.asmr.player.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = com.asmr.player.LocalizedTestApplication::class, sdk = [28], qualifiers = "w500dp-h900dp-mdpi")
class PlayerSupportingTextTest {
    @get:Rule
    val compose = createEaraComposeRule()

    @Test
    fun emptyLyricsLabelAndIconShareOneReloadActionInBothLayouts() {
        val surfaceCase = mutableStateOf(surfaceCases.first())
        val expanded = mutableStateOf(false)
        var reloads = 0
        var lyricsPageOpens = 0
        compose.setContent {
            PlayerTextTheme(surfaceCase.value) {
                val colors = rememberLyricReadableColors(accentColor = AsmrTheme.colorScheme.primary)
                Box(modifier = Modifier.fillMaxWidth().height(240.dp).testTag("lyrics-area")) {
                    if (expanded.value) {
                        NowPlayingLyricsSurface(
                            isLandscape = false,
                            playbackPositionMs = 0L,
                            lyrics = emptyList(),
                            lyricColors = colors,
                            spectrumColor = Color.Magenta,
                            lyricsPageSettings = LyricsPageSettings(),
                            onSeekTo = {},
                            onReloadLyrics = { reloads++ },
                        )
                    } else {
                        NowPlayingLyricsPreview(
                            lyrics = emptyList(),
                            currentPosition = 0L,
                            onOpenLyrics = { lyricsPageOpens++ },
                            colors = colors,
                            onReloadLyrics = { reloads++ },
                        )
                    }
                }
            }
        }

        listOf(false, true).forEach { useExpandedLayout ->
            compose.runOnIdle { expanded.value = useExpandedLayout }
            val button = compose.onNodeWithText("暂无歌词").assertHasClickAction()
            assertEquals("重新加载字幕", button.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
            compose.onNodeWithTag("lyrics-area").performTouchInput { swipeDown() }
            compose.onNodeWithTag("lyrics-area").performTouchInput { swipeUp() }
            button.performTouchInput { click(Offset(width * 0.15f, centerY)) }
            button.performTouchInput { click(Offset(width * 0.75f, centerY)) }
        }
        compose.runOnIdle {
            assertEquals(4, reloads)
            assertEquals(0, lyricsPageOpens)
        }

        val emptyLabelSize = textStyle("暂无歌词").fontSize
        surfaceCases.forEach { case ->
            listOf(false, true).forEach { useExpandedLayout ->
                compose.runOnIdle {
                    surfaceCase.value = case
                    expanded.value = useExpandedLayout
                }
                val style = textStyle("暂无歌词")
                assertEquals(emptyLabelSize, style.fontSize)
                assertEquals(case.expectedTextColor, style.color)
                compose.onNodeWithContentDescription("重新加载字幕").assertDoesNotExist()
            }
        }
    }

    @Test
    fun reloadFeedbackStaysVisibleForFastAndSlowResults() {
        val loading = mutableStateOf(false)
        var reloads = 0
        compose.setContent {
            PlayerTextTheme(surfaceCases.first()) {
                val feedback = rememberLyricsReloadFeedback("track", loading.value)
                NowPlayingEmptyLyrics(
                    onRefresh = {
                        if (feedback.start()) reloads++
                    },
                    isLoading = loading.value,
                    isReloading = feedback.active
                )
            }
        }

        compose.mainClock.autoAdvance = false
        try {
            val button = compose.onNodeWithText("暂无歌词")
            val progress = compose.onNode(
                SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo),
                useUnmergedTree = true
            )
            val restingBounds = button.getUnclippedBoundsInRoot()
            button.performClick()
            compose.mainClock.advanceTimeBy(320)
            button.assertIsNotEnabled()
            progress.assertExists()
            assertEquals(restingBounds, button.getUnclippedBoundsInRoot())
            button.performTouchInput { click() }
            compose.mainClock.advanceTimeBy(240)
            button.assertIsEnabled()

            button.performClick()
            compose.runOnIdle { loading.value = true }
            compose.mainClock.advanceTimeBy(600)
            button.assertIsNotEnabled()
            assertEquals(restingBounds, button.getUnclippedBoundsInRoot())
            compose.runOnIdle { loading.value = false }
            compose.mainClock.advanceTimeBy(192)
            button.assertIsEnabled()
            progress.assertDoesNotExist()
            compose.runOnIdle { assertEquals(2, reloads) }
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test
    fun progressTimes_followActualSurfaceModeInsteadOfGlobalThemeOrAccent() {
        val surfaceCase = mutableStateOf(surfaceCases.first())
        compose.setContent {
            PlayerTextTheme(surfaceCase.value) {
                PlayerProgress(
                    positionMs = 5_000L,
                    durationMs = 20_000L,
                    sliceUiState = SliceUiState(),
                    onSeekTo = {},
                    onScrubbingChanged = {},
                    onSelectSlice = {},
                    onLongPressSlice = {},
                    onUpdateSliceRange = { _, _, _ -> },
                    activeColor = Color.Magenta,
                    inactiveColor = Color.Green,
                )
            }
        }

        surfaceCases.forEach { case ->
            compose.runOnIdle { surfaceCase.value = case }
            assertTextColor("00:05", case.expectedTextColor)
            assertTextColor("00:20", case.expectedTextColor)
        }
    }

    private fun assertTextColor(text: String, expected: Color) {
        assertEquals("$text 应使用不透明中性色", expected, textStyle(text).color)
    }

    private fun textStyle(text: String): TextStyle {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single().layoutInput.style
    }

    @Composable
    private fun PlayerTextTheme(case: SurfaceCase, content: @Composable () -> Unit) {
        AsmrPlayerTheme(mode = case.globalMode) {
            val base = AsmrTheme.colorScheme.copy(
                primary = case.primary,
                onPrimary = case.onPrimary,
                textSecondary = Color.Magenta,
                textTertiary = Color.Green,
            )
            val surface = playerSurfaceColors(base, case.backgroundMode, coverEnabled = false)
            CompositionLocalProvider(LocalAsmrColorScheme provides surface, content = content)
        }
    }

    private data class SurfaceCase(
        val globalMode: ThemeMode,
        val backgroundMode: PlayerBackgroundMode,
        val primary: Color,
        val onPrimary: Color,
        val expectedTextColor: Color,
    )

    private val surfaceCases = listOf(
        SurfaceCase(ThemeMode.Light, PlayerBackgroundMode.Solid, Color.Magenta, Color.White, Color.Black),
        SurfaceCase(ThemeMode.Dark, PlayerBackgroundMode.Solid, Color.Blue, Color.White, Color.White),
        SurfaceCase(ThemeMode.Light, PlayerBackgroundMode.Flowing, Color.Red, Color.Black, Color.White),
        SurfaceCase(ThemeMode.Dark, PlayerBackgroundMode.Theme, Color(0xFF29B6F6), Color.Black, Color.Black),
    )
}
