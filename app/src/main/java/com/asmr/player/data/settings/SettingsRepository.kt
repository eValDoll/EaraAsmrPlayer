package com.asmr.player.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.asmr.player.cache.AppCacheLimits
import com.asmr.player.data.remote.crawler.AlbumResourceSource
import com.asmr.player.playback.AppVolume
import com.asmr.player.hotlistening.HotListeningSortMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.Locale

data class PlaybackRuntimeSettings(
    val pauseOnOutputDisconnect: Boolean = true,
    val resumeOnOutputConnect: Boolean = false,
    val pauseOnOtherAudio: Boolean = true,
    val playFadeInMs: Int = 500,
    val pauseFadeOutMs: Int = 500,
    val sfwHideSystemControls: Boolean = false,
    val floatingLyricsEnabled: Boolean = false
)

enum class DeepSeekReasoningEffort(val wireValue: String) {
    LOW("low"),
    HIGH("high"),
    MAX("max");

    companion object {
        fun fromWireValue(value: String?): DeepSeekReasoningEffort =
            entries.firstOrNull { it.wireValue == value } ?: HIGH
    }
}

data class DeepSeekTranslationSettings(
    val thinkingEnabled: Boolean = false,
    val reasoningEffort: DeepSeekReasoningEffort = DeepSeekReasoningEffort.HIGH,
    val finalPolishEnabled: Boolean = false
)

private class SettingsStoreOwner(
    val settingsDataStore: DataStore<Preferences>,
    val proxyPasswordStorage: ProxyPasswordStorage
)

@Singleton
class SettingsRepository private constructor(
    private val context: SettingsStoreOwner
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(
        SettingsStoreOwner(
            settingsDataStore = context.settingsDataStore,
            proxyPasswordStorage = KeystorePasswordStore.forProxy(context)
        )
    )

    internal constructor(
        dataStore: DataStore<Preferences>,
        proxyPasswordStorage: ProxyPasswordStorage = InMemoryProxyPasswordStorage()
    ) : this(
        SettingsStoreOwner(dataStore, proxyPasswordStorage)
    )

    private val systemVolumeSyncLock = Any()
    private var pendingSystemVolumeSyncPercent: Int? = null

    val appVolumePercent: Flow<Int> = context.settingsDataStore.data.map { prefs ->
        AppVolume.clampPercent(prefs[SettingsKeys.APP_VOLUME_PERCENT] ?: AppVolume.DefaultPercent)
    }

    val appCacheMaxSizeMb: Flow<Int> = context.settingsDataStore.data.map { prefs ->
        AppCacheLimits.clampSizeMb(
            prefs[SettingsKeys.APP_CACHE_MAX_SIZE_MB] ?: AppCacheLimits.DefaultSizeMb
        )
    }

    internal val downloadConcurrency = context.settingsDataStore.downloadConcurrency

    internal val bottomNavigationOrder: Flow<List<String>> = context.settingsDataStore.data
        .map { it[SettingsKeys.BOTTOM_NAVIGATION_ORDER] }
        .distinctUntilChanged()
        .map { order -> order?.split(',').orEmpty() }

    val libraryViewMode: Flow<Int> = context.settingsDataStore.data.map { prefs ->
        prefs[SettingsKeys.LIBRARY_VIEW_MODE] ?: 0
    }

    val searchViewMode: Flow<Int> = context.settingsDataStore.data.map { prefs ->
        prefs[SettingsKeys.SEARCH_VIEW_MODE] ?: 1 // Default to Grid (1)
    }

    val searchBlockedKeywords: Flow<List<String>> = context.settingsDataStore.data.map { prefs ->
        decodeSearchBlockedKeywords(prefs[SettingsKeys.SEARCH_BLOCKED_KEYWORDS])
    }

    val hotListeningViewMode: Flow<Int> = context.settingsDataStore.data.map { prefs ->
        prefs[SettingsKeys.HOT_LISTENING_VIEW_MODE] ?: 1
    }

    val hotListeningSortMode: Flow<HotListeningSortMode> = context.settingsDataStore.data.map { prefs ->
        HotListeningSortMode.fromWireValue(prefs[SettingsKeys.HOT_LISTENING_SORT_MODE])
    }

    val playMode: Flow<Int> = context.settingsDataStore.data.map { prefs ->
        prefs[SettingsKeys.PLAY_MODE] ?: 0
    }

    val asmrOneSite: Flow<Int> = context.settingsDataStore.data.map { prefs ->
        prefs[SettingsKeys.ASMR_ONE_SITE] ?: 200
    }

    val preferredAlbumResourceSource: Flow<AlbumResourceSource> = context.settingsDataStore.data.map { prefs ->
        AlbumResourceSource.entries.firstOrNull { it.name == prefs[SettingsKeys.PREFERRED_ALBUM_RESOURCE_SOURCE] }
            ?: AlbumResourceSource.AsmrOne
    }

    val networkRouteSettings: Flow<NetworkRouteSettings> = context.settingsDataStore.data.map { prefs ->
        NetworkRouteSettings(
            proxyMode = AppProxyMode.fromStorageValue(prefs[SettingsKeys.NETWORK_PROXY_MODE]),
            proxyHost = prefs[SettingsKeys.NETWORK_PROXY_HOST].orEmpty(),
            proxyPort = prefs[SettingsKeys.NETWORK_PROXY_PORT] ?: 0,
            proxyAuthenticationEnabled = prefs[SettingsKeys.NETWORK_PROXY_AUTHENTICATION_ENABLED] ?: false,
            proxyUsername = prefs[SettingsKeys.NETWORK_PROXY_USERNAME].orEmpty(),
            proxyPasswordConfigured = prefs[SettingsKeys.NETWORK_PROXY_PASSWORD_CONFIGURED] ?: false,
            proxyCredentialVersion = prefs[SettingsKeys.NETWORK_PROXY_CREDENTIAL_VERSION] ?: 0L,
            customDnsServer = prefs[SettingsKeys.CUSTOM_DNS_SERVER].orEmpty()
        )
    }

    val floatingLyricsEnabled: Flow<Boolean> = context.settingsDataStore.data.map { prefs ->
        prefs[SettingsKeys.FLOATING_LYRICS_ENABLED] ?: false
    }

    val floatingLyricsSettings: Flow<FloatingLyricsSettings> = context.settingsDataStore.data.map { prefs ->
        FloatingLyricsSettings(
            color = prefs[SettingsKeys.FLOATING_LYRICS_COLOR] ?: 0xFFFFFFFF.toInt(),
            size = prefs[SettingsKeys.FLOATING_LYRICS_SIZE] ?: 16f,
            yOffset = prefs[SettingsKeys.FLOATING_LYRICS_Y] ?: 120,
            align = prefs[SettingsKeys.FLOATING_LYRICS_ALIGN] ?: 1, // 0:Left, 1:Center, 2:Right
            touchable = prefs[SettingsKeys.FLOATING_LYRICS_TOUCHABLE] ?: true,
            backgroundOpacity = (prefs[SettingsKeys.FLOATING_LYRICS_BACKGROUND_OPACITY]
                ?: DEFAULT_FLOATING_LYRICS_BACKGROUND_OPACITY).coerceIn(0f, 1f)
        )
    }

    val equalizerSettings: Flow<EqualizerSettings> = context.settingsDataStore.data.map { prefs ->
        val enabled = prefs[SettingsKeys.EQ_ENABLED] ?: false
        val levels = (0 until 10).map { idx -> prefs[SettingsKeys.eqBandLevel(idx)] ?: 0 }
        val virt = prefs[SettingsKeys.EQ_VIRTUALIZER_STRENGTH] ?: 0
        val bal = prefs[SettingsKeys.EQ_BALANCE] ?: 0f
        val preset = prefs[SettingsKeys.EQ_PRESET_NAME] ?: "默认"
        val gain = prefs[SettingsKeys.FX_ORIGINAL_GAIN] ?: 1f
        val reverbEnabled = prefs[SettingsKeys.FX_REVERB_ENABLED] ?: false
        val reverbPreset = prefs[SettingsKeys.FX_REVERB_PRESET] ?: "无"
        val reverbWet = prefs[SettingsKeys.FX_REVERB_WET] ?: 0
        val orbitEnabled = prefs[SettingsKeys.FX_ORBIT_ENABLED] ?: false
        val orbitSpeed = prefs[SettingsKeys.FX_ORBIT_SPEED] ?: 25f
        val orbitDistance = prefs[SettingsKeys.FX_ORBIT_DISTANCE] ?: 5f
        val channelMode = prefs[SettingsKeys.FX_CHANNEL_MODE] ?: 0
        val channelEnabled = prefs[SettingsKeys.FX_CHANNEL_ENABLED] ?: (bal != 0f || channelMode != 0)
        val channelExpanded = prefs[SettingsKeys.UI_FX_CHANNEL_EXPANDED] ?: true
        val vtEnabled = prefs[SettingsKeys.FX_VOLUME_THRESHOLD_ENABLED] ?: false
        val vtMode = prefs[SettingsKeys.FX_VOLUME_THRESHOLD_MODE] ?: 1
        val vtMinDb = prefs[SettingsKeys.FX_VOLUME_THRESHOLD_MIN_DB] ?: -24f
        val vtMaxDb = prefs[SettingsKeys.FX_VOLUME_THRESHOLD_MAX_DB] ?: -6f
        val loudnessTargetDb = prefs[SettingsKeys.FX_VOLUME_LOUDNESS_TARGET_DB] ?: -18f
        val volumeThresholdExpanded = prefs[SettingsKeys.UI_FX_VOLUME_THRESHOLD_EXPANDED] ?: true
        val sceneEffectEnabled = prefs[SettingsKeys.FX_SCENE_ENABLED] ?: false
        val sceneEffectPresetId = prefs[SettingsKeys.FX_SCENE_PRESET_ID] ?: SceneEffectPresets.DefaultPresetId
        val sceneEffectAmount = (prefs[SettingsKeys.FX_SCENE_AMOUNT] ?: SceneEffectPresets.DefaultAmount).coerceIn(0, 100)
        val sceneEffectExpanded = prefs[SettingsKeys.UI_FX_SCENE_EXPANDED] ?: true
        val stereoEnabled = prefs[SettingsKeys.FX_STEREO_ENABLED] ?: false
        val stereoExpanded = prefs[SettingsKeys.UI_FX_STEREO_EXPANDED] ?: true
        val orbitAzimuthDeg = prefs[SettingsKeys.FX_ORBIT_AZIMUTH_DEG] ?: 0f
        val speedPitchEnabled = prefs[SettingsKeys.UI_FX_SPEED_PITCH_ENABLED] ?: true
        val speedPitchExpanded = prefs[SettingsKeys.UI_FX_SPEED_PITCH_EXPANDED] ?: true
        val equalizerExpanded = prefs[SettingsKeys.UI_FX_EQUALIZER_EXPANDED] ?: true
        EqualizerSettings(
            enabled = enabled,
            bandLevels = levels,
            virtualizerStrength = virt,
            channelEnabled = channelEnabled,
            channelExpanded = channelExpanded,
            balance = bal,
            presetName = preset,
            originalGain = gain,
            reverbEnabled = reverbEnabled,
            reverbPreset = reverbPreset,
            reverbWet = reverbWet,
            volumeThresholdExpanded = volumeThresholdExpanded,
            stereoEnabled = stereoEnabled,
            stereoExpanded = stereoExpanded,
            orbitEnabled = orbitEnabled,
            orbitSpeed = orbitSpeed,
            orbitDistance = orbitDistance,
            orbitAzimuthDeg = orbitAzimuthDeg,
            channelMode = channelMode,
            volumeThresholdEnabled = vtEnabled,
            volumeThresholdMode = vtMode,
            volumeThresholdMinDb = vtMinDb,
            volumeThresholdMaxDb = vtMaxDb,
            volumeLoudnessTargetDb = loudnessTargetDb,
            sceneEffectEnabled = sceneEffectEnabled,
            sceneEffectPresetId = sceneEffectPresetId,
            sceneEffectAmount = sceneEffectAmount,
            sceneEffectExpanded = sceneEffectExpanded,
            speedPitchEnabled = speedPitchEnabled,
            speedPitchExpanded = speedPitchExpanded,
            equalizerExpanded = equalizerExpanded
        )
    }

    val customEqualizerPresets: Flow<List<AsmrPreset>> = context.settingsDataStore.data.map { prefs ->
        EqualizerPresets.decodeCustomPresets(prefs[SettingsKeys.CUSTOM_EQ_PRESETS])
    }

    val sleepTimerEndAtMs: Flow<Long> = context.settingsDataStore.data.map { prefs ->
        prefs[SettingsKeys.SLEEP_TIMER_END_AT_MS] ?: 0L
    }

    val sleepTimerLastDurationMin: Flow<Int> = context.settingsDataStore.data.map { prefs ->
        prefs[SettingsKeys.SLEEP_TIMER_LAST_DURATION_MIN] ?: 30
    }

    val pauseOnOutputDisconnect: Flow<Boolean> = context.settingsDataStore.data.map { prefs ->
        prefs[SettingsKeys.PAUSE_ON_OUTPUT_DISCONNECT] ?: true
    }

    val resumeOnOutputConnect: Flow<Boolean> = context.settingsDataStore.data.map { prefs ->
        prefs[SettingsKeys.RESUME_ON_OUTPUT_CONNECT] ?: false
    }

    val pauseOnOtherAudio: Flow<Boolean> = context.settingsDataStore.data.map { prefs ->
        prefs[SettingsKeys.PAUSE_ON_OTHER_AUDIO] ?: true
    }

    val playFadeInMs: Flow<Int> = context.settingsDataStore.data.map { prefs ->
        (prefs[SettingsKeys.PLAY_FADE_IN_MS] ?: 500).coerceIn(0, 3000)
    }

    val pauseFadeOutMs: Flow<Int> = context.settingsDataStore.data.map { prefs ->
        (prefs[SettingsKeys.PAUSE_FADE_OUT_MS] ?: 500).coerceIn(0, 3000)
    }

    val sfwHideSystemControls: Flow<Boolean> = context.settingsDataStore.data.map { prefs ->
        prefs[SettingsKeys.SFW_HIDE_SYSTEM_CONTROLS] ?: false
    }

    val deepSeekTranslationSettings: Flow<DeepSeekTranslationSettings> =
        context.settingsDataStore.data.map { prefs ->
            DeepSeekTranslationSettings(
                thinkingEnabled = prefs[SettingsKeys.DEEPSEEK_THINKING_ENABLED] ?: false,
                reasoningEffort = DeepSeekReasoningEffort.fromWireValue(
                    prefs[SettingsKeys.DEEPSEEK_REASONING_EFFORT]
                ),
                finalPolishEnabled = prefs[SettingsKeys.DEEPSEEK_FINAL_POLISH_ENABLED] ?: false
            )
        }

    suspend fun loadPlaybackRuntimeSettings(): PlaybackRuntimeSettings {
        return withContext(Dispatchers.IO) {
            val prefs = context.settingsDataStore.data.first()
            PlaybackRuntimeSettings(
                pauseOnOutputDisconnect = prefs[SettingsKeys.PAUSE_ON_OUTPUT_DISCONNECT] ?: true,
                resumeOnOutputConnect = prefs[SettingsKeys.RESUME_ON_OUTPUT_CONNECT] ?: false,
                pauseOnOtherAudio = prefs[SettingsKeys.PAUSE_ON_OTHER_AUDIO] ?: true,
                playFadeInMs = (prefs[SettingsKeys.PLAY_FADE_IN_MS] ?: 500).coerceIn(0, 3000),
                pauseFadeOutMs = (prefs[SettingsKeys.PAUSE_FADE_OUT_MS] ?: 500).coerceIn(0, 3000),
                sfwHideSystemControls = prefs[SettingsKeys.SFW_HIDE_SYSTEM_CONTROLS] ?: false,
                floatingLyricsEnabled = prefs[SettingsKeys.FLOATING_LYRICS_ENABLED] ?: false
            )
        }
    }

    suspend fun loadDeepSeekTranslationSettings(): DeepSeekTranslationSettings =
        withContext(Dispatchers.IO) {
            val prefs = context.settingsDataStore.data.first()
            DeepSeekTranslationSettings(
                thinkingEnabled = prefs[SettingsKeys.DEEPSEEK_THINKING_ENABLED] ?: false,
                reasoningEffort = DeepSeekReasoningEffort.fromWireValue(
                    prefs[SettingsKeys.DEEPSEEK_REASONING_EFFORT]
                ),
                finalPolishEnabled = prefs[SettingsKeys.DEEPSEEK_FINAL_POLISH_ENABLED] ?: false
            )
        }

    suspend fun setSleepTimerEndAtMs(endAtMs: Long) {
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit { it[SettingsKeys.SLEEP_TIMER_END_AT_MS] = endAtMs }
        }
    }

    suspend fun clearSleepTimer() {
        if (sleepTimerEndAtMs.first() != 0L) {
            setSleepTimerEndAtMs(0L)
        }
    }

    suspend fun setSleepTimerLastDurationMin(minutes: Int) {
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit { it[SettingsKeys.SLEEP_TIMER_LAST_DURATION_MIN] = minutes }
        }
    }

    suspend fun setPauseOnOutputDisconnect(enabled: Boolean) {
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit { it[SettingsKeys.PAUSE_ON_OUTPUT_DISCONNECT] = enabled }
        }
    }

    suspend fun setResumeOnOutputConnect(enabled: Boolean) {
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit { it[SettingsKeys.RESUME_ON_OUTPUT_CONNECT] = enabled }
        }
    }

    suspend fun setPauseOnOtherAudio(enabled: Boolean) {
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit { it[SettingsKeys.PAUSE_ON_OTHER_AUDIO] = enabled }
        }
    }

    suspend fun setPlayFadeInMs(durationMs: Int) {
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit { it[SettingsKeys.PLAY_FADE_IN_MS] = durationMs.coerceIn(0, 3000) }
        }
    }

    suspend fun setPauseFadeOutMs(durationMs: Int) {
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit { it[SettingsKeys.PAUSE_FADE_OUT_MS] = durationMs.coerceIn(0, 3000) }
        }
    }

    suspend fun setSfwHideSystemControls(enabled: Boolean) {
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit { it[SettingsKeys.SFW_HIDE_SYSTEM_CONTROLS] = enabled }
        }
    }

    suspend fun setDeepSeekThinkingEnabled(enabled: Boolean) {
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit { it[SettingsKeys.DEEPSEEK_THINKING_ENABLED] = enabled }
        }
    }

    suspend fun setDeepSeekReasoningEffort(effort: DeepSeekReasoningEffort) {
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit {
                it[SettingsKeys.DEEPSEEK_REASONING_EFFORT] = effort.wireValue
            }
        }
    }

    suspend fun setDeepSeekFinalPolishEnabled(enabled: Boolean) {
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit { it[SettingsKeys.DEEPSEEK_FINAL_POLISH_ENABLED] = enabled }
        }
    }

    suspend fun setFloatingLyricsEnabled(enabled: Boolean) {
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit { it[SettingsKeys.FLOATING_LYRICS_ENABLED] = enabled }
        }
    }

    suspend fun updateFloatingLyricsSettings(settings: FloatingLyricsSettings) {
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit {
                it[SettingsKeys.FLOATING_LYRICS_COLOR] = settings.color
                it[SettingsKeys.FLOATING_LYRICS_SIZE] = settings.size
                it.remove(SettingsKeys.FLOATING_LYRICS_X)
                it[SettingsKeys.FLOATING_LYRICS_Y] = settings.yOffset
                it[SettingsKeys.FLOATING_LYRICS_ALIGN] = settings.align
                it[SettingsKeys.FLOATING_LYRICS_TOUCHABLE] = settings.touchable
                it[SettingsKeys.FLOATING_LYRICS_BACKGROUND_OPACITY] = settings.backgroundOpacity.coerceIn(0f, 1f)
            }
        }
    }

    suspend fun updateEqualizerSettings(settings: EqualizerSettings) {
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit { prefs ->
                prefs[SettingsKeys.EQ_ENABLED] = settings.enabled
                settings.bandLevels.take(10).forEachIndexed { index, level ->
                    prefs[SettingsKeys.eqBandLevel(index)] = level
                }
                prefs[SettingsKeys.EQ_VIRTUALIZER_STRENGTH] = settings.virtualizerStrength
                prefs[SettingsKeys.EQ_BALANCE] = settings.balance
                prefs[SettingsKeys.EQ_PRESET_NAME] = settings.presetName
                prefs[SettingsKeys.FX_ORIGINAL_GAIN] = settings.originalGain
                prefs[SettingsKeys.FX_REVERB_ENABLED] = settings.reverbEnabled
                prefs[SettingsKeys.FX_REVERB_PRESET] = settings.reverbPreset
                prefs[SettingsKeys.FX_REVERB_WET] = settings.reverbWet
                prefs[SettingsKeys.FX_STEREO_ENABLED] = settings.stereoEnabled
                prefs[SettingsKeys.FX_ORBIT_ENABLED] = settings.orbitEnabled
                prefs[SettingsKeys.FX_ORBIT_SPEED] = settings.orbitSpeed
                prefs[SettingsKeys.FX_ORBIT_DISTANCE] = settings.orbitDistance
                prefs[SettingsKeys.FX_ORBIT_AZIMUTH_DEG] = settings.orbitAzimuthDeg
                prefs[SettingsKeys.FX_CHANNEL_ENABLED] = settings.channelEnabled
                prefs[SettingsKeys.FX_CHANNEL_MODE] = settings.channelMode
                prefs[SettingsKeys.FX_VOLUME_THRESHOLD_ENABLED] = settings.volumeThresholdEnabled
                prefs[SettingsKeys.FX_VOLUME_THRESHOLD_MODE] = settings.volumeThresholdMode
                prefs[SettingsKeys.FX_VOLUME_THRESHOLD_MIN_DB] = settings.volumeThresholdMinDb
                prefs[SettingsKeys.FX_VOLUME_THRESHOLD_MAX_DB] = settings.volumeThresholdMaxDb
                prefs[SettingsKeys.FX_VOLUME_LOUDNESS_TARGET_DB] = settings.volumeLoudnessTargetDb
                prefs[SettingsKeys.FX_SCENE_ENABLED] = settings.sceneEffectEnabled
                prefs[SettingsKeys.FX_SCENE_PRESET_ID] = settings.sceneEffectPresetId
                prefs[SettingsKeys.FX_SCENE_AMOUNT] = settings.sceneEffectAmount.coerceIn(0, 100)
                prefs[SettingsKeys.UI_FX_CHANNEL_EXPANDED] = settings.channelExpanded
                prefs[SettingsKeys.UI_FX_VOLUME_THRESHOLD_EXPANDED] = settings.volumeThresholdExpanded
                prefs[SettingsKeys.UI_FX_SCENE_EXPANDED] = settings.sceneEffectExpanded
                prefs[SettingsKeys.UI_FX_SPEED_PITCH_ENABLED] = settings.speedPitchEnabled
                prefs[SettingsKeys.UI_FX_SPEED_PITCH_EXPANDED] = settings.speedPitchExpanded
                prefs[SettingsKeys.UI_FX_STEREO_EXPANDED] = settings.stereoExpanded
                prefs[SettingsKeys.UI_FX_EQUALIZER_EXPANDED] = settings.equalizerExpanded
            }
        }
    }

    suspend fun saveCustomPreset(preset: AsmrPreset) {
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit { prefs ->
                val current = EqualizerPresets.decodeCustomPresets(prefs[SettingsKeys.CUSTOM_EQ_PRESETS]).toMutableList()
                current.removeAll { it.name == preset.name }
                current.add(preset.copy(isCustom = true))
                prefs[SettingsKeys.CUSTOM_EQ_PRESETS] = EqualizerPresets.encodeCustomPresets(current)
            }
        }
    }

    suspend fun deleteCustomPreset(name: String) {
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit { prefs ->
                val current = EqualizerPresets.decodeCustomPresets(prefs[SettingsKeys.CUSTOM_EQ_PRESETS]).toMutableList()
                current.removeAll { it.name == name }
                prefs[SettingsKeys.CUSTOM_EQ_PRESETS] = EqualizerPresets.encodeCustomPresets(current)
            }
        }
    }

    suspend fun setBandLevel(index: Int, level: Int) {
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit { it[SettingsKeys.eqBandLevel(index)] = level }
        }
    }

    suspend fun setLibraryViewMode(mode: Int) {
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit { it[SettingsKeys.LIBRARY_VIEW_MODE] = mode }
        }
    }

    suspend fun setSearchViewMode(mode: Int) {
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit { it[SettingsKeys.SEARCH_VIEW_MODE] = mode }
        }
    }

    suspend fun addSearchBlockedKeyword(keyword: String) {
        val normalizedKeyword = keyword.trim()
        if (normalizedKeyword.isBlank()) return
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit { prefs ->
                val current = decodeSearchBlockedKeywords(prefs[SettingsKeys.SEARCH_BLOCKED_KEYWORDS])
                val next = normalizeSearchBlockedKeywords(current + normalizedKeyword)
                prefs[SettingsKeys.SEARCH_BLOCKED_KEYWORDS] = encodeSearchBlockedKeywords(next)
            }
        }
    }

    suspend fun removeSearchBlockedKeyword(keyword: String) {
        val normalizedKeyword = keyword.trim()
        if (normalizedKeyword.isBlank()) return
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit { prefs ->
                val normalizedTarget = normalizedKeyword.lowercase(Locale.ROOT)
                val next = decodeSearchBlockedKeywords(prefs[SettingsKeys.SEARCH_BLOCKED_KEYWORDS])
                    .filterNot { it.lowercase(Locale.ROOT) == normalizedTarget }
                if (next.isEmpty()) {
                    prefs.remove(SettingsKeys.SEARCH_BLOCKED_KEYWORDS)
                } else {
                    prefs[SettingsKeys.SEARCH_BLOCKED_KEYWORDS] = encodeSearchBlockedKeywords(next)
                }
            }
        }
    }

    suspend fun setHotListeningViewMode(mode: Int) {
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit { it[SettingsKeys.HOT_LISTENING_VIEW_MODE] = mode }
        }
    }

    suspend fun setHotListeningSortMode(mode: HotListeningSortMode) {
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit { it[SettingsKeys.HOT_LISTENING_SORT_MODE] = mode.wireValue }
        }
    }

    suspend fun setPlayMode(mode: Int) {
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit { it[SettingsKeys.PLAY_MODE] = mode }
        }
    }

    suspend fun setAppVolumePercent(percent: Int) {
        clearPendingSystemVolumeSync()
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit {
                it[SettingsKeys.APP_VOLUME_PERCENT] = AppVolume.clampPercent(percent)
            }
        }
    }

    internal suspend fun setDownloadConcurrency(limit: Int) {
        context.settingsDataStore.edit { it[SettingsKeys.DOWNLOAD_CONCURRENCY] = limit.coerceIn(DOWNLOAD_CONCURRENCY_RANGE) }
    }

    internal suspend fun setBottomNavigationOrder(routes: List<String>) {
        context.settingsDataStore.edit { it[SettingsKeys.BOTTOM_NAVIGATION_ORDER] = routes.joinToString(",") }
    }

    suspend fun setAppCacheMaxSizeMb(sizeMb: Int) {
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit {
                it[SettingsKeys.APP_CACHE_MAX_SIZE_MB] = AppCacheLimits.clampSizeMb(sizeMb)
            }
        }
    }

    suspend fun syncAppVolumePercentFromSystem(percent: Int) {
        val clampedPercent = AppVolume.clampPercent(percent)
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit { prefs ->
                val currentPercent = AppVolume.clampPercent(
                    prefs[SettingsKeys.APP_VOLUME_PERCENT] ?: AppVolume.DefaultPercent
                )
                if (currentPercent != clampedPercent) {
                    markPendingSystemVolumeSync(clampedPercent)
                }
                prefs[SettingsKeys.APP_VOLUME_PERCENT] = clampedPercent
            }
        }
    }

    fun consumePendingSystemVolumeSync(percent: Int): Boolean {
        val clampedPercent = AppVolume.clampPercent(percent)
        return synchronized(systemVolumeSyncLock) {
            if (pendingSystemVolumeSyncPercent != clampedPercent) {
                false
            } else {
                pendingSystemVolumeSyncPercent = null
                true
            }
        }
    }

    suspend fun adjustAppVolumePercent(deltaPercent: Int): Int {
        clearPendingSystemVolumeSync()
        return withContext(Dispatchers.IO) {
            var updated = AppVolume.DefaultPercent
            context.settingsDataStore.edit {
                val current = AppVolume.clampPercent(it[SettingsKeys.APP_VOLUME_PERCENT] ?: AppVolume.DefaultPercent)
                updated = AppVolume.adjustPercent(current, deltaPercent)
                it[SettingsKeys.APP_VOLUME_PERCENT] = updated
            }
            updated
        }
    }

    suspend fun setAsmrOneSite(site: Int) {
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit { it[SettingsKeys.ASMR_ONE_SITE] = site }
        }
    }

    suspend fun setPreferredAlbumResourceSource(source: AlbumResourceSource) {
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit { it[SettingsKeys.PREFERRED_ALBUM_RESOURCE_SOURCE] = source.name }
        }
    }

    suspend fun useSystemProxy() {
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit { prefs ->
                prefs[SettingsKeys.NETWORK_PROXY_MODE] = AppProxyMode.SYSTEM.storageValue
            }
        }
    }

    suspend fun setAdvancedProxy(
        mode: AppProxyMode,
        host: String,
        port: Int,
        authenticationEnabled: Boolean,
        username: String,
        password: String
    ): Boolean {
        val normalizedHost = normalizeProxyHost(host) ?: return false
        if (!isValidManualProxy(mode, normalizedHost, port)) return false
        val normalizedUsername = username.trim()
        if (authenticationEnabled && normalizedUsername.isBlank()) return false

        return withContext(Dispatchers.IO) {
            val existingPasswordConfigured = context.proxyPasswordStorage.isConfigured()
            if (authenticationEnabled && password.isEmpty() && !existingPasswordConfigured) {
                return@withContext false
            }

            runCatching {
                when {
                    !authenticationEnabled -> context.proxyPasswordStorage.clear()
                    password.isNotEmpty() -> context.proxyPasswordStorage.save(password)
                }
                context.settingsDataStore.edit { prefs ->
                    prefs[SettingsKeys.NETWORK_PROXY_MODE] = mode.storageValue
                    prefs[SettingsKeys.NETWORK_PROXY_HOST] = normalizedHost
                    prefs[SettingsKeys.NETWORK_PROXY_PORT] = port
                    prefs[SettingsKeys.NETWORK_PROXY_AUTHENTICATION_ENABLED] = authenticationEnabled
                    prefs[SettingsKeys.NETWORK_PROXY_USERNAME] = if (authenticationEnabled) {
                        normalizedUsername
                    } else {
                        ""
                    }
                    prefs[SettingsKeys.NETWORK_PROXY_PASSWORD_CONFIGURED] =
                        authenticationEnabled && context.proxyPasswordStorage.isConfigured()
                    prefs[SettingsKeys.NETWORK_PROXY_CREDENTIAL_VERSION] =
                        (prefs[SettingsKeys.NETWORK_PROXY_CREDENTIAL_VERSION] ?: 0L) + 1L
                }
            }.isSuccess
        }
    }

    suspend fun useSystemDns() {
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit { prefs ->
                prefs.remove(SettingsKeys.CUSTOM_DNS_SERVER)
            }
        }
    }

    suspend fun setCustomDnsServer(address: String): Boolean {
        val normalizedAddress = normalizeDnsServerAddress(address) ?: return false
        withContext(Dispatchers.IO) {
            context.settingsDataStore.edit { prefs ->
                prefs[SettingsKeys.CUSTOM_DNS_SERVER] = normalizedAddress
            }
        }
        return true
    }

    private fun markPendingSystemVolumeSync(percent: Int) {
        synchronized(systemVolumeSyncLock) {
            pendingSystemVolumeSyncPercent = AppVolume.clampPercent(percent)
        }
    }

    private fun clearPendingSystemVolumeSync() {
        synchronized(systemVolumeSyncLock) {
            pendingSystemVolumeSyncPercent = null
        }
    }

}

private fun decodeSearchBlockedKeywords(raw: String?): List<String> {
    if (raw.isNullOrBlank()) return emptyList()
    return normalizeSearchBlockedKeywords(raw.split('\n'))
}

private fun encodeSearchBlockedKeywords(keywords: List<String>): String {
    return normalizeSearchBlockedKeywords(keywords).joinToString(separator = "\n")
}

private fun normalizeSearchBlockedKeywords(keywords: List<String>): List<String> {
    val seen = linkedSetOf<String>()
    val result = mutableListOf<String>()
    keywords.forEach { keyword ->
        val trimmed = keyword.trim()
        if (trimmed.isBlank()) return@forEach
        val key = trimmed.lowercase(Locale.ROOT)
        if (seen.add(key)) {
            result += trimmed
        }
    }
    return result
}
