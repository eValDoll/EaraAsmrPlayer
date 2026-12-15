package com.asmr.player.ui.asmrone

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SyncProblem
import androidx.compose.material.ripple.rememberRipple
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.asmr.player.R
import com.asmr.player.i18n.appString
import com.asmr.player.ui.theme.AsmrTheme

private val ActionSize = 48.dp
private val TabHeight = 52.dp

@Composable
internal fun CloudGroupActions(
    historySelected: Boolean,
    playlistTitle: String?,
    busy: Boolean,
    syncBlocked: Boolean,
    onOpenHistory: () -> Unit,
    onShowPlaylists: () -> Unit,
    onSubscribe: () -> Unit,
    onCreate: () -> Unit,
    onSync: () -> Unit,
) {
    val colors = AsmrTheme.colorScheme
    Column {
        CloudActionDivider()
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (playlistTitle == null) {
                Row(
                    modifier = Modifier.weight(1f).wrapContentWidth(Alignment.Start)
                        .widthIn(max = 188.dp).selectableGroup(),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    CloudViewTab(
                        icon = Icons.AutoMirrored.Rounded.QueueMusic,
                        label = appString(R.string.cloud_playlists),
                        selected = !historySelected,
                        onClick = onShowPlaylists,
                    )
                    CloudViewTab(
                        icon = Icons.Rounded.Flag,
                        label = appString(R.string.cloud_listening_history),
                        selected = historySelected,
                        onClick = onOpenHistory,
                    )
                }
                // 两个视图共用同一组标签和同步位置，列表操作隐藏时保留其宽度。
                Row(Modifier.width(ActionSize * 2)) {
                    if (!historySelected) {
                        CloudActionIcon(Icons.Rounded.Link, appString(R.string.cloud_subscribe), !busy, onSubscribe)
                        CloudActionIcon(Icons.Rounded.CreateNewFolder, appString(R.string.cloud_create), !busy, onCreate)
                    }
                }
            } else {
                Row(
                    modifier = Modifier.weight(1f).heightIn(min = TabHeight)
                        .clickable(
                            role = Role.Button,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = rememberRipple(color = colors.primary),
                            onClick = onShowPlaylists,
                        )
                        .padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, appString(R.string.cloud_back), tint = colors.primary)
                    Text(
                        text = playlistTitle,
                        color = colors.textPrimary,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            CloudActionIcon(
                icon = if (syncBlocked) Icons.Rounded.SyncProblem else Icons.Rounded.Sync,
                label = appString(R.string.cloud_sync),
                enabled = !busy,
                onClick = onSync,
                loading = busy,
            )
        }
        CloudActionDivider()
    }
}

@Composable
private fun CloudActionDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        thickness = 0.5.dp,
        color = AsmrTheme.colorScheme.textSecondary.copy(alpha = 0.2f),
    )
}

@Composable
private fun RowScope.CloudViewTab(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = AsmrTheme.colorScheme
    val tint = if (selected) colors.primary else colors.textSecondary
    val indicator = animateFloatAsState(if (selected) 1f else 0f, tween(150), label = "cloudTabIndicator")
    Row(
        modifier = Modifier
            .weight(1f)
            .heightIn(min = TabHeight)
            .selectable(
                selected = selected,
                role = Role.Tab,
                interactionSource = remember { MutableInteractionSource() },
                indication = rememberRipple(color = colors.primary),
                onClick = { if (!selected) onClick() },
            )
            .drawBehind {
                val halfWidth = 14.dp.toPx()
                val y = size.height - 1.dp.toPx()
                drawLine(
                    color = colors.primary,
                    start = Offset(center.x - halfWidth, y),
                    end = Offset(center.x + halfWidth, y),
                    strokeWidth = 2.dp.toPx(),
                    alpha = indicator.value,
                )
            }
            .padding(horizontal = 2.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Text(
            text = label,
            color = tint,
            style = MaterialTheme.typography.titleSmall,
            letterSpacing = 0.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun CloudActionIcon(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    loading: Boolean = false,
) {
    val colors = AsmrTheme.colorScheme
    Box(
        modifier = Modifier
            .size(ActionSize)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = remember { MutableInteractionSource() },
                indication = rememberRipple(color = colors.primary),
                onClick = onClick,
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                color = colors.primary,
                trackColor = colors.primary.copy(alpha = 0.18f),
                strokeWidth = 2.dp,
            )
        } else {
            Icon(icon, contentDescription = null, tint = if (enabled) colors.primary else colors.textTertiary)
        }
    }
}
