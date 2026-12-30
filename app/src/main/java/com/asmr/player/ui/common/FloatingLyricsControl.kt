package com.asmr.player.ui.common

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

internal data class FloatingLyricsControl(
    val checked: Boolean,
    val onCheckedChange: (Boolean) -> Unit
)

@Composable
internal fun rememberFloatingLyricsControl(
    enabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    onPermissionSettingsUnavailable: () -> Unit,
    active: Boolean = true
): FloatingLyricsControl {
    val context = LocalContext.current
    var overlayGranted by remember(context) { mutableStateOf(Settings.canDrawOverlays(context)) }
    if (active) {
        val lifecycleOwner = LocalLifecycleOwner.current
        DisposableEffect(lifecycleOwner, context) {
            val lifecycle = lifecycleOwner.lifecycle
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) overlayGranted = Settings.canDrawOverlays(context)
            }
            lifecycle.addObserver(observer)
            onDispose { lifecycle.removeObserver(observer) }
        }
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        overlayGranted = Settings.canDrawOverlays(context)
        onEnabledChange(overlayGranted)
    }

    return FloatingLyricsControl(checked = enabled && overlayGranted) { checked ->
        overlayGranted = Settings.canDrawOverlays(context)
        onEnabledChange(checked && overlayGranted)
        if (checked && !overlayGranted) {
            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
            runCatching { launcher.launch(intent) }
                .recoverCatching { launcher.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)) }
                .onFailure { onPermissionSettingsUnavailable() }
        }
    }
}
