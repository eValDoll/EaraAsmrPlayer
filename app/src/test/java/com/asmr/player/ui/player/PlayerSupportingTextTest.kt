package com.asmr.player.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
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
    fun emptyLyricsShowsNeutralTextAndReloadsInBothLayouts() {
        val surfaceCase = mutableStateOf(surfaceCases.first())
        val expanded = mutableStateOf(false)
        val reloadAvailable = mutableStateOf(true)
        var reloads = 0
        var lyricPageOpens = 0
        compose.setContent {
            PlayerTextTheme(surfaceCase.value) {
                val colors = rememberLyricReadableColors(accentColor = AsmrTheme.colorScheme.primary)
                val onReload: (() -> Unit)? = if (reloadAvailable.value) {
                    { reloads++ }
                } else {
                    null
                }
                Box(modifier = Modifier.fillMaxWidth().height(240.dp)) {
                    if (expanded.value) {
                        NowPlayingLyricsSurface(
                            isLandscape = false,
                            playbackPositionMs = 0L,
                            lyrics = emptyList(),
                            lyricColors = colors,
                            spectrumColor = Color.Magenta,
                            lyricsPageSettings = LyricsPageSettings(),
                            onSeekTo = {},
                            onReloadLyrics = onReload,
                        )
                    } else {
                        NowPlayingLyricsPreview(
                            lyrics = emptyList(),
                            currentPosition = 0L,
                            onOpenLyrics = { lyricPageOpens++ },
                            colors = colors,
                            onReloadLyrics = onReload,
                        )
                    }
                }
            }
        }

        val emptyLabelSize = textStyle("暂无歌词").fontSize
        surfaceCases.forEach { case ->
            listOf(false, true).forEach { useExpandedLayout ->
                listOf(false, true).forEach { canReload ->
                    compose.runOnIdle {
                        surfaceCase.value = case
                        expanded.value = useExpandedLayout
                        reloadAvailable.value = canReload
                    }
                    val style = textStyle("暂无歌词")
                    assertEquals(emptyLabelSize, style.fontSize)
                    assertEquals(case.expectedTextColor, style.color)
                }
            }
        }
        listOf(false, true).forEach { useExpandedLayout ->
            compose.runOnIdle { expanded.value = useExpandedLayout }
            compose.onNodeWithText("重新加载字幕").assertDoesNotExist()
            compose.onNodeWithContentDescription("重新加载字幕").performTouchInput { click() }
        }
        compose.runOnIdle {
            assertEquals(2, reloads)
            assertEquals(0, lyricPageOpens)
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
