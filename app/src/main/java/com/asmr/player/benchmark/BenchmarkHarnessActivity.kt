package com.asmr.player.benchmark

import android.os.Bundle
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.media3.common.MediaItem
import com.asmr.player.data.repository.AlbumGroupRepository
import com.asmr.player.data.repository.PlaylistRepository
import com.asmr.player.ui.groups.AlbumGroupDetailContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import com.asmr.player.ui.common.LocalPlayerSheetBackdrop
import com.asmr.player.ui.common.PlayerSheetBackdrop
import com.asmr.player.ui.common.playerSheetBackdrop
import com.asmr.player.ui.common.PlayerListSheet
import com.asmr.player.ui.common.RoundedTopSheet
import com.asmr.player.ui.groups.AlbumGroupPickerScreen
import com.asmr.player.ui.groups.AlbumGroupsScreen
import com.asmr.player.ui.downloads.DownloadsScreen
import com.asmr.player.ui.library.LibraryScreen
import com.asmr.player.ui.player.PlayerViewModel
import com.asmr.player.ui.player.QueueSheetContent
import com.asmr.player.ui.playlists.PlaylistDetailContent
import com.asmr.player.ui.playlists.PlaylistPickerSheet
import com.asmr.player.ui.playlists.PlaylistsScreen
import com.asmr.player.ui.search.SearchScreen
import com.asmr.player.ui.settings.SettingsScreen
import com.asmr.player.ui.common.DiscPlaceholderBitmapCache
import com.asmr.player.ui.theme.AsmrPlayerTheme
import dagger.hilt.android.AndroidEntryPoint
import dagger.Lazy
import javax.inject.Inject
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@AndroidEntryPoint
class BenchmarkHarnessActivity : ComponentActivity() {
    @Inject
    lateinit var benchmarkDataSeeder: Lazy<BenchmarkDataSeeder>

    @Inject
    lateinit var playlistRepository: Lazy<PlaylistRepository>

    @Inject
    lateinit var albumGroupRepository: Lazy<AlbumGroupRepository>

    private var uiState by mutableStateOf<BenchmarkHarnessUiState>(BenchmarkHarnessUiState.Loading)

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scenario = BenchmarkScenario.fromIntent(intent)

        if (scenario == BenchmarkScenario.FlowingBackground) {
            window.attributes = window.attributes.apply { preferredRefreshRate = 120f }
            setContent { FlowingBackgroundBenchmarkScreen() }
            return
        }

        setContent {
            val windowSizeClass = calculateWindowSizeClass(this@BenchmarkHarnessActivity)
            AsmrPlayerTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    val backdrop = remember { PlayerSheetBackdrop() }
                    CompositionLocalProvider(LocalPlayerSheetBackdrop provides backdrop) {
                        Box(modifier = Modifier.fillMaxSize().playerSheetBackdrop(backdrop)) {
                            BenchmarkHarnessRoot(
                                scenario = scenario,
                                windowSizeClass = windowSizeClass,
                                uiState = uiState,
                                playlistRepository = playlistRepository.get(),
                                albumGroupRepository = albumGroupRepository.get()
                            )
                        }
                    }
                }
            }
        }

        if (scenario == BenchmarkScenario.MultilineLyrics || scenario == BenchmarkScenario.FloatingMultilineLyrics) {
            window.attributes = window.attributes.apply { preferredRefreshRate = 120f }
            uiState = BenchmarkHarnessUiState.Ready(BenchmarkSeedSummary())
            return
        }

        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                DiscPlaceholderBitmapCache.preload(
                    resources = applicationContext.resources,
                    darkTheme = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                        Configuration.UI_MODE_NIGHT_YES
                )
            }
            uiState = runCatching {
                BenchmarkHarnessUiState.Ready(benchmarkDataSeeder.get().prepareScenario(scenario))
            }.getOrElse { throwable ->
                BenchmarkHarnessUiState.Error(
                    throwable.stackTraceToString().lineSequence().firstOrNull().orEmpty()
                )
            }
        }
    }
}

@Composable
private fun BenchmarkHarnessRoot(
    scenario: BenchmarkScenario,
    windowSizeClass: WindowSizeClass,
    uiState: BenchmarkHarnessUiState,
    playlistRepository: PlaylistRepository,
    albumGroupRepository: AlbumGroupRepository
) {
    when (uiState) {
        BenchmarkHarnessUiState.Loading -> {
            BenchmarkStatusScreen("benchmark-loading:${scenario.value}")
        }

        is BenchmarkHarnessUiState.Error -> {
            BenchmarkStatusScreen("benchmark-error:${uiState.message}")
        }

        is BenchmarkHarnessUiState.Ready -> {
            val content: @Composable () -> Unit = {
                BenchmarkReadyContent(scenario, windowSizeClass, uiState.seedSummary, playlistRepository, albumGroupRepository)
            }
            if (scenario == BenchmarkScenario.GroupPicker) {
                RoundedTopSheet(onDismissRequest = {}, content = content)
            } else {
                content()
            }
        }
    }
}

@Composable
private fun BenchmarkReadyContent(
    scenario: BenchmarkScenario,
    windowSizeClass: WindowSizeClass,
    seedSummary: BenchmarkSeedSummary,
    playlistRepository: PlaylistRepository,
    albumGroupRepository: AlbumGroupRepository
) {
    Box(modifier = Modifier.fillMaxSize()) {
        BenchmarkScenarioScreen(
            scenario = scenario,
            windowSizeClass = windowSizeClass,
            seedSummary = seedSummary,
            playlistRepository = playlistRepository,
            albumGroupRepository = albumGroupRepository
        )
        Text(
            text = "benchmark-ready:${scenario.value}",
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(8.dp)
                .background(Color.Black.copy(alpha = 0.24f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
            color = Color.White.copy(alpha = 0.72f),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun BenchmarkScenarioScreen(
    scenario: BenchmarkScenario,
    windowSizeClass: WindowSizeClass,
    seedSummary: BenchmarkSeedSummary,
    playlistRepository: PlaylistRepository,
    albumGroupRepository: AlbumGroupRepository
) {
    when (scenario) {
        BenchmarkScenario.FlowingBackground -> FlowingBackgroundBenchmarkScreen()
        BenchmarkScenario.MultilineLyrics -> MultilineLyricsBenchmarkScreen()
        BenchmarkScenario.FloatingMultilineLyrics -> MultilineLyricsBenchmarkScreen(floating = true)

        BenchmarkScenario.LibraryAlbums,
        BenchmarkScenario.LibraryTracks,
        BenchmarkScenario.PerformancePlayback -> {
            LibraryScreen(
                windowSizeClass = windowSizeClass,
                onAlbumClick = {},
                onPlayTracks = { _, _, _ -> },
                onOpenPlaylistPicker = { _ -> },
                onOpenGroupPicker = {},
                onOpenFilterScreen = {}
            )
        }

        BenchmarkScenario.SearchNetwork -> {
            SearchScreen(
                windowSizeClass = windowSizeClass,
                onAlbumClick = { _, _, _, _ -> }
            )
        }

        BenchmarkScenario.FavoritesDetail -> {
            val items by playlistRepository
                .observePlaylistItemsWithSubtitles(seedSummary.favoritesPlaylistId)
                .collectAsStateWithLifecycle(initialValue = emptyList())
            PlaylistDetailContent(
                windowSizeClass = windowSizeClass,
                title = PlaylistRepository.PLAYLIST_FAVORITES,
                items = items,
                onPlayAll = { _, _ -> },
                onResumeAll = { _, _, _ -> },
                onRemoveItem = {},
                onMoveItemToTop = {},
                onMoveItemToBottom = {},
                onSaveManualOrder = {}
            )
        }

        BenchmarkScenario.PlaylistsList -> {
            PlaylistsScreen(
                windowSizeClass = windowSizeClass,
                onPlaylistClick = {}
            )
        }

        BenchmarkScenario.PlaylistDetail -> {
            val items by playlistRepository
                .observePlaylistItemsWithSubtitles(seedSummary.detailPlaylistId)
                .collectAsStateWithLifecycle(initialValue = emptyList())
            PlaylistDetailContent(
                windowSizeClass = windowSizeClass,
                title = seedSummary.detailPlaylistName,
                items = items,
                onPlayAll = { _, _ -> },
                onResumeAll = { _, _, _ -> },
                onRemoveItem = {},
                onMoveItemToTop = {},
                onMoveItemToBottom = {},
                onSaveManualOrder = {}
            )
        }

        BenchmarkScenario.PlaylistPicker -> {
            PlaylistPickerSheet(
                windowSizeClass = windowSizeClass,
                items = listOf(
                    MediaItem.Builder()
                        .setMediaId(seedSummary.sampleMediaId)
                        .setUri(seedSummary.sampleUri)
                        .setMediaMetadata(
                            androidx.media3.common.MediaMetadata.Builder()
                                .setTitle(seedSummary.sampleTitle)
                                .setArtist(seedSummary.sampleArtist)
                                .build()
                        )
                        .build()
                ),
                onDismissRequest = {}
            )
        }

        BenchmarkScenario.DownloadsList, BenchmarkScenario.TranslationTasks -> {
            DownloadsScreen(windowSizeClass = windowSizeClass)
        }

        BenchmarkScenario.GroupsList -> {
            AlbumGroupsScreen(
                windowSizeClass = windowSizeClass,
                onGroupClick = {}
            )
        }

        BenchmarkScenario.GroupDetail -> {
            val tracks by albumGroupRepository
                .observeGroupTracks(seedSummary.detailGroupId)
                .collectAsStateWithLifecycle(initialValue = emptyList())
            AlbumGroupDetailContent(
                windowSizeClass = windowSizeClass,
                title = seedSummary.detailGroupName,
                tracks = tracks,
                onPlayMediaItems = { _, _ -> },
                onRemoveTrack = {},
                onRemoveAlbum = {},
                onMoveTrackToTop = { _, _ -> },
                onMoveTrackToBottom = { _, _ -> },
                onSaveAlbumTrackOrder = { _, _ -> }
            )
        }

        BenchmarkScenario.GroupPicker -> {
            AlbumGroupPickerScreen(
                windowSizeClass = windowSizeClass,
                albumId = seedSummary.sampleAlbumId,
                onBack = {},
                embeddedInDialog = true
            )
        }

        BenchmarkScenario.Queue -> {
            val playerViewModel: PlayerViewModel = hiltViewModel()
            PlayerListSheet(onDismissRequest = {}) { dismiss ->
                QueueSheetContent(
                    viewModel = playerViewModel,
                    onDismiss = dismiss
                )
            }
        }

        BenchmarkScenario.Settings -> {
            SettingsScreen(windowSizeClass = windowSizeClass)
        }
    }
}

@Composable
private fun BenchmarkStatusScreen(
    label: String
) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

private sealed interface BenchmarkHarnessUiState {
    data object Loading : BenchmarkHarnessUiState
    data class Ready(val seedSummary: BenchmarkSeedSummary) : BenchmarkHarnessUiState
    data class Error(val message: String) : BenchmarkHarnessUiState
}
