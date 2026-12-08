package com.asmr.player.ui.player

import com.asmr.player.i18n.appString

import android.os.SystemClock
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.asmr.player.R
import com.asmr.player.ui.common.AudioOutputRouteIcon
import com.asmr.player.ui.common.AppVolumeHearingWarningDialog
import com.asmr.player.ui.common.AppVolumeSlider
import com.asmr.player.ui.common.AppVolumeWarningSessionState
import com.asmr.player.ui.common.FloatingLyricsControl
import com.asmr.player.ui.common.ThemedDropdownMenuPositionProvider
import com.asmr.player.playback.AppVolume
import com.asmr.player.playback.PlaybackSnapshot
import com.asmr.player.playback.PlayMode
import com.asmr.player.ui.common.rememberProtectedAppVolumeChangeState
import com.asmr.player.service.AudioOutputRouteKind
import com.asmr.player.ui.theme.AsmrTheme
import com.asmr.player.ui.theme.AsmrColorScheme
import com.asmr.player.ui.theme.LocalAsmrColorScheme
import com.asmr.player.util.SubtitleEntry
import com.asmr.player.util.SubtitleIndexFinder
import kotlin.math.roundToInt

import kotlinx.coroutines.delay

@Composable
internal fun PlaybackControls(
    playback: PlaybackSnapshot,
    isFavorite: Boolean,
    viewModel: PlayerViewModel,
    onShowPlaylistPicker: () -> Unit,
    onShowQueue: () -> Unit,
    onOpenAlbumDetail: (() -> Unit)?,
    onShowEqualizer: () -> Unit,
    onShowSleepTimer: () -> Unit,
    onManageTags: () -> Unit,
    floatingLyricsControl: FloatingLyricsControl,
    menuAccentColor: Color,
    sliceUiState: SliceUiState,
    modifier: Modifier = Modifier,
    bottomPadding: Dp = 0.dp,
    actionRowModifier: Modifier = Modifier,
    coreControlsModifier: Modifier = Modifier,
    landscapeControls: Boolean = false,
    contentColor: Color = AsmrTheme.colorScheme.onSurface,
    compactLayout: Boolean = false
) {
    val actionButtonSize = if (compactLayout) 40.dp else 48.dp
    val actionIconSize = if (compactLayout) 22.dp else 24.dp
    val coreButtonSize = when {
        landscapeControls && compactLayout -> 40.dp
        landscapeControls -> 52.dp
        compactLayout -> 40.dp
        else -> 48.dp
    }
    val modeIconSize = when {
        landscapeControls && compactLayout -> 28.dp
        landscapeControls -> 30.dp
        compactLayout -> 24.dp
        else -> 28.dp
    }
    val skipIconSize = when {
        landscapeControls && compactLayout -> 36.dp
        landscapeControls -> 38.dp
        compactLayout -> 30.dp
        else -> 36.dp
    }
    val playButtonSize = when {
        landscapeControls && compactLayout -> 68.dp
        landscapeControls -> 76.dp
        compactLayout -> 60.dp
        else -> 72.dp
    }
    val playIconSize = when {
        landscapeControls && compactLayout -> 60.dp
        landscapeControls -> 68.dp
        compactLayout -> 52.dp
        else -> 64.dp
    }
    val currentMediaId = playback.currentMediaItem?.mediaId
    var optimisticIsPlaying by remember { mutableStateOf<Boolean?>(null) }
    var stableMediaId by remember { mutableStateOf<String?>(currentMediaId) }
    val isPlayingEffective = optimisticIsPlaying ?: playback.playWhenReady

    LaunchedEffect(currentMediaId) {
        if (currentMediaId != null && currentMediaId != stableMediaId) {
            stableMediaId = currentMediaId
            optimisticIsPlaying = null
        } else if (stableMediaId == null && currentMediaId != null) {
            stableMediaId = currentMediaId
        }
    }

    LaunchedEffect(optimisticIsPlaying) {
        if (optimisticIsPlaying != null) {
            delay(1_500)
            optimisticIsPlaying = null
        }
    }

    PlaybackControlsLayout(
        modifier = modifier.padding(bottom = bottomPadding),
        landscapeControls = landscapeControls,
        compactLayout = compactLayout,
        actionButtonCount = (if (landscapeControls) 4 else 5) + if (onOpenAlbumDetail != null) 1 else 0,
        actionButtonSize = actionButtonSize,
        coreButtonSize = coreButtonSize,
        playButtonSize = playButtonSize,
        actionRowModifier = actionRowModifier,
        coreControlsModifier = coreControlsModifier,
        actions = { fittedActionButtonSize ->
            PlaybackActionButtons(
                isFavorite = isFavorite,
                viewModel = viewModel,
                onShowPlaylistPicker = onShowPlaylistPicker,
                onShowQueue = onShowQueue,
                onOpenAlbumDetail = onOpenAlbumDetail,
                onShowEqualizer = onShowEqualizer,
                onShowSleepTimer = onShowSleepTimer,
                onManageTags = onManageTags,
                floatingLyricsControl = floatingLyricsControl,
                menuAccentColor = menuAccentColor,
                sliceUiState = sliceUiState,
                actionButtonSize = fittedActionButtonSize,
                actionIconSize = actionIconSize,
                landscapeControls = landscapeControls,
                contentColor = contentColor,
            )
        },
        core = {
            PlaybackCoreButtons(
                playback = playback,
                viewModel = viewModel,
                isPlaying = isPlayingEffective,
                onTogglePlay = {
                    val shouldPlay = nextPlaybackRequest(
                        optimisticIsPlaying = optimisticIsPlaying,
                        playWhenReady = playback.playWhenReady,
                    )
                    optimisticIsPlaying = shouldPlay
                    if (shouldPlay) viewModel.play() else viewModel.pause()
                },
                coreButtonSize = coreButtonSize,
                modeIconSize = modeIconSize,
                skipIconSize = skipIconSize,
                playButtonSize = playButtonSize,
                playIconSize = playIconSize,
                contentColor = contentColor,
            )
        },
    )
}

@Composable
internal fun PlaybackControlsLayout(
    landscapeControls: Boolean,
    compactLayout: Boolean,
    actionButtonCount: Int,
    actionButtonSize: Dp,
    coreButtonSize: Dp,
    playButtonSize: Dp,
    modifier: Modifier = Modifier,
    actionRowModifier: Modifier = Modifier,
    coreControlsModifier: Modifier = Modifier,
    actions: @Composable RowScope.(Dp) -> Unit,
    core: @Composable RowScope.() -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val availableWidth = maxWidth
        val actionSpacing = if (compactLayout) 2.dp else 4.dp
        val coreSpacing = if (compactLayout) 2.dp else 10.dp
        val density = LocalDensity.current
        val coreWidthPx = with(density) { coreButtonSize.roundToPx() * 4 + playButtonSize.roundToPx() }
        val preferredActionWidthPx = with(density) { actionButtonSize.roundToPx() * actionButtonCount }
        val actionWidthPx = preferredActionWidthPx + with(density) { actionSpacing.roundToPx() * (actionButtonCount - 1) }
        val preferredEndPaddingPx = with(density) { if (landscapeControls && !compactLayout) 16.dp.roundToPx() else 0 }
        val endPaddingPx = minOf(preferredEndPaddingPx, (constraints.maxWidth - coreWidthPx).coerceAtLeast(0))
        val endPadding = with(density) { endPaddingPx.toDp() }
        val coreSpacingPx = with(density) { coreSpacing.roundToPx() }
        val inline = landscapeControls &&
            constraints.maxWidth >= actionWidthPx + coreWidthPx + coreSpacingPx * 4 + preferredEndPaddingPx
        // 按整数像素分配间距，避免四个小数 dp 间距分别取整后挤窄末尾按钮。
        val availableSpacing = with(density) {
            ((constraints.maxWidth - endPaddingPx - coreWidthPx).coerceAtLeast(0) / 4).toDp()
        }
        if (inline) {
            val spacing = if (compactLayout) {
                val maximumSpacing = with(density) {
                    ((constraints.maxWidth - actionWidthPx - coreWidthPx - endPaddingPx).coerceAtLeast(0) / 4).toDp()
                }
                minOf(
                    phoneLandscapeCoreButtonSpacing(
                        availableWidth, actionButtonSize, actionSpacing, actionButtonCount, coreButtonSize, playButtonSize
                    ),
                    maximumSpacing,
                )
            } else coreSpacing
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = playButtonSize),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = actionRowModifier,
                    horizontalArrangement = Arrangement.spacedBy(actionSpacing),
                    verticalAlignment = Alignment.CenterVertically,
                ) { actions(actionButtonSize) }
                Spacer(Modifier.weight(1f))
                Row(
                    modifier = coreControlsModifier.padding(end = endPadding),
                    horizontalArrangement = Arrangement.spacedBy(spacing),
                    verticalAlignment = Alignment.CenterVertically,
                    content = core,
                )
            }
        } else {
            val preferredActionPadding = if (landscapeControls) 0.dp else if (compactLayout) 8.dp else 16.dp
            val actionPaddingPx = minOf(
                with(density) { preferredActionPadding.roundToPx() },
                (constraints.maxWidth - preferredActionWidthPx).coerceAtLeast(0) / 2
            )
            val actionPadding = with(density) { actionPaddingPx.toDp() }
            val fittedActionButtonSize = minOf(
                actionButtonSize,
                with(density) { ((constraints.maxWidth - actionPaddingPx * 2) / actionButtonCount).toDp() }
            )
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(
                    if (compactLayout || landscapeControls) 8.dp else 20.dp
                ),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .padding(horizontal = actionPadding)
                        .then(actionRowModifier),
                    horizontalArrangement = Arrangement.SpaceAround,
                    verticalAlignment = Alignment.CenterVertically
                ) { actions(fittedActionButtonSize) }
                Row(
                    modifier = Modifier.fillMaxWidth().then(coreControlsModifier).padding(end = endPadding),
                    horizontalArrangement = if (landscapeControls) {
                        Arrangement.spacedBy(minOf(coreSpacing, availableSpacing), Alignment.End)
                    } else {
                        Arrangement.SpaceBetween
                    },
                    verticalAlignment = Alignment.CenterVertically,
                    content = core,
                )
            }
        }
    }
}

internal fun phoneLandscapeCoreButtonSpacing(
    availableWidth: Dp,
    actionButtonSize: Dp,
    actionSpacing: Dp,
    actionButtonCount: Int,
    coreButtonSize: Dp,
    playButtonSize: Dp
): Dp {
    if (!availableWidth.value.isFinite()) return 2.dp

    val actionButtonsWidth = actionButtonSize.value * actionButtonCount + actionSpacing.value * (actionButtonCount - 1)
    val coreButtonsWidth = coreButtonSize.value * 4f + playButtonSize.value
    val freeWidth = availableWidth.value - actionButtonsWidth - coreButtonsWidth
    return (freeWidth / 4f).coerceIn(2f, 18f).dp
}

@Composable
private fun PlaybackActionButtons(
    isFavorite: Boolean,
    viewModel: PlayerViewModel,
    onShowPlaylistPicker: () -> Unit,
    onShowQueue: () -> Unit,
    onOpenAlbumDetail: (() -> Unit)?,
    onShowEqualizer: () -> Unit,
    onShowSleepTimer: () -> Unit,
    onManageTags: () -> Unit,
    floatingLyricsControl: FloatingLyricsControl,
    menuAccentColor: Color,
    sliceUiState: SliceUiState,
    actionButtonSize: Dp,
    actionIconSize: Dp,
    landscapeControls: Boolean,
    contentColor: Color
) {
    IconButton(
        onClick = { viewModel.toggleFavorite() },
        modifier = Modifier.size(actionButtonSize),
        colors = IconButtonDefaults.iconButtonColors(contentColor = contentColor)
    ) {
        Icon(
            imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder,
            contentDescription = if (isFavorite) appString(R.string.ui_cancel_favorites) else appString(R.string.ui_favorites_d07cee),
            tint = if (isFavorite) Color.Red else contentColor.copy(alpha = 0.8f),
            modifier = Modifier.size(actionIconSize)
        )
    }

    if (onOpenAlbumDetail != null) {
        IconButton(
            onClick = onOpenAlbumDetail,
            modifier = Modifier.size(actionButtonSize),
            colors = IconButtonDefaults.iconButtonColors(contentColor = contentColor)
        ) {
            Icon(
                Icons.Outlined.LibraryMusic,
                contentDescription = appString(R.string.ui_album_details),
                tint = contentColor.copy(alpha = 0.8f),
                modifier = Modifier.size(actionIconSize)
            )
        }
    }

    IconButton(
        onClick = onShowPlaylistPicker,
        modifier = Modifier.size(actionButtonSize),
        colors = IconButtonDefaults.iconButtonColors(contentColor = contentColor)
    ) {
        Icon(
            Icons.AutoMirrored.Outlined.PlaylistAdd,
            contentDescription = appString(R.string.ui_add_to_playlist),
            tint = contentColor.copy(alpha = 0.8f),
            modifier = Modifier.size(actionIconSize)
        )
    }

    IconButton(
        onClick = onShowQueue,
        modifier = Modifier.size(actionButtonSize),
        colors = IconButtonDefaults.iconButtonColors(contentColor = contentColor)
    ) {
        Icon(
            imageVector = Icons.Rounded.FormatListNumbered,
            contentDescription = appString(R.string.ui_play_queue),
            tint = contentColor.copy(alpha = 0.8f),
            modifier = Modifier.size(actionIconSize)
        )
    }

    if (!landscapeControls) {
        val sliceEnabled = sliceUiState.sliceModeEnabled
        val tint by animateColorAsState(
            targetValue = contentColor.copy(alpha = if (sliceEnabled) 1f else 0.55f),
            animationSpec = tween(240, easing = FastOutSlowInEasing),
            label = "sliceModeTint"
        )
        IconButton(
            onClick = { viewModel.toggleSliceMode() },
            modifier = Modifier
                .size(actionButtonSize)
                .semantics {
                    selected = sliceEnabled
                    stateDescription = if (sliceEnabled) appString(R.string.ui_enabled) else appString(R.string.ui_disabled)
                },
            colors = IconButtonDefaults.iconButtonColors(contentColor = contentColor)
        ) {
            Box(
                modifier = Modifier.size(actionIconSize + 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_segment),
                    contentDescription = appString(R.string.ui_slice_play),
                    tint = tint,
                    modifier = Modifier.size(actionIconSize)
                )
                if (sliceEnabled) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .size(width = 12.dp, height = 2.dp)
                            .background(contentColor, RoundedCornerShape(1.dp))
                    )
                }
            }
        }
    }

    PlayerMoreActions(
        onShowEqualizer = onShowEqualizer,
        onShowSleepTimer = onShowSleepTimer,
        onManageTags = onManageTags,
        floatingLyricsControl = floatingLyricsControl,
        buttonSize = actionButtonSize,
        iconSize = actionIconSize,
        iconColor = contentColor,
        accentColor = menuAccentColor
    )
}

@Composable
internal fun PlayerMoreActions(
    onShowEqualizer: () -> Unit,
    onShowSleepTimer: () -> Unit,
    onManageTags: () -> Unit,
    floatingLyricsControl: FloatingLyricsControl,
    buttonSize: Dp = 48.dp,
    iconSize: Dp = 24.dp,
    iconColor: Color = AsmrTheme.colorScheme.onSurface,
    accentColor: Color = AsmrTheme.colorScheme.primaryStrong
) {
    val colors = AsmrTheme.colorScheme
    val density = LocalDensity.current
    val menuPosition = remember(density) {
        with(density) {
            ThemedDropdownMenuPositionProvider(
                gap = 6.dp.roundToPx(),
                margin = 12.dp.roundToPx(),
                horizontalAlignment = Alignment.End,
                preferAbove = true
            )
        }
    }
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = !expanded }, modifier = Modifier.size(buttonSize)) {
            Icon(
                Icons.Rounded.MoreHoriz,
                contentDescription = appString(R.string.ui_more_actions),
                tint = iconColor.copy(alpha = if (expanded) 1f else 0.8f),
                modifier = Modifier.size(iconSize)
            )
        }
        if (expanded) {
            Popup(
                popupPositionProvider = menuPosition,
                onDismissRequest = { expanded = false },
                properties = PopupProperties(focusable = true)
            ) {
                val panelColor = lerp(colors.surface, accentColor, if (colors.isDark) 0.24f else 0.12f)
                val itemIconColor = lerp(colors.onSurface, accentColor, 0.36f)
                Surface(
                    modifier = Modifier.width(144.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = panelColor.copy(alpha = 0.96f),
                    contentColor = colors.onSurface,
                    shadowElevation = 6.dp,
                    border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.16f))
                ) {
                    Column(
                        modifier = Modifier.padding(5.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        PlayerMoreAction(Icons.Rounded.Tune, appString(R.string.ui_player_sound_effects), itemIconColor) {
                            expanded = false
                            onShowEqualizer()
                        }
                        PlayerMoreAction(Icons.Rounded.Timer, appString(R.string.ui_player_sleep_timer), itemIconColor) {
                            expanded = false
                            onShowSleepTimer()
                        }
                        PlayerMoreAction(Icons.AutoMirrored.Rounded.Label, appString(R.string.ui_label), itemIconColor) {
                            expanded = false
                            onManageTags()
                        }
                        PlayerMoreAction(
                            icon = Icons.Rounded.Subtitles,
                            label = appString(R.string.ui_player_floating_lyrics),
                            iconColor = itemIconColor,
                            checked = floatingLyricsControl.checked
                        ) {
                            expanded = false
                            floatingLyricsControl.onCheckedChange(!floatingLyricsControl.checked)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerMoreAction(
    icon: ImageVector,
    label: String,
    iconColor: Color,
    checked: Boolean? = null,
    onClick: () -> Unit
) {
    val interaction = if (checked == null) {
        Modifier.clickable(role = Role.Button, onClick = onClick)
    } else {
        Modifier.toggleable(value = checked, role = Role.Checkbox, onValueChange = { onClick() })
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 38.dp)
            .clip(RoundedCornerShape(9.dp))
            .then(interaction)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = iconColor, modifier = Modifier.size(18.dp))
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        if (checked == true) {
            Icon(Icons.Rounded.Check, contentDescription = null, tint = iconColor, modifier = Modifier.size(16.dp))
        } else if (checked == false) {
            Spacer(Modifier.size(16.dp))
        }
    }
}

internal fun nextPlaybackRequest(
    optimisticIsPlaying: Boolean?,
    playWhenReady: Boolean
): Boolean = !(optimisticIsPlaying ?: playWhenReady)

@Composable
private fun PlaybackCoreButtons(
    playback: PlaybackSnapshot,
    viewModel: PlayerViewModel,
    isPlaying: Boolean,
    onTogglePlay: () -> Unit,
    coreButtonSize: Dp,
    modeIconSize: Dp,
    skipIconSize: Dp,
    playButtonSize: Dp,
    playIconSize: Dp,
    contentColor: Color
) {
    IconButton(
        onClick = { viewModel.cyclePlayMode() },
        modifier = Modifier.size(coreButtonSize),
        colors = IconButtonDefaults.iconButtonColors(contentColor = contentColor)
    ) {
        val mode = PlayMode.fromPlayer(playback.repeatMode, playback.shuffleEnabled)
        val icon = when (mode) {
            PlayMode.Shuffle -> rememberVectorPainter(Icons.Rounded.Shuffle)
            PlayMode.SingleLoop -> rememberVectorPainter(Icons.Rounded.RepeatOne)
            PlayMode.ListLoop -> rememberVectorPainter(Icons.Rounded.Repeat)
            PlayMode.PauseAfterTrack -> painterResource(R.drawable.ic_pause_after_track)
        }
        Icon(
            painter = icon,
            contentDescription = appString(R.string.ui_play_mode_2a61bc, appString(mode.labelRes)),
            tint = contentColor,
            modifier = Modifier.size(modeIconSize)
        )
    }

    IconButton(
        onClick = { viewModel.previous() },
        modifier = Modifier.size(coreButtonSize),
        colors = IconButtonDefaults.iconButtonColors(contentColor = contentColor)
    ) {
        Icon(
            Icons.Rounded.SkipPrevious,
            contentDescription = appString(R.string.ui_previous_track),
            tint = contentColor,
            modifier = Modifier.size(skipIconSize)
        )
    }

    IconButton(
        onClick = onTogglePlay,
        modifier = Modifier.size(playButtonSize),
        colors = IconButtonDefaults.iconButtonColors(contentColor = contentColor)
    ) {
        AnimatedContent(
            targetState = isPlaying,
            transitionSpec = {
                (fadeIn(tween(durationMillis = 120)) + scaleIn(tween(durationMillis = 120), initialScale = 0.9f)) togetherWith
                    (fadeOut(tween(durationMillis = 90)) + scaleOut(tween(durationMillis = 90), targetScale = 1.05f))
            },
            label = "play_pause_icon"
        ) { playing ->
            Icon(
                imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (playing) appString(R.string.ui_pause) else appString(R.string.ui_play),
                tint = contentColor,
                modifier = Modifier.size(playIconSize)
            )
        }
    }

    IconButton(
        onClick = { viewModel.next() },
        modifier = Modifier.size(coreButtonSize),
        colors = IconButtonDefaults.iconButtonColors(contentColor = contentColor)
    ) {
        Icon(
            Icons.Rounded.SkipNext,
            contentDescription = appString(R.string.ui_next_track),
            tint = contentColor,
            modifier = Modifier.size(skipIconSize)
        )
    }

    IconButton(
        onClick = { viewModel.seekForward10s() },
        modifier = Modifier.size(coreButtonSize),
        colors = IconButtonDefaults.iconButtonColors(contentColor = contentColor)
    ) {
        Icon(
            Icons.Rounded.FastForward,
            contentDescription = appString(R.string.ui_fast_forward_10_seconds),
            tint = contentColor,
            modifier = Modifier.size(modeIconSize)
        )
    }
}

private data class NowPlayingLyricsPreviewContent(
    val activeIndex: Int,
    val current: String,
    val currentDurationMs: Long,
    val upcoming: List<NowPlayingUpcomingLyricLine>
)

private data class NowPlayingLyricTrackLine(
    val lyricIndex: Int,
    val text: String,
    val durationMs: Long
)

private data class NowPlayingUpcomingLyricLine(
    val lyricIndex: Int,
    val text: String
)

private data class NowPlayingLyricTrackGeometry(
    val lineTopByIndex: Map<Int, Float>,
    val dividerTopPx: Float,
    val currentHeightPx: Float,
    val totalHeightPx: Float
)

private fun interpolateFloat(start: Float, end: Float, fraction: Float): Float =
    start + (end - start) * fraction

private fun upcomingLyricLayerAlpha(slot: Int): Float =
    (1f - slot * 0.10f).coerceAtLeast(0.5f)

internal fun shouldAnimateLyricTrackAdvance(previousIndex: Int, nextIndex: Int): Boolean =
    nextIndex == previousIndex + 1

internal data class NowPlayingLyricTypographyMetrics(
    val currentFontSizeSp: Int,
    val currentLineHeightSp: Int,
    val upcomingFontSizeSp: Int,
    val upcomingLineHeightSp: Int
)

internal fun nowPlayingLyricTypographyMetrics(
    largeTypography: Boolean,
    highlightFontSizeSp: Float = 24f
): NowPlayingLyricTypographyMetrics = if (largeTypography) {
    NowPlayingLyricTypographyMetrics(
        currentFontSizeSp = highlightFontSizeSp.roundToInt() + 4,
        currentLineHeightSp = highlightFontSizeSp.roundToInt() + 12,
        upcomingFontSizeSp = 20,
        upcomingLineHeightSp = 27
    )
} else {
    NowPlayingLyricTypographyMetrics(
        currentFontSizeSp = highlightFontSizeSp.roundToInt(),
        currentLineHeightSp = highlightFontSizeSp.roundToInt() + 7,
        upcomingFontSizeSp = 16,
        upcomingLineHeightSp = 23
    )
}

internal fun fittingUpcomingLyricCount(
    availableHeightPx: Int,
    contentTopPaddingPx: Int,
    currentHeightPx: Int,
    dividerHeightPx: Int,
    verticalSpacingPx: Int,
    upcomingHeightsPx: List<Int>,
    maxCount: Int
): Int {
    if (availableHeightPx <= 0 || maxCount <= 0) return 0

    var usedHeight = contentTopPaddingPx.coerceAtLeast(0) +
        currentHeightPx.coerceAtLeast(0) +
        verticalSpacingPx.coerceAtLeast(0) +
        dividerHeightPx.coerceAtLeast(0)
    if (usedHeight > availableHeightPx) return 0

    var count = 0
    for (height in upcomingHeightsPx.take(maxCount)) {
        val requiredHeight = verticalSpacingPx.coerceAtLeast(0) + height.coerceAtLeast(0)
        if (usedHeight + requiredHeight > availableHeightPx) break
        usedHeight += requiredHeight
        count++
    }
    return count
}

@Composable
internal fun NowPlayingLyricsPreview(
    lyrics: List<SubtitleEntry>,
    currentPosition: Long,
    onOpenLyrics: () -> Unit,
    colors: LyricReadableColors,
    onReloadLyrics: (() -> Unit)? = null,
    lyricsLoading: Boolean = false,
    interactionEnabled: Boolean = true,
    highlightFontSizeSp: Float = 24f,
    multilineEnabled: Boolean = false,
    compactHeight: Boolean = false,
    tabletLayout: Boolean = false,
    largeTypography: Boolean = tabletLayout,
    upcomingCount: Int? = null,
    centered: Boolean = false,
    currentFontWeight: FontWeight = FontWeight.SemiBold,
    currentMaxLinesOverride: Int? = null,
    upcomingMaxLinesOverride: Int? = null,
    marqueeCurrentLine: Boolean = false,
    contentTopPadding: Dp = 0.dp,
    onCurrentLineAnchorChanged: ((Float) -> Unit)? = null,
    emptyText: String = appString(R.string.ui_there_are_no_synchronized_lyrics_in_the_current),
    modifier: Modifier = Modifier
) {
    val sortedLyrics = remember(lyrics) {
        if (lyrics.zipWithNext().all { (first, second) -> first.startMs <= second.startMs }) {
            lyrics
        } else {
            lyrics.sortedBy { it.startMs }
        }
    }
    val indexFinder = remember(sortedLyrics) { SubtitleIndexFinder(sortedLyrics) }
    val activeIndex = remember(currentPosition, indexFinder, sortedLyrics) {
        if (sortedLyrics.isEmpty()) {
            -1
        } else {
            indexFinder.findActiveIndex(currentPosition).coerceAtLeast(0)
        }
    }
    val candidateLimit = if (multilineEnabled) 0 else upcomingCount?.coerceAtLeast(0) ?: if (tabletLayout) 8 else 6
    val sourceContent = remember(sortedLyrics, activeIndex, emptyText, candidateLimit) {
        val currentEntry = sortedLyrics.getOrNull(activeIndex)
        val current = currentEntry
            ?.text
            ?.let(::normalizeMultilineText)
            .orEmpty()
            .ifBlank { emptyText }
        val currentDurationMs = currentEntry
            ?.let { (it.endMs - it.startMs).coerceAtLeast(0L) }
            ?: 0L
        val upcoming = (1..candidateLimit).mapNotNull { offset ->
            val lyricIndex = activeIndex + offset
            val text = sortedLyrics
                .getOrNull(lyricIndex)
                ?.text
                ?.let(::normalizeMultilineText)
                ?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            NowPlayingUpcomingLyricLine(
                lyricIndex = lyricIndex,
                text = text
            )
        }
        NowPlayingLyricsPreviewContent(
            activeIndex = activeIndex,
            current = current,
            currentDurationMs = currentDurationMs,
            upcoming = upcoming
        )
    }
    val isDark = AsmrTheme.colorScheme.isDark
    val previewColors = remember(colors, sourceContent.current, emptyText, isDark) {
        if (sourceContent.current == emptyText) {
            colors.copy(activeText = playerSupportingTextColor(isDark))
        } else colors
    }
    val typographyMetrics = remember(largeTypography, highlightFontSizeSp) {
        nowPlayingLyricTypographyMetrics(largeTypography, highlightFontSizeSp)
    }
    val currentFontSize = typographyMetrics.currentFontSizeSp.sp
    val currentLineHeight = typographyMetrics.currentLineHeightSp.sp
    val currentMaxLines = currentMaxLinesOverride ?: when {
        tabletLayout -> 5
        compactHeight -> 2
        else -> 3
    }
    val upcomingMaxLines = upcomingMaxLinesOverride ?: if (tabletLayout) 2 else 1
    val textAlign = if (centered) TextAlign.Center else TextAlign.Start
    val verticalSpacing = if (tabletLayout) 12.dp else 8.dp
    val currentStyle = MaterialTheme.typography.titleMedium.copy(
        fontSize = currentFontSize,
        lineHeight = currentLineHeight,
        fontWeight = currentFontWeight
    )
    if (lyrics.isEmpty() && onReloadLyrics != null) {
        val topPaddingPx = with(LocalDensity.current) { contentTopPadding.toPx() }
        Box(
            modifier = modifier
                .then(
                    if (onCurrentLineAnchorChanged != null) {
                        Modifier.onGloballyPositioned { onCurrentLineAnchorChanged(it.boundsInRoot().top + topPaddingPx) }
                    } else Modifier
                )
                .clickable(enabled = interactionEnabled && !lyricsLoading, onClick = onOpenLyrics)
                .padding(top = contentTopPadding),
            contentAlignment = if (centered) Alignment.TopCenter else Alignment.TopStart
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!lyricsLoading) {
                    Text(
                        text = emptyText,
                        modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.bodyMedium,
                        color = previewColors.activeText,
                        textAlign = textAlign,
                        maxLines = currentMaxLines,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                SubtitleReloadButton(isLoading = lyricsLoading, onClick = onReloadLyrics)
            }
        }
        return
    }
    if (multilineEnabled) {
        NowPlayingMultilineLyrics(
            text = sourceContent.current,
            cueKey = sortedLyrics.getOrNull(activeIndex),
            style = currentStyle,
            colors = previewColors,
            centered = centered,
            interactionEnabled = interactionEnabled,
            onOpenLyrics = onOpenLyrics,
            modifier = modifier.then(
                if (onCurrentLineAnchorChanged != null) {
                    Modifier.onGloballyPositioned { onCurrentLineAnchorChanged(it.boundsInRoot().top) }
                } else Modifier
            )
        )
        return
    }
    val upcomingStyle = MaterialTheme.typography.bodyLarge.copy(
        fontSize = typographyMetrics.upcomingFontSizeSp.sp,
        lineHeight = typographyMetrics.upcomingLineHeightSp.sp,
        fontWeight = FontWeight.Normal
    )
    val density = LocalDensity.current
    val textMeasurer = androidx.compose.ui.text.rememberTextMeasurer()
    val contentTopPaddingPx = with(density) { contentTopPadding.roundToPx() }
    val verticalSpacingPx = with(density) { verticalSpacing.roundToPx() }
    val dividerHeightPx = with(density) { 2.dp.roundToPx() }

    BoxWithConstraints(
        modifier = modifier
            .then(
                if (onCurrentLineAnchorChanged != null) {
                    Modifier.onGloballyPositioned { coordinates ->
                        onCurrentLineAnchorChanged(
                            coordinates.boundsInRoot().top + contentTopPaddingPx
                        )
                    }
                } else {
                    Modifier
                }
            )
            .clickable(enabled = interactionEnabled) { onOpenLyrics() }
    ) {
        val visibleUpcomingCount = remember(
            sourceContent,
            upcomingCount,
            currentStyle,
            upcomingStyle,
            currentMaxLines,
            upcomingMaxLines,
            constraints.maxWidth,
            constraints.maxHeight,
            contentTopPaddingPx,
            verticalSpacing,
            density.density,
            density.fontScale
        ) {
            if (upcomingCount != null) {
                candidateLimit
            } else if (
                constraints.maxWidth <= 0 ||
                constraints.maxHeight <= 0 ||
                constraints.maxHeight == androidx.compose.ui.unit.Constraints.Infinity
            ) {
                0
            } else {
                val textConstraints = androidx.compose.ui.unit.Constraints(
                    maxWidth = constraints.maxWidth
                )
                val currentHeightPx = textMeasurer.measure(
                    text = androidx.compose.ui.text.AnnotatedString(sourceContent.current),
                    style = currentStyle,
                    overflow = TextOverflow.Ellipsis,
                    softWrap = true,
                    maxLines = currentMaxLines,
                    constraints = textConstraints
                ).size.height
                val upcomingHeightsPx = sourceContent.upcoming.map { lyric ->
                    textMeasurer.measure(
                        text = androidx.compose.ui.text.AnnotatedString(lyric.text),
                        style = upcomingStyle,
                        overflow = TextOverflow.Ellipsis,
                        softWrap = true,
                        maxLines = upcomingMaxLines,
                        constraints = textConstraints
                    ).size.height
                }
                fittingUpcomingLyricCount(
                    availableHeightPx = constraints.maxHeight,
                    contentTopPaddingPx = contentTopPaddingPx,
                    currentHeightPx = currentHeightPx,
                    dividerHeightPx = dividerHeightPx,
                    verticalSpacingPx = verticalSpacingPx,
                    upcomingHeightsPx = upcomingHeightsPx,
                    maxCount = candidateLimit
                )
            }
        }
        val content = remember(sourceContent, visibleUpcomingCount) {
            sourceContent.copy(upcoming = sourceContent.upcoming.take(visibleUpcomingCount))
        }
        var settledContent by remember(sortedLyrics) { mutableStateOf(content) }
        var outgoingContent by remember(sortedLyrics) {
            mutableStateOf<NowPlayingLyricsPreviewContent?>(null)
        }
        val trackProgress = remember(sortedLyrics) { Animatable(1f) }

        LaunchedEffect(content) {
            if (content.activeIndex == settledContent.activeIndex) {
                settledContent = content
                outgoingContent = null
                trackProgress.snapTo(1f)
            } else if (!shouldAnimateLyricTrackAdvance(settledContent.activeIndex, content.activeIndex)) {
                settledContent = content
                outgoingContent = null
                trackProgress.snapTo(1f)
            } else {
                trackProgress.snapTo(0f)
                outgoingContent = settledContent
                settledContent = content
                trackProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = 440,
                        easing = FastOutSlowInEasing
                    )
                )
                outgoingContent = null
            }
        }

        val fromContent = outgoingContent ?: settledContent
        val toContent = settledContent
        val textConstraints = remember(constraints.maxWidth) {
            androidx.compose.ui.unit.Constraints(maxWidth = constraints.maxWidth.coerceAtLeast(0))
        }

        fun measureTrackGeometry(trackContent: NowPlayingLyricsPreviewContent): NowPlayingLyricTrackGeometry {
            val currentHeightPx = textMeasurer.measure(
                text = androidx.compose.ui.text.AnnotatedString(trackContent.current),
                style = currentStyle,
                overflow = TextOverflow.Ellipsis,
                softWrap = true,
                maxLines = currentMaxLines,
                constraints = textConstraints
            ).size.height.toFloat()
            val lineTopByIndex = linkedMapOf(trackContent.activeIndex to 0f)
            val dividerTopPx = currentHeightPx + verticalSpacingPx
            var cursorPx = dividerTopPx + dividerHeightPx + verticalSpacingPx

            trackContent.upcoming.forEachIndexed { slot, lyric ->
                lineTopByIndex[lyric.lyricIndex] = cursorPx
                val lineHeightPx = textMeasurer.measure(
                    text = androidx.compose.ui.text.AnnotatedString(lyric.text),
                    style = upcomingStyle,
                    overflow = TextOverflow.Ellipsis,
                    softWrap = true,
                    maxLines = upcomingMaxLines,
                    constraints = textConstraints
                ).size.height
                cursorPx += lineHeightPx
                if (slot != trackContent.upcoming.lastIndex) {
                    cursorPx += verticalSpacingPx
                }
            }

            return NowPlayingLyricTrackGeometry(
                lineTopByIndex = lineTopByIndex,
                dividerTopPx = dividerTopPx,
                currentHeightPx = currentHeightPx,
                totalHeightPx = cursorPx.coerceAtLeast(dividerTopPx + dividerHeightPx)
            )
        }

        val fromGeometry = remember(
            fromContent,
            currentStyle,
            upcomingStyle,
            currentMaxLines,
            upcomingMaxLines,
            textConstraints,
            verticalSpacingPx,
            dividerHeightPx
        ) {
            measureTrackGeometry(fromContent)
        }
        val toGeometry = remember(
            toContent,
            currentStyle,
            upcomingStyle,
            currentMaxLines,
            upcomingMaxLines,
            textConstraints,
            verticalSpacingPx,
            dividerHeightPx
        ) {
            measureTrackGeometry(toContent)
        }
        fun trackBaseTop(geometry: NowPlayingLyricTrackGeometry): Float {
            if (contentTopPaddingPx > 0) return contentTopPaddingPx.toFloat()
            if (constraints.maxHeight == androidx.compose.ui.unit.Constraints.Infinity) return 0f
            return ((constraints.maxHeight - geometry.totalHeightPx) / 2f).coerceAtLeast(0f)
        }

        val fromBaseTop = trackBaseTop(fromGeometry)
        val toBaseTop = trackBaseTop(toGeometry)
        val fromUpcomingSlots = remember(fromContent) {
            fromContent.upcoming
                .mapIndexed { slot, lyric -> lyric.lyricIndex to slot }
                .toMap()
        }
        val toUpcomingSlots = remember(toContent) {
            toContent.upcoming
                .mapIndexed { slot, lyric -> lyric.lyricIndex to slot }
                .toMap()
        }
        val renderedLines = remember(fromContent, toContent) {
            val lines = linkedMapOf<Int, NowPlayingLyricTrackLine>()
            fun addTrack(trackContent: NowPlayingLyricsPreviewContent) {
                lines[trackContent.activeIndex] = NowPlayingLyricTrackLine(
                    lyricIndex = trackContent.activeIndex,
                    text = trackContent.current,
                    durationMs = trackContent.currentDurationMs
                )
                trackContent.upcoming.forEach { lyric ->
                    lines[lyric.lyricIndex] = NowPlayingLyricTrackLine(
                        lyricIndex = lyric.lyricIndex,
                        text = lyric.text,
                        durationMs = 0L
                    )
                }
            }
            addTrack(fromContent)
            addTrack(toContent)
            lines.values.sortedBy { it.lyricIndex }
        }
        val promotionStartScale = remember(currentFontSize, upcomingStyle.fontSize) {
            (upcomingStyle.fontSize.value / currentFontSize.value).coerceIn(0.55f, 0.9f)
        }
        val dividerAlignment = if (centered) Alignment.TopCenter else Alignment.TopStart

        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .align(dividerAlignment)
                    .width(if (tabletLayout) 48.dp else 40.dp)
                    .height(2.dp)
                    .graphicsLayer {
                        val fraction = trackProgress.value.coerceIn(0f, 1f)
                        translationY = interpolateFloat(
                            fromBaseTop + fromGeometry.dividerTopPx,
                            toBaseTop + toGeometry.dividerTopPx,
                            fraction
                        )
                    }
                    .clip(RoundedCornerShape(percent = 50))
                    .background(colors.accentEmphasis)
            )

            renderedLines.forEach { line ->
                key(line.lyricIndex) {
                    val fromTop = fromGeometry.lineTopByIndex[line.lyricIndex]
                    val toTop = toGeometry.lineTopByIndex[line.lyricIndex]
                    val fromSlot = fromUpcomingSlots[line.lyricIndex]
                    val toSlot = toUpcomingSlots[line.lyricIndex]
                    val wasCurrent = line.lyricIndex == fromContent.activeIndex
                    val becomesCurrent = line.lyricIndex == toContent.activeIndex
                    val isTailCandidate = fromTop == null && toSlot != null
                    val renderAsCurrent = becomesCurrent || (wasCurrent && toTop == null)
                    val movingForward = toContent.activeIndex >= fromContent.activeIndex
                    val outgoingDistance = maxOf(
                        fromGeometry.currentHeightPx + verticalSpacingPx,
                        toGeometry.currentHeightPx + verticalSpacingPx
                    )
                    val startY = when {
                        fromTop != null -> fromBaseTop + fromTop
                        becomesCurrent -> toBaseTop + (toTop ?: 0f) + if (movingForward) outgoingDistance else -outgoingDistance
                        else -> toBaseTop + (toTop ?: 0f)
                    }
                    val endY = when {
                        toTop != null -> toBaseTop + toTop
                        movingForward -> startY - outgoingDistance
                        else -> startY + outgoingDistance
                    }
                    val startAlpha = when {
                        wasCurrent -> 1f
                        fromSlot != null && becomesCurrent -> {
                            val inactiveVisualAlpha = colors.inactiveText.alpha * upcomingLyricLayerAlpha(fromSlot)
                            (inactiveVisualAlpha / colors.activeText.alpha.coerceAtLeast(0.01f)).coerceIn(0f, 1f)
                        }
                        fromSlot != null -> upcomingLyricLayerAlpha(fromSlot)
                        else -> 0f
                    }
                    val endAlpha = when {
                        becomesCurrent -> 1f
                        toSlot != null -> upcomingLyricLayerAlpha(toSlot)
                        else -> 0f
                    }
                    val startScale = if (becomesCurrent && fromSlot != null) promotionStartScale else 1f
                    val transformOrigin = if (centered) {
                        TransformOrigin(0.5f, 0f)
                    } else {
                        TransformOrigin(0f, 0f)
                    }
                    val lineModifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            val fraction = trackProgress.value.coerceIn(0f, 1f)
                            val alphaFraction = when {
                                isTailCandidate -> ((fraction - 0.46f) / 0.54f).coerceIn(0f, 1f)
                                wasCurrent && toTop == null -> (fraction / 0.72f).coerceIn(0f, 1f)
                                else -> fraction
                            }
                            translationY = interpolateFloat(startY, endY, fraction)
                            alpha = interpolateFloat(startAlpha, endAlpha, alphaFraction)
                            val scale = interpolateFloat(startScale, 1f, fraction)
                            scaleX = scale
                            scaleY = scale
                            this.transformOrigin = transformOrigin
                        }

                    if (renderAsCurrent && marqueeCurrentLine) {
                        SlowMarqueeText(
                            text = line.text,
                            durationMs = line.durationMs,
                            style = currentStyle,
                            colors = previewColors,
                            fontWeight = currentFontWeight,
                            modifier = lineModifier
                        )
                    } else {
                        Text(
                            text = line.text,
                            style = if (renderAsCurrent) currentStyle else upcomingStyle,
                            color = if (renderAsCurrent) previewColors.activeText else colors.inactiveText,
                            modifier = lineModifier,
                            textAlign = textAlign,
                            maxLines = if (renderAsCurrent) currentMaxLines else upcomingMaxLines,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}


@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun SlowMarqueeText(
    text: String,
    durationMs: Long,
    style: androidx.compose.ui.text.TextStyle,
    colors: LyricReadableColors,
    fontWeight: FontWeight,
    modifier: Modifier = Modifier
) {
    val singleLine = remember(text) { normalizeSingleLineText(text) }
    val content = singleLine.ifBlank { " " }
    val textMeasurer = androidx.compose.ui.text.rememberTextMeasurer()
    val textLayoutResult = remember(content, style, fontWeight) {
        textMeasurer.measure(
            text = androidx.compose.ui.text.AnnotatedString(content),
            style = style.copy(fontWeight = fontWeight)
        )
    }
    val textWidth = remember(textLayoutResult) { textLayoutResult.size.width }

    BoxWithConstraints(
        modifier = modifier.fillMaxWidth().clipToBounds(),
        contentAlignment = Alignment.Center
    ) {
        val density = LocalDensity.current
        val containerWidth = constraints.maxWidth
        val horizontalPaddingPx = with(density) { 10.dp.roundToPx() * 2 }
        val availableWidth = (containerWidth - horizontalPaddingPx).coerceAtLeast(0)
        val needsMarquee = textWidth > availableWidth
        val finalVelocity = remember(textWidth, availableWidth, durationMs, density, needsMarquee) {
            if (!needsMarquee) {
                0.dp
            } else {
                val distancePx = (textWidth - availableWidth).toFloat()
                val targetTimeSeconds = (durationMs - 1000).coerceAtLeast(2000) / 1000f
                val distanceDp = with(density) { distancePx.toDp() }
                (distanceDp / targetTimeSeconds)
            }
        }

        key(content, availableWidth, needsMarquee, finalVelocity) {
            Text(
                text = content,
                style = style.copy(fontWeight = fontWeight),
                color = colors.activeText,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 2.dp)
                    .then(
                        if (needsMarquee) {
                            Modifier.basicMarquee(
                                iterations = Int.MAX_VALUE,
                                velocity = finalVelocity.coerceAtLeast(10.dp)
                            )
                        } else {
                            Modifier
                        }
                    )
            )
        }
    }
}

private fun normalizeSingleLineText(text: String): String {
    return text
        .replace('\uFEFF', ' ')
        .replace('\r', ' ')
        .replace('\n', ' ')
        .replace('\t', ' ')
        .replace(Regex("""\s+"""), " ")
        .trim()
}

private fun normalizeMultilineText(text: String): String {
    return text
        .replace('\uFEFF', ' ')
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .replace('\t', ' ')
        .lineSequence()
        .map { line -> line.replace(Regex("""[ ]+"""), " ").trim() }
        .joinToString("\n")
        .trim()
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun VolumeControl(
    modifier: Modifier = Modifier,
    accentColor: Color,
    viewModel: PlayerViewModel,
    hardwareVolumeEventTick: Long,
    audioOutputRouteKind: AudioOutputRouteKind,
    warningSessionState: AppVolumeWarningSessionState,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    compactLayout: Boolean = false,
    dialogColorScheme: AsmrColorScheme = AsmrTheme.colorScheme
) {
    val volume by viewModel.appVolumePercent.collectAsStateWithLifecycle()
    var lastNonZeroVolume by remember { mutableIntStateOf(AppVolume.DefaultPercent) }
    var lastInteractionAt by remember { mutableLongStateOf(0L) }
    var hasObservedInitialHardwareVolumeEventTick by remember { mutableStateOf(false) }
    var lastHandledHardwareVolumeEventTick by remember { mutableLongStateOf(0L) }
    val protectedVolumeChangeState = rememberProtectedAppVolumeChangeState(
        warningSessionState = warningSessionState,
        onApplyVolumeChange = { next ->
            if (next > 0) lastNonZeroVolume = next
            viewModel.setAppVolumePercent(next)
        }
    )

    LaunchedEffect(volume) {
        if (volume > 0) lastNonZeroVolume = volume
    }

    LaunchedEffect(hardwareVolumeEventTick) {
        if (!hasObservedInitialHardwareVolumeEventTick) {
            lastHandledHardwareVolumeEventTick = hardwareVolumeEventTick
            hasObservedInitialHardwareVolumeEventTick = true
            return@LaunchedEffect
        }
        if (hardwareVolumeEventTick <= 0L) return@LaunchedEffect
        if (hardwareVolumeEventTick == lastHandledHardwareVolumeEventTick) return@LaunchedEffect
        lastHandledHardwareVolumeEventTick = hardwareVolumeEventTick
        onExpandedChange(true)
        lastInteractionAt = SystemClock.elapsedRealtime()
    }

    fun setVolume(newVolume: Int) {
        val next = AppVolume.clampPercent(newVolume)
        if (next > 0) lastNonZeroVolume = next
        viewModel.setAppVolumePercent(next)
    }

    fun requestVolumeChange(newVolume: Int, source: com.asmr.player.playback.AppVolumeChangeSource) {
        protectedVolumeChangeState.requestVolumeChange(
            currentPercent = volume,
            targetPercent = newVolume,
            source = source
        )
    }

    LaunchedEffect(expanded, lastInteractionAt) {
        if (!expanded) return@LaunchedEffect
        val snapshot = lastInteractionAt
        delay(3_000)
        if (expanded && lastInteractionAt == snapshot) {
            onExpandedChange(false)
        }
    }

    val colorScheme = AsmrTheme.colorScheme
    val isMuted = volume == 0

    AnimatedContent(
        targetState = expanded,
        transitionSpec = {
            fadeIn(animationSpec = tween(180)) togetherWith fadeOut(animationSpec = tween(120))
        },
        label = "volume_control"
    ) { isExpanded ->
        if (!isExpanded) {
            Row(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(vertical = if (compactLayout) 2.dp else 6.dp)
                    .combinedClickable(
                        onClick = {
                            if (volume > 0) {
                                setVolume(0)
                            } else {
                                setVolume(lastNonZeroVolume.coerceAtLeast(AppVolume.StepPercent))
                            }
                        },
                        onLongClick = {
                            onExpandedChange(true)
                            lastInteractionAt = SystemClock.elapsedRealtime()
                        }
                    ),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                AudioOutputRouteIcon(
                    routeKind = audioOutputRouteKind,
                    isMuted = isMuted,
                    tint = accentColor,
                    modifier = Modifier.size(if (compactLayout) 20.dp else 22.dp)
                )
                Spacer(modifier = Modifier.width(if (compactLayout) 8.dp else 10.dp))
                Text(
                    text = appString(R.string.ui_long_press_to_adjust_volume),
                    style = if (compactLayout) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall,
                    color = playerSupportingTextColor(colorScheme.isDark)
                )
            }
        } else {
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(
                        top = if (compactLayout) 2.dp else 6.dp,
                        bottom = if (compactLayout) 0.dp else 2.dp
                    )
                    .animateContentSize(),
                verticalArrangement = Arrangement.spacedBy(if (compactLayout) 4.dp else 6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AudioOutputRouteIcon(
                        routeKind = audioOutputRouteKind,
                        isMuted = isMuted,
                        tint = accentColor,
                        modifier = Modifier
                            .size(if (compactLayout) 18.dp else 20.dp)
                            .combinedClickable(
                                onClick = {
                                    if (volume > 0) {
                                        setVolume(0)
                                    } else {
                                        setVolume(lastNonZeroVolume.coerceAtLeast(AppVolume.StepPercent))
                                    }
                                    lastInteractionAt = SystemClock.elapsedRealtime()
                                },
                                onLongClick = {}
                            )
                    )
                    Spacer(modifier = Modifier.width(if (compactLayout) 8.dp else 10.dp))
                    Text(
                        text = appString(R.string.ui_volume),
                        style = if (compactLayout) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall,
                        color = playerSupportingTextColor(colorScheme.isDark)
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = "${AppVolume.clampPercent(volume)}%",
                        style = if (compactLayout) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall,
                        color = playerSupportingTextColor(colorScheme.isDark)
                    )
                }

                AppVolumeSlider(
                    valuePercent = volume,
                    onValueChange = { newVol, source ->
                        if (newVol != volume) {
                            requestVolumeChange(newVol, source)
                        }
                        lastInteractionAt = SystemClock.elapsedRealtime()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    accentColor = accentColor,
                    onInteractionActiveChanged = {
                        lastInteractionAt = SystemClock.elapsedRealtime()
                    }
                )
            }
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(
        LocalAsmrColorScheme provides dialogColorScheme,
        androidx.compose.material3.LocalContentColor provides dialogColorScheme.onSurface
    ) {
        AppVolumeHearingWarningDialog(state = protectedVolumeChangeState)
    }
}

// AdaptiveLyricsView has been replaced by AppleLyricsView

