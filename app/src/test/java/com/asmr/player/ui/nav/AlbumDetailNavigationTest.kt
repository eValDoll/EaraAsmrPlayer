package com.asmr.player.ui.nav

import android.app.Application
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.asmr.player.ui.createEaraComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [28])
class AlbumDetailNavigationTest {
    @get:Rule val compose = createEaraComposeRule()

    @Test
    fun stackedAlbumNavigationCreatesANewEntryForLocalAndOnlineAlbums() {
        lateinit var controller: NavHostController
        compose.setContent {
            controller = rememberNavController()
            NavHost(controller, startDestination = Routes.Library) {
                composable(Routes.Library) {}
                composable(
                    Routes.AlbumDetailByIdPattern,
                    arguments = listOf(
                        navArgument("albumId") { type = NavType.LongType },
                        navArgument("rjCode") { type = NavType.StringType; nullable = true; defaultValue = null },
                        navArgument("initialTab") { type = NavType.StringType; nullable = true; defaultValue = null }
                    )
                ) {}
                composable(
                    Routes.AlbumDetailByRjPattern,
                    arguments = listOf(
                        navArgument("rj") { type = NavType.StringType },
                        navArgument("initialTab") { type = NavType.StringType; nullable = true; defaultValue = null },
                        navArgument("resourceSource") { type = NavType.StringType; nullable = true; defaultValue = null }
                    )
                ) {}
            }
        }

        compose.runOnIdle {
            val navigator = AppNavigator(controller)
            navigator.openAlbumDetail(11L, null)
            val firstLocalEntry = checkNotNull(controller.currentBackStackEntry)
            navigator.openAlbumDetail(22L, null, stacked = true)
            val secondLocalEntry = checkNotNull(controller.currentBackStackEntry)
            assertNotEquals(firstLocalEntry.id, secondLocalEntry.id)
            assertEquals(22L, secondLocalEntry.arguments?.getLong("albumId"))
            assertTrue(controller.popBackStack())
            assertEquals(firstLocalEntry.id, controller.currentBackStackEntry?.id)
            assertEquals(11L, controller.currentBackStackEntry?.arguments?.getLong("albumId"))
            assertTrue(controller.popBackStack())

            navigator.openAlbumDetailByRj("RJ123456", asmrOneWorkId = 123456L)
            val firstOnlineEntry = checkNotNull(controller.currentBackStackEntry)
            navigator.openAlbumDetail(null, "rj654321", asmrOneWorkId = 654321L, stacked = true)
            val secondOnlineEntry = checkNotNull(controller.currentBackStackEntry)
            assertNotEquals(firstOnlineEntry.id, secondOnlineEntry.id)
            assertEquals("RJ654321", secondOnlineEntry.arguments?.getString("rj"))
            assertEquals(654321L, secondOnlineEntry.savedStateHandle.get<Long>(AlbumDetailAsmrOneWorkIdKey))
            assertTrue(controller.popBackStack())
            assertEquals(firstOnlineEntry.id, controller.currentBackStackEntry?.id)
            assertEquals("RJ123456", controller.currentBackStackEntry?.arguments?.getString("rj"))
            assertEquals(123456L, controller.currentBackStackEntry?.savedStateHandle?.get<Long>(AlbumDetailAsmrOneWorkIdKey))
        }
    }
}
