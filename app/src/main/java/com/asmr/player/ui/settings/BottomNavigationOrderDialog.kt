package com.asmr.player.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.asmr.player.R
import com.asmr.player.i18n.appString
import com.asmr.player.ui.common.FlatActionDialog
import com.asmr.player.ui.common.FlatDialogAction
import com.asmr.player.ui.common.FlatDialogActionTone
import com.asmr.player.ui.common.reorderable.ReorderableItem
import com.asmr.player.ui.common.reorderable.detectReorderAfterLongPress
import com.asmr.player.ui.common.reorderable.rememberReorderableLazyListState
import com.asmr.player.ui.common.reorderable.reorderable
import com.asmr.player.ui.nav.BottomChromeNavItem
import com.asmr.player.ui.theme.AsmrTheme

@Composable
internal fun BottomNavigationOrderDialog(
    items: List<BottomChromeNavItem>,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit,
) {
    val initialOrder = remember(items) { items.map { it.route } }
    val itemsByRoute = remember(items) { items.associateBy { it.route } }
    var order by rememberSaveable { mutableStateOf(ArrayList(initialOrder)) }

    fun move(from: Int, to: Int) {
        order = ArrayList(order).apply { add(to, removeAt(from)) }
    }

    val colorScheme = AsmrTheme.colorScheme
    val moveUp = appString(R.string.ui_move_up)
    val moveDown = appString(R.string.ui_move_down)
    FlatActionDialog(
        message = appString(R.string.ui_bottom_navigation_order),
        actions = listOf(
            FlatDialogAction(appString(R.string.ui_cancel), onClick = onDismiss),
            FlatDialogAction(
                text = appString(R.string.ui_save),
                onClick = { onSave(order) },
                tone = FlatDialogActionTone.Primary,
                enabled = order != initialOrder,
            ),
        ),
        onDismissRequest = onDismiss,
    ) {
        val reorderState = rememberReorderableLazyListState(
            onMove = { from, to -> move(from.index, to.index) },
            scrollTriggerPadding = 36.dp,
        )
        LazyColumn(
            state = reorderState.listState,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = LocalConfiguration.current.screenHeightDp.dp * 0.55f)
                .reorderable(reorderState),
        ) {
            itemsIndexed(order, key = { _, route -> route }) { index, route ->
                val item = itemsByRoute.getValue(route)
                ReorderableItem(
                    reorderableState = reorderState,
                    key = route,
                    draggingDecorationModifier = Modifier.background(colorScheme.primarySoft, RoundedCornerShape(10.dp)),
                ) { dragging ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .detectReorderAfterLongPress(reorderState)
                            .semantics(mergeDescendants = true) {
                                customActions = buildList {
                                    if (index > 0) {
                                        add(CustomAccessibilityAction(moveUp) {
                                            move(index, index - 1)
                                            true
                                        })
                                    }
                                    if (index < order.lastIndex) {
                                        add(CustomAccessibilityAction(moveDown) {
                                            move(index, index + 1)
                                            true
                                        })
                                    }
                                }
                            }
                            .padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = null,
                            tint = colorScheme.textPrimary,
                            modifier = Modifier.size(22.dp),
                        )
                        Text(
                            text = item.label,
                            modifier = Modifier.weight(1f),
                            color = colorScheme.textPrimary,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Icon(
                            imageVector = Icons.Rounded.DragHandle,
                            contentDescription = null,
                            tint = if (dragging) colorScheme.primaryStrong else colorScheme.textSecondary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }
    }
}
