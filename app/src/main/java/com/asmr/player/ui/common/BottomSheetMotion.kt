package com.asmr.player.ui.common

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.launch

// 列表到底后，剩余的上滑速度不能再驱动已展开的面板。下滑仍交给面板处理。
internal object SheetListScrollConnection : NestedScrollConnection {
    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
        Velocity(0f, available.y.coerceAtMost(0f))
}

// 直接拖动标题或把手不会经过列表的嵌套滚动，也要限制回弹的上界。
@OptIn(ExperimentalMaterial3Api::class)
internal fun Modifier.keepSheetBottomAttached(state: SheetState): Modifier = layout { measurable, constraints ->
    val sheet = measurable.measure(constraints)
    val expandedTop = constraints.maxHeight - sheet.height
    layout(sheet.width, sheet.height) {
        val overshoot = (expandedTop - state.requireOffset().toInt()).coerceAtLeast(0)
        sheet.place(0, overshoot)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SheetState.animatedDismiss(onDismissRequest: () -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    val dismiss = rememberUpdatedState(onDismissRequest)
    return {
        scope.launch {
            hide()
            dismiss.value()
        }
    }
}
