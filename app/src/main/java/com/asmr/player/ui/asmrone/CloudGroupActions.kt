package com.asmr.player.ui.asmrone

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SyncProblem
import androidx.compose.material.ripple.rememberRipple
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.asmr.player.R
import com.asmr.player.i18n.appString
import com.asmr.player.ui.theme.AsmrTheme

private val ActionSize = 48.dp

@Composable
internal fun CloudGroupActions(
    historySelected: Boolean,
    playlistTitle: String?,
    busy: Boolean,
    syncBlocked: Boolean,
    onOpenHistory: () -> Unit,
    onBack: () -> Unit,
    onSubscribe: () -> Unit,
    onCreate: () -> Unit,
    onSync: () -> Unit,
) {
    val colors = AsmrTheme.colorScheme
    val shape = MaterialTheme.shapes.small
    val showBack = historySelected || playlistTitle != null
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .background(colors.surface, shape)
            .border(1.dp, colors.primary.copy(alpha = 0.24f), shape)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f).padding(vertical = 4.dp)) {
            val buttonShape = MaterialTheme.shapes.extraSmall
            val tint = if (showBack) colors.onPrimary else colors.onPrimaryContainer
            val backLabel = appString(R.string.cloud_back)
            Row(
                modifier = Modifier
                    .heightIn(min = 40.dp)
                    .clip(buttonShape)
                    .background(if (showBack) colors.primary else colors.primaryContainer)
                    .border(1.dp, colors.primary.copy(alpha = 0.38f), buttonShape)
                    .clickable(
                        role = Role.Button,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = rememberRipple(color = tint),
                        onClick = if (showBack) onBack else onOpenHistory,
                    )
                    .semantics {
                        if (playlistTitle == null) selected = historySelected
                        if (showBack) contentDescription = backLabel
                    }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Crossfade(
                    targetState = showBack,
                    modifier = Modifier.size(22.dp).testTag("cloud_navigation_icon"),
                    animationSpec = tween(150),
                    label = "cloudNavigationIcon",
                ) { back ->
                    Icon(
                        if (back) Icons.AutoMirrored.Rounded.ArrowBack else Icons.Rounded.History,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Text(
                    text = playlistTitle ?: appString(R.string.cloud_listening_history),
                    color = tint,
                    style = MaterialTheme.typography.titleMedium,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = if (playlistTitle == null) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (playlistTitle == null) {
            // 收听记录页保留相同宽度，窄屏下也不会改变标题的截断位置。
            Row(Modifier.width(ActionSize * 2)) {
                if (!historySelected) {
                    CloudActionIcon(Icons.Rounded.Link, appString(R.string.cloud_subscribe), !busy, onSubscribe)
                    CloudActionIcon(Icons.Rounded.Add, appString(R.string.cloud_create), !busy, onCreate)
                }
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
            .clip(MaterialTheme.shapes.extraSmall)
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
