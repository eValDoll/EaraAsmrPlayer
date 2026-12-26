package com.asmr.player.ui.asmrone

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ArrowDropUp
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.ripple.rememberRipple
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.asmr.player.R
import com.asmr.player.data.repository.AsmrOneAccountRepository
import com.asmr.player.i18n.appString
import com.asmr.player.ui.common.ActiveDropdownMenuItem
import com.asmr.player.ui.theme.AsmrTheme

private val HistoryFilters = listOf("all") + AsmrOneAccountRepository.LISTENING_PROGRESS

@Composable
internal fun CloudHistoryFilter(progress: String, onSelect: (String) -> Unit) {
    val colors = AsmrTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    val labels = listOf(appString(R.string.cloud_all)) + progressLabels()
    val selected = HistoryFilters.indexOf(progress).coerceAtLeast(0)
    Box(Modifier.padding(horizontal = 16.dp)) {
        Row(
            modifier = Modifier.heightIn(min = 48.dp)
                .clickable(
                    role = Role.DropdownList,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = rememberRipple(color = colors.primary),
                    onClick = { expanded = true },
                )
                .semantics { stateDescription = appString(if (expanded) R.string.ui_expanded else R.string.ui_collapsed) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Rounded.FilterList,
                contentDescription = null,
                tint = if (expanded || selected != 0) colors.primary else colors.textSecondary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                appString(R.string.cloud_listening_status),
                modifier = Modifier.padding(start = 4.dp, end = 10.dp),
                color = colors.textSecondary,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                labels[selected],
                modifier = Modifier.weight(1f, fill = false),
                color = colors.primary,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Icon(
                if (expanded) Icons.Rounded.ArrowDropUp else Icons.Rounded.ArrowDropDown,
                contentDescription = null,
                tint = colors.primary,
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.widthIn(min = 152.dp).background(colors.surface),
        ) {
            labels.forEachIndexed { index, label ->
                if (index > 0) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 8.dp),
                        thickness = 0.5.dp,
                        color = colors.textSecondary.copy(alpha = 0.2f),
                    )
                }
                ActiveDropdownMenuItem(
                    label = label,
                    selected = index == selected,
                    activeColor = colors.primary,
                    inactiveColor = colors.textPrimary,
                    onClick = {
                        expanded = false
                        if (index != selected) onSelect(HistoryFilters[index])
                    },
                )
            }
        }
    }
}
