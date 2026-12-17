package com.asmr.player.ui.player

import com.asmr.player.i18n.appString
import com.asmr.player.R

import android.content.Context

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.net.Uri
import com.asmr.player.data.lyrics.ManualLyricsSourceRepository
import com.asmr.player.data.lyrics.lyricsTargetContextFromMediaItem
import com.asmr.player.playback.PlaybackSnapshot
import com.asmr.player.playback.MediaItemFactory
import com.asmr.player.playback.PlayerConnection
import com.asmr.player.playback.sourcePlaylistId
import com.asmr.player.playback.withSourcePlaylist
import com.asmr.player.domain.model.Album
import com.asmr.player.domain.model.Track
import com.asmr.player.data.local.db.dao.TrackDao
import com.asmr.player.data.settings.SettingsRepository
import com.asmr.player.listentogether.ListenTogetherIdentityResolver
import com.asmr.player.listentogether.ListenTogetherPresenceResponse
import com.asmr.player.listentogether.ListenTogetherRepository
import com.asmr.player.listentogether.ListenTogetherStatus
import com.asmr.player.listentogether.ListenTogetherTrackIdentity
import com.asmr.player.listentogether.ListenTogetherUiState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.asmr.player.data.local.db.entities.PlaylistItemEntity
import com.asmr.player.data.local.db.entities.titleForDisplay
import androidx.core.net.toUri
import androidx.media3.common.Player
import android.os.Bundle
import java.io.File

import com.asmr.player.data.repository.PlaylistRepository
import com.asmr.player.data.repository.PlaylistMediaItemMapper
import com.asmr.player.data.repository.TrackSliceRepository
import com.asmr.player.data.repository.SliceOverlapException
import com.asmr.player.data.settings.EqualizerSettings
import com.asmr.player.data.settings.AsmrPreset
import com.asmr.player.playback.SlicePlaybackController
import com.asmr.player.playback.AppVolume

import com.asmr.player.util.MessageManager
import kotlin.math.roundToLong
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import com.asmr.player.domain.model.Slice
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val LISTEN_TOGETHER_POLL_INTERVAL_MS = 60_000L
private const val LISTEN_TOGETHER_MIN_POLL_INTERVAL_MS = 5_000L

private data class PlaylistPlaybackTarget(
    val playlistId: Long,
    val mediaId: String,
    val playWhenReady: Boolean,
)

internal fun resolveListenTogetherHeartbeatDelayMs(response: ListenTogetherPresenceResponse?): Long {
    val requestedInterval = response?.heartbeatIntervalMs
        ?.takeIf { it > 0L }
        ?: LISTEN_TOGETHER_POLL_INTERVAL_MS
    val boundedInterval = requestedInterval.coerceIn(
        LISTEN_TOGETHER_MIN_POLL_INTERVAL_MS,
        LISTEN_TOGETHER_POLL_INTERVAL_MS
    )
    val expiryBound = response?.expiresInMs
        ?.takeIf { it > 0L }
        ?.let { (it * 2L / 3L).coerceIn(LISTEN_TOGETHER_MIN_POLL_INTERVAL_MS, LISTEN_TOGETHER_POLL_INTERVAL_MS) }
    return expiryBound?.let { minOf(boundedInterval, it) } ?: boundedInterval
}

@HiltViewModel
@OptIn(FlowPreview::class)
class PlayerViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val playerConnection: PlayerConnection,
    private val settingsRepository: SettingsRepository,
    private val playlistRepository: PlaylistRepository,
    private val trackDao: TrackDao,
    private val trackSliceRepository: TrackSliceRepository,
    private val slicePlaybackController: SlicePlaybackController,
    private val manualLyricsSourceRepository: ManualLyricsSourceRepository,
    private val listenTogetherIdentityResolver: ListenTogetherIdentityResolver,
    private val listenTogetherRepository: ListenTogetherRepository,
    private val messageManager: MessageManager
) : ViewModel() {
    private val playlistPlaybackTarget = MutableStateFlow<PlaylistPlaybackTarget?>(null)
    private var playlistPlaybackTargetResetJob: Job? = null
    private var playlistQueuePreparationJob: Job? = null
    private var playbackRequestVersion = 0L

    val playback: StateFlow<PlaybackSnapshot> = playerConnection.snapshot
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlaybackSnapshot())

    val playlistPlayback: StateFlow<PlaybackSnapshot> = combine(
        playerConnection.snapshot,
        playlistPlaybackTarget,
    ) { snapshot, target ->
        if (
            target != null &&
            snapshot.currentMediaItem?.mediaId == target.mediaId &&
            snapshot.currentMediaItem.sourcePlaylistId() == target.playlistId
        ) snapshot.copy(playWhenReady = target.playWhenReady) else snapshot
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlaybackSnapshot())

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val resolvedDurationMs: StateFlow<Long> = playback
        .map { it.currentMediaItem to it.durationMs.coerceAtLeast(0L) }
        .distinctUntilChanged { old, new ->
            old.first?.mediaId == new.first?.mediaId && old.second == new.second
        }
        .flatMapLatest { (item, durationMs) ->
            flow { emit(resolveDurationMs(item, durationMs)) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    val queue: StateFlow<List<MediaItem>> = playerConnection.queue
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val sleepTimerEndAtMs: StateFlow<Long> = settingsRepository.sleepTimerEndAtMs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    val sleepTimerLastDurationMin: StateFlow<Int> = settingsRepository.sleepTimerLastDurationMin
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 30)

    val appVolumePercent: StateFlow<Int> = playerConnection.appVolumePercent
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppVolume.DefaultPercent)

    private val _sessionEqualizer = MutableStateFlow<EqualizerSettings?>(null)
    val sessionEqualizer: StateFlow<EqualizerSettings> = combine(
        settingsRepository.equalizerSettings,
        _sessionEqualizer
    ) { global, session ->
        session ?: global
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EqualizerSettings())

    val customPresets: StateFlow<List<AsmrPreset>> = settingsRepository.customEqualizerPresets
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _listenTogetherUiState = MutableStateFlow(
        ListenTogetherUiState(
            backendConfigured = listenTogetherRepository.isBackendConfigured,
            status = if (listenTogetherRepository.isBackendConfigured) {
                ListenTogetherStatus.Preparing
            } else {
                ListenTogetherStatus.BackendUnavailable
            }
        )
    )
    val listenTogetherUiState: StateFlow<ListenTogetherUiState> = _listenTogetherUiState

    private var listenTogetherSyncJob: Job? = null
    private var activeListenTogetherIdentity: ListenTogetherTrackIdentity? = null
    private var listenTogetherLastFailedMediaId: String? = null

    fun setSleepTimerMinutes(minutes: Int) {
        if (minutes <= 0) {
            cancelSleepTimer()
            return
        }
        val endAtMs = System.currentTimeMillis() + minutes.toLong() * 60_000L
        val endAtText = formatSleepTimerEndTime(endAtMs)
        viewModelScope.launch {
            settingsRepository.setSleepTimerLastDurationMin(minutes)
            settingsRepository.setSleepTimerEndAtMs(endAtMs)
            messageManager.showSuccess(appString(R.string.ui_setup_successful_is_expected_to_pause_playback, endAtText))
        }
    }

    fun cancelSleepTimer() {
        viewModelScope.launch {
            settingsRepository.clearSleepTimer()
        }
    }

    private fun formatSleepTimerEndTime(endAtMs: Long): String {
        return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(endAtMs))
    }

    private val tempStartMs = MutableStateFlow<Long?>(null)
    private val selectedSliceId = MutableStateFlow<Long?>(null)
    private val editDrag = MutableStateFlow(SliceEditDrag.None)

    private val _sliceUiEvents = MutableSharedFlow<SliceUiEvent>(extraBufferCapacity = 8)
    val sliceUiEvents: SharedFlow<SliceUiEvent> = _sliceUiEvents.asSharedFlow()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val trackMediaIdFlow = playback
        .map { it.currentMediaItem?.mediaId?.takeIf { id -> id.isNotBlank() } }
        .distinctUntilChanged()
        .onEach {
            tempStartMs.value = null
            selectedSliceId.value = null
            editDrag.value = SliceEditDrag.None
            slicePlaybackController.setUserScrubbing(false)
            slicePlaybackController.clearPreview()
        }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val slicesForCurrentTrack = trackMediaIdFlow.flatMapLatest { mediaId ->
        if (mediaId == null) flowOf(emptyList()) else trackSliceRepository.observeSlices(mediaId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val baseSliceUiState: StateFlow<SliceUiState> = combine(
        trackMediaIdFlow,
        slicesForCurrentTrack,
        tempStartMs,
        slicePlaybackController.sliceModeEnabled,
        selectedSliceId
    ) { mediaId, slices, tempStart, enabled, selectedId ->
        SliceUiState(
            trackMediaId = mediaId,
            slices = slices,
            tempStartMs = tempStart,
            sliceModeEnabled = enabled,
            selectedSliceId = selectedId
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SliceUiState())

    val sliceUiState: StateFlow<SliceUiState> = combine(
        baseSliceUiState,
        editDrag,
        slicePlaybackController.userScrubbing
    ) { base, drag, scrubbing ->
        base.copy(editDrag = drag, userScrubbing = scrubbing)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SliceUiState())

    init {
        playerConnection.resumeAfterAppOpen()
        viewModelScope.launch {
            _sessionEqualizer
                .filterNotNull()
                .distinctUntilChanged()
                .debounce(60)
                .collect { settings ->
                    settingsRepository.updateEqualizerSettings(settings)
                    val bundle = Bundle().apply {
                        putBoolean("enabled", settings.enabled)
                        putIntArray("levels", settings.bandLevels.toIntArray())
                        putInt("virtualizer", settings.virtualizerStrength)
                        putFloat("balance", settings.balance)
                        putString("preset", settings.presetName)
                        putFloat("gain", settings.originalGain)
                        putBoolean("reverbEnabled", settings.reverbEnabled)
                        putString("reverbPreset", settings.reverbPreset)
                        putInt("reverbWet", settings.reverbWet)
                        putBoolean("stereoEnabled", settings.stereoEnabled)
                        putBoolean("orbitEnabled", settings.orbitEnabled)
                        putFloat("orbitSpeed", settings.orbitSpeed)
                        putFloat("orbitDistance", settings.orbitDistance)
                        putFloat("orbitAzimuthDeg", settings.orbitAzimuthDeg)
                        putBoolean("channelEnabled", settings.channelEnabled)
                        putInt("channelMode", settings.channelMode)
                        putBoolean("volumeThresholdEnabled", settings.volumeThresholdEnabled)
                        putInt("volumeThresholdMode", settings.volumeThresholdMode)
                        putFloat("volumeThresholdMinDb", settings.volumeThresholdMinDb)
                        putFloat("volumeThresholdMaxDb", settings.volumeThresholdMaxDb)
                        putFloat("volumeLoudnessTargetDb", settings.volumeLoudnessTargetDb)
                        putBoolean("sceneEffectEnabled", settings.sceneEffectEnabled)
                        putString("sceneEffectPresetId", settings.sceneEffectPresetId)
                        putInt("sceneEffectAmount", settings.sceneEffectAmount)
                    }
                    playerConnection.sendCustomCommand("UPDATE_SESSION_EQ", bundle)
                }
        }

        viewModelScope.launch {
            playback
                .map { it.currentMediaItem }
                .distinctUntilChanged { old, new -> old?.mediaId == new?.mediaId }
                .collect { item ->
                    handleListenTogetherState(
                        mediaId = item?.mediaId?.takeIf { id -> id.isNotBlank() },
                        item = item
                    )
                }
        }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val isFavorite: StateFlow<Boolean> = playback
        .map { it.currentMediaItem?.mediaId }
        .flatMapLatest { mediaId ->
            if (mediaId == null) kotlinx.coroutines.flow.flowOf(false)
            else playlistRepository.observeIsFavorite(mediaId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun toggleFavorite() {
        val item = playback.value.currentMediaItem ?: return
        val mediaId = item.mediaId
        viewModelScope.launch {
            val favId = playlistRepository.getOrCreateFavoritesPlaylistId()
            if (isFavorite.value) {
                playlistRepository.removeItemFromPlaylist(favId, mediaId)
                messageManager.showInfo(appString(R.string.ui_canceled_favorites))
            } else {
                playlistRepository.addItemToPlaylist(favId, item)
                messageManager.showSuccess(appString(R.string.ui_added_to_my_favorites))
            }
        }
    }

    fun setAppVolumePercent(percent: Int) {
        playerConnection.setAppVolumePercent(percent)
    }

    fun adjustAppVolumePercent(deltaPercent: Int) {
        playerConnection.adjustAppVolumePercent(deltaPercent)
    }

    fun showOnlineTagManageUnsupported() {
        messageManager.showInfo(appString(R.string.ui_online_audio_does_not_currently_support_tag_management))
    }

    fun bindManualLyrics(uri: String, onSuccess: () -> Unit = {}) {
        val item = playback.value.currentMediaItem ?: return
        val target = lyricsTargetContextFromMediaItem(item) ?: return
        val trimmed = uri.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch {
            runCatching {
                manualLyricsSourceRepository.upsert(target, trimmed)
                playerConnection.requestLyricsReload()
            }.onSuccess {
                messageManager.showSuccess(appString(R.string.ui_lyrics_added))
                onSuccess()
            }.onFailure {
                messageManager.showError(appString(R.string.ui_failed_to_add_lyrics))
            }
        }
    }

    fun adjustManualLyricsOffset(deltaMs: Long) {
        val target = lyricsTargetContextFromMediaItem(playback.value.currentMediaItem) ?: return
        viewModelScope.launch {
            val existing = manualLyricsSourceRepository.findBestMatch(target) ?: return@launch
            manualLyricsSourceRepository.updateOffset(target, existing.offsetMs + deltaMs)
            playerConnection.requestLyricsReload()
        }
    }

    fun resetManualLyricsOffset() {
        val target = lyricsTargetContextFromMediaItem(playback.value.currentMediaItem) ?: return
        viewModelScope.launch {
            manualLyricsSourceRepository.updateOffset(target, 0L)
            playerConnection.requestLyricsReload()
        }
    }

    fun clearManualLyrics(onSuccess: () -> Unit = {}) {
        val target = lyricsTargetContextFromMediaItem(playback.value.currentMediaItem) ?: return
        viewModelScope.launch {
            if (manualLyricsSourceRepository.clear(target)) {
                playerConnection.requestLyricsReload()
                messageManager.showInfo(appString(R.string.ui_manual_lyrics_removed))
                onSuccess()
            }
        }
    }

    fun showUnsupportedLyricsFileMessage() {
        messageManager.showInfo(appString(R.string.ui_only_supports_lrc_srt_vtt_lyric_files))
    }

    fun addTrackToQueue(album: Album, track: Track): Boolean {
        val item = MediaItemFactory.fromTrack(album, track)
        val summary = playerConnection.addMediaItems(listOf(item))
        showQueueAddSummary(summary)
        return summary.addedCount > 0
    }

    fun addMediaItemsToQueue(items: List<MediaItem>) {
        showQueueAddSummary(playerConnection.addMediaItems(items))
    }

    private fun showQueueAddSummary(summary: com.asmr.player.playback.QueueAddSummary) {
        when {
            summary.addedCount > 0 && summary.skippedCount > 0 ->
                messageManager.showSuccess(appString(R.string.ui_queued_items_skipped_items, summary.addedCount, summary.skippedCount))
            summary.addedCount > 0 ->
                messageManager.showSuccess(appString(R.string.ui_items_have_been_added_to_the_play_queue, summary.addedCount))
            summary.totalCount > 0 ->
                messageManager.showInfo(appString(R.string.ui_the_selected_item_is_already_in_the_play))
            else -> Unit
        }
    }

    fun play() {
        beginPlaybackRequest()
        playerConnection.play()
    }
    fun pause() {
        beginPlaybackRequest()
        playerConnection.pause()
    }
    fun seekTo(positionMs: Long) = playerConnection.seekTo(positionMs)
    fun seekForward10s() = playerConnection.seekBy(10_000L)
    fun next() {
        beginPlaybackRequest()
        playerConnection.skipToNext()
    }
    fun previous() {
        beginPlaybackRequest()
        playerConnection.skipToPrevious()
    }
    fun playQueueIndex(index: Int) {
        beginPlaybackRequest()
        playerConnection.seekToQueueIndex(index)
    }
    fun removeFromQueue(index: Int) = playerConnection.removeMediaItem(index)
    fun removeAlbumFromQueue(albumId: Long, mediaIds: Set<String>) =
        playerConnection.removeMediaItemsForAlbum(albumId, mediaIds)
    fun setPlaybackSpeed(speed: Float) = playerConnection.setPlaybackSpeed(speed)
    fun setPlaybackPitch(pitch: Float) = playerConnection.setPlaybackPitch(pitch)
    fun setPlaybackParameters(speed: Float, pitch: Float) = playerConnection.setPlaybackParameters(speed, pitch)
    fun setUserScrubbing(scrubbing: Boolean) {
        slicePlaybackController.setUserScrubbing(scrubbing)
    }

    fun toggleSliceMode() {
        val enabled = slicePlaybackController.sliceModeEnabled.value
        if (!enabled) {
            slicePlaybackController.setSliceModeEnabled(true)
            messageManager.showInfo(appString(R.string.ui_play_only_slices_is_on))
        } else {
            slicePlaybackController.setSliceModeEnabled(false)
            messageManager.showInfo(appString(R.string.ui_play_only_slices_is_off))
        }
    }

    fun playSlicePreview(slice: Slice) {
        slicePlaybackController.startPreview(slice)
        seekTo(slice.startMs)
        play()
    }

    fun selectSlice(sliceId: Long?) {
        selectedSliceId.value = sliceId
        editDrag.value = SliceEditDrag.None
    }

    fun deleteSlice(sliceId: Long) {
        viewModelScope.launch {
            runCatching { trackSliceRepository.deleteSlice(sliceId) }
                .onSuccess {
                    if (selectedSliceId.value == sliceId) {
                        selectedSliceId.value = null
                        editDrag.value = SliceEditDrag.None
                    }
                    messageManager.showInfo(appString(R.string.ui_slice_deleted))
                }
                .onFailure { messageManager.showError(appString(R.string.ui_failed_to_delete_slice)) }
        }
    }

    fun clearSlicesForCurrentTrack() {
        val mediaId = sliceUiState.value.trackMediaId ?: return
        viewModelScope.launch {
            runCatching { trackSliceRepository.clearTrack(mediaId) }
                .onSuccess {
                    selectedSliceId.value = null
                    editDrag.value = SliceEditDrag.None
                    tempStartMs.value = null
                    messageManager.showInfo(appString(R.string.ui_slice_cleared))
                }
                .onFailure { messageManager.showError(appString(R.string.ui_failed_to_clear_slices)) }
        }
    }

    fun updateSliceRange(sliceId: Long, startMs: Long, endMs: Long, durationMs: Long) {
        val safeDuration = durationMs.coerceAtLeast(0L)
        val start = startMs.coerceIn(0L, safeDuration.takeIf { it > 0 } ?: Long.MAX_VALUE)
        val end = endMs.coerceIn(0L, safeDuration.takeIf { it > 0 } ?: Long.MAX_VALUE)
        if (end <= start) {
            messageManager.showInfo(appString(R.string.ui_end_time_cannot_be_earlier_than_start_time))
            return
        }
        viewModelScope.launch {
            runCatching { trackSliceRepository.updateSliceRange(sliceId, start, end) }
                .onFailure { e ->
                    if (e is SliceOverlapException) {
                        messageManager.showInfo(appString(R.string.ui_the_slice_overlaps_an_existing_slice))
                    } else {
                        messageManager.showError(appString(R.string.ui_failed_to_update_slice))
                    }
                }
        }
    }

    fun onCutPressed(durationMs: Long) {
        val mediaId = sliceUiState.value.trackMediaId ?: run {
            messageManager.showInfo(appString(R.string.ui_there_are_currently_no_tracks_to_play))
            return
        }
        if (durationMs <= 0L) {
            messageManager.showInfo(appString(R.string.ui_unable_to_get_duration))
            return
        }
        val pos = playback.value.positionMs.coerceAtLeast(0L)
        val start = tempStartMs.value
        val existing = sliceUiState.value.slices
        if (start == null) {
            val clamped = pos.coerceIn(0L, durationMs)
            val hit = existing.any { s -> clamped >= s.startMs && clamped < s.endMs }
            if (hit) {
                _sliceUiEvents.tryEmit(SliceUiEvent.CutInvalidRange)
                messageManager.showInfo(appString(R.string.ui_the_starting_point_falls_within_an_existing_slice))
                return
            }
            tempStartMs.value = clamped
            _sliceUiEvents.tryEmit(SliceUiEvent.CutStartMarked)
            messageManager.showInfo(appString(R.string.ui_starting_point_marked))
            return
        }
        val end = pos.coerceIn(0L, durationMs)
        if (end <= start) {
            _sliceUiEvents.tryEmit(SliceUiEvent.CutInvalidRange)
            messageManager.showInfo(appString(R.string.ui_end_time_cannot_be_earlier_than_start_time))
            return
        }
        val overlap = existing.any { s -> start < s.endMs && end > s.startMs }
        if (overlap) {
            _sliceUiEvents.tryEmit(SliceUiEvent.CutInvalidRange)
            messageManager.showInfo(appString(R.string.ui_the_slice_overlaps_an_existing_slice))
            return
        }
        viewModelScope.launch {
            runCatching {
                trackSliceRepository.appendSlice(trackMediaId = mediaId, startMs = start, endMs = end)
            }.onSuccess {
                tempStartMs.value = null
                _sliceUiEvents.tryEmit(SliceUiEvent.CutSliceCreated)
                messageManager.showSuccess(appString(R.string.ui_slice_created))
            }.onFailure {
                if (it is SliceOverlapException) {
                    _sliceUiEvents.tryEmit(SliceUiEvent.CutInvalidRange)
                    messageManager.showInfo(appString(R.string.ui_the_slice_overlaps_an_existing_slice))
                } else {
                    messageManager.showError(appString(R.string.ui_failed_to_create_slice))
                }
            }
        }
    }

    fun updateSessionEqualizer(settings: EqualizerSettings) {
        _sessionEqualizer.value = settings
    }

    fun saveCustomPreset(name: String, settings: EqualizerSettings) {
        viewModelScope.launch {
            settingsRepository.saveCustomPreset(
                AsmrPreset(
                    name = name,
                    bandLevels = settings.bandLevels,
                    virtualizerStrength = settings.virtualizerStrength
                )
            )
            updateSessionEqualizer(settings.copy(presetName = name))
        }
    }

    fun deleteCustomPreset(preset: AsmrPreset) {
        viewModelScope.launch { settingsRepository.deleteCustomPreset(preset.name) }
    }

    fun cyclePlayMode() {
        val snap = playback.value
        val currentMode = when {
            snap.shuffleEnabled -> 2
            snap.repeatMode == Player.REPEAT_MODE_ONE -> 1
            else -> 0
        }
        val nextMode = when (currentMode) {
            0 -> 1
            1 -> 2
            else -> 0
        }
        val modeText = when (nextMode) {
            1 -> {
                playerConnection.setRepeatMode(Player.REPEAT_MODE_ONE)
                playerConnection.setShuffleEnabled(false)
                appString(R.string.ui_single_loop)
            }
            2 -> {
                playerConnection.setRepeatMode(Player.REPEAT_MODE_ALL)
                playerConnection.setShuffleEnabled(true)
                appString(R.string.ui_shuffle)
            }
            else -> {
                playerConnection.setRepeatMode(Player.REPEAT_MODE_ALL)
                playerConnection.setShuffleEnabled(false)
                appString(R.string.ui_list_loop)
            }
        }
        messageManager.showInfo(appString(R.string.ui_play_mode_2a61bc, modeText))
        viewModelScope.launch { settingsRepository.setPlayMode(nextMode) }
    }

    fun playTracks(album: Album, tracks: List<Track>, startTrack: Track) {
        playTracks(album = album, tracks = tracks, startTrack = startTrack, startPositionMs = 0L)
    }

    suspend fun playTracksPrepared(album: Album, tracks: List<Track>, startTrack: Track): Boolean {
        return playTracksPrepared(
            album = album,
            tracks = tracks,
            startTrack = startTrack,
            startPositionMs = 0L
        )
    }

    fun playAlbumResume(album: Album, resumeMediaId: String?, startPositionMs: Long) {
        val requestVersion = beginPlaybackRequest()
        viewModelScope.launch {
            val trackEntities = runCatching { trackDao.getTracksForAlbumOnce(album.id) }.getOrNull().orEmpty()
            if (requestVersion != playbackRequestVersion) return@launch
            val allTracks = trackEntities.map {
                Track(
                    id = it.id,
                    albumId = it.albumId,
                    title = it.titleForDisplay,
                    path = it.path,
                    duration = it.duration,
                    group = it.group,
                    lyricsRelativePathNoExt = ""
                )
            }
            if (allTracks.isEmpty()) {
                messageManager.showError(appString(R.string.ui_no_playable_audio_track_found))
                return@launch
            }
            val resumeId = resumeMediaId?.trim().orEmpty().ifBlank { null }
            val folderKey = resumeId?.let { deriveParentKeyOrNull(it) }

            val scopedTracks = if (folderKey != null) {
                allTracks.filter { t -> deriveParentKeyOrNull(t.path) == folderKey }.takeIf { it.isNotEmpty() } ?: allTracks
            } else {
                allTracks
            }

            val startTrack =
                resumeId?.let { mid -> scopedTracks.firstOrNull { it.path == mid } }
                    ?: resumeId?.let { mid -> allTracks.firstOrNull { it.path == mid } }?.takeIf { it in scopedTracks }
                    ?: scopedTracks.first()

            playTracks(album = album, tracks = scopedTracks, startTrack = startTrack, startPositionMs = startPositionMs)
        }
    }

    private fun deriveParentKeyOrNull(raw: String): String? {
        val input = raw.trim()
        if (input.isBlank()) return null

        val normalized = input.replace('\\', '/')
        val isUriLike = normalized.contains("://") ||
            normalized.startsWith("content://", ignoreCase = true) ||
            normalized.startsWith("file://", ignoreCase = true) ||
            normalized.startsWith("http://", ignoreCase = true) ||
            normalized.startsWith("https://", ignoreCase = true)

        return if (isUriLike) {
            runCatching {
                val uri = Uri.parse(normalized)
                val scheme = uri.scheme?.trim().orEmpty()
                val path = uri.path?.trim().orEmpty()
                val parent = path.substringBeforeLast('/', "").trim().trimEnd('/')
                if (scheme.isBlank() || parent.isBlank()) return null
                val authority = uri.encodedAuthority?.trim().orEmpty()
                buildString {
                    append(scheme.lowercase())
                    append("://")
                    if (authority.isNotBlank()) append(authority)
                    append(parent)
                }.trimEnd('/').lowercase()
            }.getOrNull()
        } else {
            runCatching {
                val parent = File(input).parent?.trim().orEmpty()
                parent.takeIf { it.isNotBlank() }
                    ?.replace('\\', '/')
                    ?.trimEnd('/')
                    ?.lowercase()
            }.getOrNull()
        }
    }

    fun playTracks(album: Album, tracks: List<Track>, startTrack: Track, startPositionMs: Long) {
        beginPlaybackRequest()
        if (playerConnection.getControllerOrNull() == null) {
            messageManager.showError(appString(R.string.ui_player_not_connected))
            return
        }
        val items = tracks.map { MediaItemFactory.fromTrack(album, it) }
        val index = tracks.indexOfFirst { it.path == startTrack.path }.coerceAtLeast(0)
        playerConnection.setQueue(items = items, startIndex = index, startPositionMs = startPositionMs, playWhenReady = true)
    }

    suspend fun playTracksPrepared(
        album: Album,
        tracks: List<Track>,
        startTrack: Track,
        startPositionMs: Long
    ): Boolean {
        val requestVersion = beginPlaybackRequest()
        if (playerConnection.getControllerOrNull() == null) {
            messageManager.showError(appString(R.string.ui_player_not_connected))
            return false
        }
        val (items, index) = withContext(Dispatchers.Default) {
            val preparedItems = tracks.map { MediaItemFactory.fromTrack(album, it) }
            val preparedIndex = tracks.indexOfFirst { it.path == startTrack.path }.coerceAtLeast(0)
            preparedItems to preparedIndex
        }
        if (requestVersion != playbackRequestVersion) return false
        if (playerConnection.getControllerOrNull() == null) {
            messageManager.showError(appString(R.string.ui_player_not_connected))
            return false
        }
        playerConnection.setQueue(
            items = items,
            startIndex = index,
            startPositionMs = startPositionMs,
            playWhenReady = true
        )
        return true
    }

    fun playVideo(title: String, uriOrPath: String) {
        playVideo(title = title, uriOrPath = uriOrPath, artworkUri = "", artist = "")
    }

    fun playVideo(title: String, uriOrPath: String, artworkUri: String, artist: String) {
        val trimmed = uriOrPath.trim()
        if (trimmed.isBlank()) return
        val uri = if (
            trimmed.startsWith("http", ignoreCase = true) ||
            trimmed.startsWith("content://", ignoreCase = true) ||
            trimmed.startsWith("file://", ignoreCase = true)
        ) {
            trimmed.toUri()
        } else {
            Uri.fromFile(File(trimmed))
        }
        val ext = trimmed.substringBefore('#').substringBefore('?').substringAfterLast('.', "").lowercase()
        val mimeType = when (ext) {
            "mp4", "m4v" -> "video/mp4"
            "webm" -> "video/webm"
            "mkv" -> "video/x-matroska"
            "mov" -> "video/quicktime"
            else -> "video/*"
        }
        val displayTitle = title.ifBlank { trimmed.substringAfterLast('/').substringAfterLast('\\') }
        val artwork = artworkUri.trim()
        val metadata = MediaMetadata.Builder()
            .setTitle(displayTitle)
            .setArtist(artist.trim())
            .setArtworkUri(artwork.takeIf { it.isNotBlank() }?.toUri())
            .setExtras(Bundle().apply { putBoolean("is_video", true) })
            .build()
        val item = MediaItem.Builder()
            .setMediaId(trimmed)
            .setUri(uri)
            .setMimeType(mimeType)
            .setMediaMetadata(metadata)
            .build()
        beginPlaybackRequest()
        playerConnection.setQueue(listOf(item), 0, playWhenReady = true)
    }

    fun playMediaItems(items: List<MediaItem>, startIndex: Int) {
        if (playerConnection.getControllerOrNull() == null) {
            messageManager.showError(appString(R.string.ui_player_not_connected))
            return
        }
        if (items.isEmpty()) return
        beginPlaybackRequest()
        val safeIndex = startIndex.coerceIn(0, items.lastIndex)
        playerConnection.setQueue(items, safeIndex, playWhenReady = true)
    }

    fun playPlaylistItems(items: List<PlaylistItemEntity>, startItem: PlaylistItemEntity) {
        setPlaylistQueue(items, startItem, startPositionMs = 0L)
    }

    fun resumePlaylistItems(
        items: List<PlaylistItemEntity>,
        startItem: PlaylistItemEntity,
        startPositionMs: Long,
    ) {
        val controller = playerConnection.getControllerOrNull()
        if (controller == null) {
            messageManager.showError(appString(R.string.ui_player_not_connected))
            return
        }
        val current = controller.currentMediaItem
        if (
            current?.mediaId == startItem.mediaId &&
            current.sourcePlaylistId() == startItem.playlistId &&
            controller.playbackState != Player.STATE_IDLE &&
            controller.playbackState != Player.STATE_ENDED &&
            controller.playerError == null
        ) {
            val previousTarget = playlistPlaybackTarget.value?.takeIf {
                it.playlistId == startItem.playlistId && it.mediaId == startItem.mediaId
            }
            val shouldPlay = !(previousTarget?.playWhenReady ?: controller.playWhenReady)
            beginPlaybackRequest()
            setPlaylistPlaybackTarget(startItem, shouldPlay)
            if (shouldPlay) controller.play() else controller.pause()
            return
        }
        setPlaylistQueue(items, startItem, startPositionMs)
    }

    private fun setPlaylistQueue(
        items: List<PlaylistItemEntity>,
        startItem: PlaylistItemEntity,
        startPositionMs: Long,
    ) {
        if (playerConnection.getControllerOrNull() == null) {
            messageManager.showError(appString(R.string.ui_player_not_connected))
            return
        }
        val requestVersion = beginPlaybackRequest()
        playlistQueuePreparationJob = viewModelScope.launch {
            val (mediaItems, startIndex) = withContext(Dispatchers.Default) {
                val prepared = ArrayList<MediaItem>(items.size)
                var index = 0
                items.forEachIndexed { itemIndex, entity ->
                    if (itemIndex % 64 == 0) currentCoroutineContext().ensureActive()
                    val item = entity.toMediaItemOrNull() ?: return@forEachIndexed
                    if (entity.mediaId == startItem.mediaId) index = prepared.size
                    prepared += item.withSourcePlaylist(startItem.playlistId)
                }
                prepared to index
            }
            if (requestVersion != playbackRequestVersion || mediaItems.isEmpty()) return@launch
            if (playerConnection.getControllerOrNull() == null) {
                messageManager.showError(appString(R.string.ui_player_not_connected))
                return@launch
            }
            playerConnection.setQueue(mediaItems, startIndex, startPositionMs.coerceAtLeast(0L), playWhenReady = true)
        }
    }

    private fun beginPlaybackRequest(): Long {
        playbackRequestVersion += 1L
        playlistQueuePreparationJob?.cancel()
        playlistQueuePreparationJob = null
        playlistPlaybackTargetResetJob?.cancel()
        playlistPlaybackTargetResetJob = null
        playlistPlaybackTarget.value = null
        return playbackRequestVersion
    }

    private fun setPlaylistPlaybackTarget(item: PlaylistItemEntity, playWhenReady: Boolean) {
        val target = PlaylistPlaybackTarget(item.playlistId, item.mediaId, playWhenReady)
        playlistPlaybackTarget.value = target
        playlistPlaybackTargetResetJob = viewModelScope.launch {
            withTimeoutOrNull(3_500L) {
                playerConnection.snapshot.first { snapshot ->
                    snapshot.currentMediaItem?.mediaId != target.mediaId ||
                        snapshot.currentMediaItem.sourcePlaylistId() != target.playlistId ||
                        snapshot.playWhenReady == target.playWhenReady
                }
            }
            if (playlistPlaybackTarget.value == target) playlistPlaybackTarget.value = null
        }
    }

    fun playerOrNull(): Player? = playerConnection.getControllerOrNull()

    fun setVideoOutputEnabled(enabled: Boolean) {
        playerConnection.setVideoOutputEnabled(enabled)
    }

    override fun onCleared() {
        listenTogetherSyncJob?.cancel()
        val identity = activeListenTogetherIdentity
        if (identity != null) {
            viewModelScope.launch {
                runCatching { listenTogetherRepository.leave(identity) }
            }
        }
        super.onCleared()
    }

    private suspend fun resolveDurationMs(item: MediaItem?, fallback: Long): Long {
        val safeFallback = fallback.coerceAtLeast(0L)
        if (item == null) return safeFallback
        return withContext(Dispatchers.IO) {
            val extras = item.mediaMetadata.extras
            val trackId = extras?.getLong("track_id") ?: 0L
            if (trackId > 0L) {
                val d = runCatching { trackDao.getTrackByIdOnce(trackId) }.getOrNull()?.duration ?: 0.0
                if (d > 0.0) return@withContext (d * 1000.0).roundToLong()
            }

            val uriString = item.localConfiguration?.uri?.toString().orEmpty().trim()
            val path = when {
                uriString.startsWith("file://", ignoreCase = true) -> runCatching {
                    Uri.parse(uriString).path.orEmpty()
                }.getOrDefault("")
                uriString.startsWith("/") -> uriString
                else -> ""
            }.trim()
            if (path.isNotBlank()) {
                val d = runCatching { trackDao.getTrackByPathOnce(path) }.getOrNull()?.duration ?: 0.0
                if (d > 0.0) return@withContext (d * 1000.0).roundToLong()
            }
            safeFallback
        }
    }

    private suspend fun handleListenTogetherState(mediaId: String?, item: MediaItem?) {
        if (item == null) {
            stopListenTogether(clearCount = true)
            listenTogetherLastFailedMediaId = null
            _listenTogetherUiState.value = ListenTogetherUiState(
                available = false,
                listenerCount = null,
                currentIdentity = null,
                syncing = false,
                backendConfigured = listenTogetherRepository.isBackendConfigured,
                status = ListenTogetherStatus.Preparing
            )
            return
        }

        val currentIdentity = activeListenTogetherIdentity
        val itemMediaId = mediaId.orEmpty().ifBlank { item.mediaId }
        if (currentIdentity != null && currentIdentity.mediaId == itemMediaId) {
            _listenTogetherUiState.value = _listenTogetherUiState.value.copy(
                syncing = listenTogetherRepository.isBackendConfigured,
                backendConfigured = listenTogetherRepository.isBackendConfigured,
                status = when {
                    !listenTogetherRepository.isBackendConfigured -> ListenTogetherStatus.BackendUnavailable
                    _listenTogetherUiState.value.status == ListenTogetherStatus.Error -> ListenTogetherStatus.Error
                    else -> ListenTogetherStatus.Ready
                }
            )
            return
        }

        if (itemMediaId == listenTogetherLastFailedMediaId) {
            _listenTogetherUiState.value = ListenTogetherUiState(
                available = false,
                listenerCount = null,
                currentIdentity = null,
                syncing = false,
                backendConfigured = listenTogetherRepository.isBackendConfigured,
                status = ListenTogetherStatus.Unsupported
            )
            return
        }

        stopListenTogether(clearCount = false)
        _listenTogetherUiState.value = ListenTogetherUiState(
            available = false,
            listenerCount = null,
            currentIdentity = null,
            syncing = true,
            backendConfigured = listenTogetherRepository.isBackendConfigured,
            status = ListenTogetherStatus.Preparing
        )

        val identity = runCatching {
            listenTogetherIdentityResolver.resolve(
                context = appContext,
                mediaItem = item,
                fallbackRjCode = item.mediaMetadata.extras?.getString("rj_code")
            )
        }.getOrNull()

        if (identity == null) {
            listenTogetherLastFailedMediaId = itemMediaId
            _listenTogetherUiState.value = ListenTogetherUiState(
                available = false,
                listenerCount = null,
                currentIdentity = null,
                syncing = false,
                backendConfigured = listenTogetherRepository.isBackendConfigured,
                status = ListenTogetherStatus.Unsupported
            )
            return
        }

        listenTogetherLastFailedMediaId = null
        activeListenTogetherIdentity = identity
        _listenTogetherUiState.value = ListenTogetherUiState(
            available = true,
            listenerCount = if (listenTogetherRepository.isBackendConfigured) null else 1,
            currentIdentity = identity,
            syncing = listenTogetherRepository.isBackendConfigured,
            backendConfigured = listenTogetherRepository.isBackendConfigured,
            status = if (listenTogetherRepository.isBackendConfigured) {
                ListenTogetherStatus.Ready
            } else {
                ListenTogetherStatus.BackendUnavailable
            }
        )
        startListenTogetherSync(identity)
    }

    private fun startListenTogetherSync(identity: ListenTogetherTrackIdentity) {
        listenTogetherSyncJob?.cancel()
        listenTogetherSyncJob = viewModelScope.launch {
            if (!listenTogetherRepository.isBackendConfigured) {
                _listenTogetherUiState.value = _listenTogetherUiState.value.copy(
                    listenerCount = 1,
                    syncing = false,
                    status = ListenTogetherStatus.BackendUnavailable
                )
                return@launch
            }

            while (currentCoroutineContext().isActive) {
                val snapshot = playback.value
                if (snapshot.currentMediaItem?.mediaId != identity.mediaId) {
                    break
                }
                runCatching {
                    listenTogetherRepository.upsertPresence(
                        identity = identity,
                        playbackPositionMs = snapshot.positionMs,
                        isPlaying = snapshot.isPlaying
                    )
                }.onSuccess { response ->
                    _listenTogetherUiState.value = _listenTogetherUiState.value.copy(
                        available = true,
                        listenerCount = response?.listenerCount ?: _listenTogetherUiState.value.listenerCount,
                        currentIdentity = identity,
                        syncing = true,
                        backendConfigured = true,
                        status = ListenTogetherStatus.Ready
                    )
                    delay(resolveListenTogetherHeartbeatDelayMs(response))
                }.onFailure {
                    _listenTogetherUiState.value = _listenTogetherUiState.value.copy(
                        available = true,
                        currentIdentity = identity,
                        syncing = false,
                        backendConfigured = true,
                        status = ListenTogetherStatus.Error
                    )
                    delay(LISTEN_TOGETHER_POLL_INTERVAL_MS)
                }
            }
        }
    }

    private fun stopListenTogether(clearCount: Boolean) {
        listenTogetherSyncJob?.cancel()
        listenTogetherSyncJob = null
        val identity = activeListenTogetherIdentity
        activeListenTogetherIdentity = null
        if (identity != null) {
            viewModelScope.launch {
                runCatching { listenTogetherRepository.leave(identity) }
            }
        }
        if (clearCount) {
            _listenTogetherUiState.value = _listenTogetherUiState.value.copy(
                listenerCount = null,
                currentIdentity = null,
                available = false,
                syncing = false
            )
        }
    }
}

private fun PlaylistItemEntity.toMediaItemOrNull(): MediaItem? {
    return PlaylistMediaItemMapper.toMediaItemOrNull(this)
}
