package com.asmr.player.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private const val PlayerModalSheetMaxHeightFraction = 0.75f

internal fun playerModalSheetMaxHeightDp(screenHeightDp: Int): Float =
    screenHeightDp.coerceAtLeast(0) * PlayerModalSheetMaxHeightFraction

@Composable
internal fun PlayerListSheet(
    onDismissRequest: () -> Unit,
    contentColor: Color = MaterialTheme.colorScheme.onBackground,
    content: @Composable (dismiss: () -> Unit) -> Unit
) {
    PlayerModalSheet(
        onDismissRequest = onDismissRequest,
        contentColor = contentColor,
        backdrop = LocalPlayerSheetBackdrop.current
    ) { _, dismiss ->
        Box(Modifier.fillMaxSize().imePadding()) { content(dismiss) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerModalSheet(
    onDismissRequest: () -> Unit,
    containerColor: Color = MaterialTheme.colorScheme.background,
    contentColor: Color = MaterialTheme.colorScheme.onBackground,
    backdrop: PlayerSheetBackdrop? = null,
    content: @Composable (maxHeight: Dp, dismiss: () -> Unit) -> Unit
) {
    val configuration = LocalConfiguration.current
    val maxHeight = playerModalSheetMaxHeightDp(configuration.screenHeightDp).dp

    key(configuration.screenWidthDp, configuration.screenHeightDp) {
        val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val dismiss = state.animatedDismiss(onDismissRequest)
        val sheetModifier = Modifier.keepSheetBottomAttached(state)
        val modifier = if (backdrop != null) {
            val height = remember { mutableIntStateOf(0) }
            DisposableEffect(state, backdrop) {
                backdrop.progress = { windowHeight ->
                    if (height.intValue == 0 || !state.hasExpandedState) 0f
                    else ((windowHeight - state.requireOffset()) / height.intValue).coerceIn(0f, 1f)
                }
                onDispose { backdrop.progress = null }
            }
            sheetModifier.onSizeChanged { height.intValue = it.height }
        } else sheetModifier
        ModalBottomSheet(
            modifier = modifier,
            onDismissRequest = onDismissRequest,
            sheetMaxWidth = if (LocalTabletLayout.current.isTablet) 560.dp else 640.dp,
            sheetState = state,
            containerColor = containerColor,
            contentColor = contentColor,
            scrimColor = Color.Black.copy(alpha = 0.32f),
            windowInsets = WindowInsets(0, 0, 0, 0)
        ) {
            Box(
                modifier = Modifier
                    .nestedScroll(SheetListScrollConnection)
                    .fillMaxWidth()
                    .heightIn(max = maxHeight)
                    .windowInsetsPadding(StableWindowInsets.navigationBars)
            ) {
                content(maxHeight, dismiss)
            }
        }
    }
}
