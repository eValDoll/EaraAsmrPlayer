package com.asmr.player.ui.nav

import android.net.Uri
import androidx.navigation.NavHostController
import java.net.URLEncoder

internal const val AlbumDetailAsmrOneWorkIdKey = "album_detail_asmr_one_work_id"

object Routes {
    const val Library = "library"
    const val Search = "search"
    const val SearchAssist = "search_assist"
    const val SearchAssistPattern = "search_assist?keyword={keyword}"
    const val HotListening = "hot_listening"

    const val AlbumDetailByIdPattern = "album_detail/{albumId}?rjCode={rjCode}&initialTab={initialTab}"

    const val AlbumDetailByRjPattern = "album_detail_rj/{rj}?initialTab={initialTab}&resourceSource={resourceSource}"
    fun searchAssist(keyword: String = ""): String {
        val normalized = keyword.trim()
        if (normalized.isBlank()) return SearchAssist
        val encoded = Uri.encode(normalized)
        return "search_assist?keyword=$encoded"
    }

    fun albumDetailByRj(rj: String, initialTab: String? = null, resourceSource: String? = null): String {
        val encoded = URLEncoder.encode(rj, "UTF-8")
        return buildString {
            append("album_detail_rj/")
            append(encoded)
            if (!initialTab.isNullOrBlank()) {
                append("?initialTab=")
                append(URLEncoder.encode(initialTab, "UTF-8"))
            }
            if (!resourceSource.isNullOrBlank()) {
                append(if (initialTab.isNullOrBlank()) "?" else "&")
                append("resourceSource=")
                append(URLEncoder.encode(resourceSource, "UTF-8"))
            }
        }
    }
}

internal fun resolveAlbumDetailPopUpToRoute(currentRoute: String?): String {
    return when (currentRoute) {
        Routes.SearchAssistPattern -> Routes.Search
        Routes.SearchAssist -> Routes.Search
        Routes.Search -> Routes.Search
        Routes.Library -> Routes.Library
        Routes.HotListening -> Routes.HotListening
        else -> currentRoute ?: Routes.Library
    }
}

class AppNavigator(
    private val navController: NavHostController,
    private val scheduleAlbumDetailNavigation: (() -> Unit) -> Unit = { navigation -> navigation() }
) {
    fun openAlbumDetail(
        albumId: Long?,
        rj: String?,
        preferDlsitePlay: Boolean = false,
        resourceSource: String? = null,
        asmrOneWorkId: Long? = null,
    ) {
        val normalizedRj = rj?.trim().orEmpty()
        if (normalizedRj.isNotBlank()) {
            openAlbumDetailByRj(normalizedRj, preferDlsitePlay, resourceSource, asmrOneWorkId)
            return
        }
        val id = albumId ?: 0L
        if (id <= 0L) return
        val route = buildString {
            append("album_detail/")
            append(id)
            if (preferDlsitePlay) append("?initialTab=dlsitePlay")
        }
        scheduleAlbumDetailNavigation {
            val currentRoute = navController.currentBackStackEntry?.destination?.route
            val popToRoute = resolveAlbumDetailPopUpToRoute(currentRoute)
            navController.navigate(route) {
                launchSingleTop = true
                restoreState = false
                popUpTo(popToRoute) { inclusive = false; saveState = true }
            }
        }
    }

    fun openAlbumDetailByRj(
        rj: String,
        preferDlsitePlay: Boolean = false,
        resourceSource: String? = null,
        asmrOneWorkId: Long? = null,
    ) {
        val normalized = rj.trim().uppercase()
        if (normalized.isBlank()) return
        val route = Routes.albumDetailByRj(
            normalized,
            initialTab = if (preferDlsitePlay) "dlsitePlay" else null,
            resourceSource = resourceSource
        )
        scheduleAlbumDetailNavigation {
            val currentRoute = navController.currentBackStackEntry?.destination?.route
            val popToRoute = resolveAlbumDetailPopUpToRoute(currentRoute)
            navController.navigate(route) {
                launchSingleTop = true
                restoreState = false
                popUpTo(popToRoute) { inclusive = false; saveState = true }
            }
            navController.currentBackStackEntry?.savedStateHandle
                ?.set(AlbumDetailAsmrOneWorkIdKey, asmrOneWorkId)
        }
    }

    fun openAlbumDetailByRjStacked(rj: String) {
        val normalized = rj.trim().uppercase()
        if (normalized.isBlank()) return
        val route = Routes.albumDetailByRj(normalized)
        scheduleAlbumDetailNavigation {
            navController.navigate(route) {
                launchSingleTop = false
                restoreState = false
            }
        }
    }
}
