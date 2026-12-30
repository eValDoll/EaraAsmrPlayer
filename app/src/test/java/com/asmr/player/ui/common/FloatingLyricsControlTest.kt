package com.asmr.player.ui.common

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.material3.Switch
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import com.asmr.player.ui.createEaraComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [28])
class FloatingLyricsControlTest {
    @get:Rule val compose = createEaraComposeRule()

    @Test
    fun settingsReturnEnablesSubtitlesOnlyAfterOverlayPermissionIsGranted() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val registry = OverlaySettingsRegistry(context)
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry: ActivityResultRegistry = registry
        }
        val enabled = mutableStateOf(false)
        ShadowSettings.setCanDrawOverlays(false)

        compose.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                val control = rememberFloatingLyricsControl(
                    enabled = enabled.value,
                    onEnabledChange = { enabled.value = it },
                    onPermissionSettingsUnavailable = { error("Unable to launch overlay settings") }
                )
                Switch(
                    checked = control.checked,
                    onCheckedChange = control.onCheckedChange,
                    modifier = Modifier.testTag("floating-subtitles")
                )
            }
        }

        val toggle = compose.onNodeWithTag("floating-subtitles")
        toggle.assertIsOff().performClick()
        compose.runOnIdle {
            val intent = registry.intents.single()
            assertEquals(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, intent.action)
            assertEquals("package:${context.packageName}", intent.dataString)
            registry.returnFromSettings()
        }
        toggle.assertIsOff().performClick()
        compose.runOnIdle {
            ShadowSettings.setCanDrawOverlays(true)
            registry.returnFromSettings()
        }
        toggle.assertIsOn().performClick()
        toggle.assertIsOff().performClick()
        toggle.assertIsOn()
        compose.runOnIdle { assertEquals(2, registry.intents.size) }
    }

    private class OverlaySettingsRegistry(private val context: Context) : ActivityResultRegistry() {
        val intents = mutableListOf<Intent>()
        private var requestCode = 0

        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?
        ) {
            this.requestCode = requestCode
            intents += contract.createIntent(context, input)
        }

        fun returnFromSettings() {
            dispatchResult(requestCode, Activity.RESULT_CANCELED, null)
        }
    }
}
