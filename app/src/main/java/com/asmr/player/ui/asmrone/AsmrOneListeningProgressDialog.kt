package com.asmr.player.ui.asmrone

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.asmr.player.R
import com.asmr.player.data.remote.api.AsmrCloudWork
import com.asmr.player.data.repository.AsmrOneAccountRepository
import com.asmr.player.i18n.appString
import com.asmr.player.ui.common.FlatActionDialog
import com.asmr.player.ui.common.FlatDialogAction
import com.asmr.player.ui.common.FlatDialogActionTone
import com.asmr.player.ui.theme.AsmrTheme

@Composable
internal fun AsmrOneAlbumListeningProgressDialog(
    workId: Long,
    onDismiss: () -> Unit,
    onOpenLogin: () -> Unit,
    viewModel: AsmrOneViewModel = hiltViewModel(key = "album_listening_progress")
) {
    val account = viewModel.account.collectAsStateWithLifecycle().value
    var work by remember(workId, account) { mutableStateOf<AsmrCloudWork?>(null) }
    LaunchedEffect(workId, account) {
        if (account.authenticated) {
            work = viewModel.loadListeningWork(workId)
            if (work == null && viewModel.account.value == account) onDismiss()
        }
    }

    CloudListeningProgressDialog(
        work = work,
        onDismiss = onDismiss,
        onSave = viewModel::progress,
        onOpenLogin = onOpenLogin.takeIf { account.ready && !account.authenticated },
    )
}

@Composable
internal fun CloudListeningProgressDialog(
    work: AsmrCloudWork?,
    onDismiss: () -> Unit,
    onSave: (AsmrCloudWork, String) -> Unit,
    onOpenLogin: (() -> Unit)? = null,
) {
    val states = AsmrOneAccountRepository.LISTENING_PROGRESS
    val currentIndex = states.indexOf(work?.progress)
    var selectedIndex by remember(work?.id, currentIndex) { mutableIntStateOf(currentIndex) }
    val cancel = FlatDialogAction(appString(R.string.ui_cancel), onDismiss)
    val confirm = if (onOpenLogin != null) {
        FlatDialogAction(appString(R.string.cloud_login_to_site), {
            onDismiss()
            onOpenLogin()
        }, FlatDialogActionTone.Primary)
    } else {
        FlatDialogAction(
            text = appString(R.string.ui_save),
            onClick = {
                if (work != null && selectedIndex >= 0) {
                    onSave(work, states[selectedIndex])
                    onDismiss()
                }
            },
            tone = FlatDialogActionTone.Primary,
            enabled = work != null && selectedIndex >= 0 && selectedIndex != currentIndex,
        )
    }
    FlatActionDialog(
        message = appString(R.string.cloud_listening_status),
        onDismissRequest = onDismiss,
        actions = listOf(cancel, confirm),
    ) {
        if (work != null) {
            val labels = progressLabels()
            CloudSelector(
                value = labels.getOrNull(selectedIndex) ?: appString(R.string.cloud_progress_unmarked),
                options = labels,
                onSelect = { selectedIndex = it },
                modifier = Modifier.fillMaxWidth(),
                selectedIndex = selectedIndex,
            )
        } else if (onOpenLogin == null) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(20.dp), color = AsmrTheme.colorScheme.primary, strokeWidth = 2.dp)
            }
        }
    }
}

internal fun progressLabels() = listOf(
    R.string.cloud_progress_marked,
    R.string.cloud_progress_listening,
    R.string.cloud_progress_listened,
    R.string.cloud_progress_replay,
    R.string.cloud_progress_postponed,
).map { appString(it) }
