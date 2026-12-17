package com.asmr.player.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.asmr.player.R
import com.asmr.player.i18n.appString
import com.asmr.player.ui.common.rememberCalmScrollableFlingBehavior
import com.asmr.player.ui.theme.AsmrTheme
import java.util.Locale

@Composable
internal fun ManualLyricsSheetContent(
    displayName: String,
    offsetMs: Long,
    onAdjustOffset: (Long) -> Unit,
    onResetOffset: () -> Unit,
    onReplaceLyrics: () -> Unit,
    onRemoveLyrics: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = AsmrTheme.colorScheme
    val dividerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    val resolvedName = displayName.ifBlank { appString(R.string.ui_manual_lyrics_unnamed) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(
                state = rememberScrollState(),
                flingBehavior = rememberCalmScrollableFlingBehavior()
            )
            .padding(bottom = 24.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = appString(R.string.ui_manual_lyrics_title),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = colorScheme.textSecondary
            )
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.ui_done))
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            shape = RoundedCornerShape(16.dp),
            color = colorScheme.surface.copy(alpha = 0.5f),
            contentColor = colorScheme.onSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Subtitles,
                        contentDescription = null,
                        tint = colorScheme.primary
                    )
                    Text(
                        text = resolvedName,
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        color = colorScheme.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = dividerColor)
                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = appString(R.string.ui_lyrics_offset_title),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = colorScheme.textPrimary
                        )
                        Text(
                            text = appString(R.string.ui_lyrics_offset_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.textSecondary
                        )
                    }
                    Text(
                        text = formatLyricsOffset(offsetMs),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colorScheme.primary,
                        modifier = Modifier.padding(start = 12.dp)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OffsetStepButton(
                        label = "-1.0s",
                        onClick = { onAdjustOffset(-1_000L) },
                        modifier = Modifier.weight(1f)
                    )
                    OffsetStepButton(
                        label = "-0.5s",
                        onClick = { onAdjustOffset(-500L) },
                        modifier = Modifier.weight(1f)
                    )
                    OffsetStepButton(
                        label = "-0.1s",
                        onClick = { onAdjustOffset(-100L) },
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OffsetStepButton(
                        label = "+0.1s",
                        onClick = { onAdjustOffset(100L) },
                        modifier = Modifier.weight(1f)
                    )
                    OffsetStepButton(
                        label = "+0.5s",
                        onClick = { onAdjustOffset(500L) },
                        modifier = Modifier.weight(1f)
                    )
                    OffsetStepButton(
                        label = "+1.0s",
                        onClick = { onAdjustOffset(1_000L) },
                        modifier = Modifier.weight(1f)
                    )
                }

                if (offsetMs != 0L) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = onResetOffset) {
                            Text(stringResource(R.string.ui_reset_offset))
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            shape = RoundedCornerShape(16.dp),
            color = colorScheme.surface.copy(alpha = 0.5f),
            contentColor = colorScheme.onSurface
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                ListItem(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onReplaceLyrics),
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Rounded.UploadFile,
                            contentDescription = null,
                            tint = colorScheme.onSurface
                        )
                    },
                    headlineContent = {
                        Text(stringResource(R.string.ui_replace_manual_lyrics))
                    },
                    colors = ListItemDefaults.colors(
                        containerColor = Color.Transparent,
                        headlineColor = colorScheme.textPrimary
                    )
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = dividerColor
                )
                ListItem(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onRemoveLyrics),
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            tint = colorScheme.danger
                        )
                    },
                    headlineContent = {
                        Text(stringResource(R.string.ui_remove_manual_lyrics))
                    },
                    colors = ListItemDefaults.colors(
                        containerColor = Color.Transparent,
                        headlineColor = colorScheme.danger
                    )
                )
            }
        }
    }
}

@Composable
private fun OffsetStepButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
        shape = RoundedCornerShape(12.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge
        )
    }
}

internal fun formatLyricsOffset(offsetMs: Long): String {
    if (offsetMs == 0L) return "0.0 s"
    val seconds = offsetMs / 1000.0
    val sign = if (offsetMs > 0L) "+" else "-"
    return String.format(Locale.US, "%s%.1f s", sign, kotlin.math.abs(seconds))
}
