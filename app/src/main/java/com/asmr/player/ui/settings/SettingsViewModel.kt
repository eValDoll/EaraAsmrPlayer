package com.asmr.player.ui.settings

import com.asmr.player.nas.LibrarySwitchActivity
import com.asmr.player.nas.LibraryWorkspace
import com.asmr.player.nas.WebDavLocation
import com.asmr.player.util.LocalFileOperation
import com.asmr.player.util.LocalFileOperationCoordinator
import com.asmr.player.i18n.appString
import com.asmr.player.R
import android.content.Context
import android.os.Environment
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.asmr.player.BuildConfig
import com.asmr.player.cache.AppCacheManager
import com.asmr.player.cache.AppCacheState
import com.asmr.player.data.local.datastore.SettingsDataStore
import com.asmr.player.data.remote.NetworkHeaders
import com.asmr.player.data.remote.download.DownloadDestination
import com.asmr.player.data.remote.download.DownloadDestinationStore
import com.asmr.player.data.remote.download.DownloadDirectoryChangeResult
import com.asmr.player.data.remote.download.DownloadDirectoryCoordinator
import com.asmr.player.data.remote.download.DownloadQueueCoordinator
import com.asmr.player.data.remote.update.GitHubUpdateClient
import com.asmr.player.data.remote.update.UpdateRelease
import com.asmr.player.data.settings.CoverPreviewMode
import com.asmr.player.data.settings.DEFAULT_DOWNLOAD_CONCURRENCY
import com.asmr.player.data.settings.DeepSeekReasoningEffort
import com.asmr.player.data.settings.DeepSeekTranslationSettings
import com.asmr.player.data.settings.AppProxyMode
import com.asmr.player.data.settings.FloatingLyricsSettings
import com.asmr.player.data.settings.LyricsPageSettings
import com.asmr.player.data.settings.NetworkRouteSettings
import com.asmr.player.data.settings.NowPlayingLyricsSettings
import com.asmr.player.data.settings.PlayerBackgroundMode
import com.asmr.player.data.settings.SettingsRepository
import com.asmr.player.subtitle.SubtitleModelDownloadSource
import com.asmr.player.subtitle.SubtitleModelRepository
import com.asmr.player.subtitle.SubtitleModelState
import com.asmr.player.subtitle.TranslationApiStore
import com.asmr.player.subtitle.TranslationApiSettings
import com.asmr.player.subtitle.CustomThinkingMode
import com.asmr.player.subtitle.CustomReasoningEffort
import com.asmr.player.subtitle.TranslationProvider
import com.asmr.player.util.AppErrorMessageFormatter
import com.asmr.player.subtitle.DeepSeekAccountRepository
import com.asmr.player.subtitle.CustomTranslationUsageRepository
import com.asmr.player.subtitle.TranslationModelsClient
import com.asmr.player.subtitle.customTranslationUsageIdentity
import com.asmr.player.subtitle.translationModelsUrl
import com.asmr.player.subtitle.DEEPSEEK_TRANSLATION_BASE_URL
import com.asmr.player.di.DEEPSEEK_HTTP_CLIENT
import com.asmr.player.util.MessageManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Named
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

enum class UpdateCheckSource {
    Manual,
    Automatic
}

private const val UPDATE_APK_PREFIX = "eara-"
private const val UPDATE_APK_SUFFIX = ".apk"

internal data class DeepSeekApiKeyUiState(
    val configured: Boolean = false,
    val saving: Boolean = false,
    val errorMessage: String? = null,
    val saveVersion: Long = 0L
)

internal data class TranslationApiUiState(
    val settings: TranslationApiSettings = TranslationApiSettings(),
    val loaded: Boolean = false,
    val saving: Boolean = false,
    val saveVersion: Long = 0L
)

sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data class Checking(val source: UpdateCheckSource = UpdateCheckSource.Manual) : AppUpdateState
    data class UpToDate(
        val latestVersionName: String,
        val source: UpdateCheckSource = UpdateCheckSource.Manual
    ) : AppUpdateState
    data class UpdateAvailable(
        val release: UpdateRelease,
        val source: UpdateCheckSource = UpdateCheckSource.Manual
    ) : AppUpdateState
    data class Downloading(
        val release: UpdateRelease,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val source: UpdateCheckSource = UpdateCheckSource.Manual
    ) : AppUpdateState
    data class ReadyToInstall(
        val release: UpdateRelease,
        val apkPath: String,
        val source: UpdateCheckSource = UpdateCheckSource.Manual
    ) : AppUpdateState
    data class Failed(
        val message: String,
        val source: UpdateCheckSource = UpdateCheckSource.Manual
    ) : AppUpdateState
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val settingsDataStore: SettingsDataStore,
    private val appCacheManager: AppCacheManager,
    private val okHttpClient: OkHttpClient,
    private val deepSeekAccountRepository: DeepSeekAccountRepository,
    private val customTranslationUsageRepository: CustomTranslationUsageRepository,
    @Named(DEEPSEEK_HTTP_CLIENT) translationHttpClient: OkHttpClient,
    private val downloadDestinationStore: DownloadDestinationStore,
    private val downloadDirectoryCoordinator: DownloadDirectoryCoordinator,
    private val playerConnection: com.asmr.player.playback.PlayerConnection,
    private val messageManager: MessageManager,
    @ApplicationContext private val context: Context
) : ViewModel() {
    private val subtitleModelRepository = SubtitleModelRepository.get(context)
    private val translationApiStore = TranslationApiStore.get(context)
    private val translationModelsClient = TranslationModelsClient(translationHttpClient)
    private val customUsageIdentity = MutableStateFlow<String?>(null)
    internal val customTranslationTokenTotal = combine(customUsageIdentity, customTranslationUsageRepository.totals) { identity, totals ->
        totals[identity] ?: 0L
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    private fun refreshCustomUsageIdentity() {
        customTranslationUsageRepository.load()
        customUsageIdentity.value = translationApiStore.readCustomConfiguration()?.let(::customTranslationUsageIdentity)
    }

    val downloadDestination: StateFlow<DownloadDestination> = downloadDestinationStore.destination
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            downloadDestinationStore.defaultDestination(),
        )

    internal val downloadConcurrency = settingsRepository.downloadConcurrency
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DEFAULT_DOWNLOAD_CONCURRENCY)

    internal fun setDownloadConcurrency(limit: Int) {
        viewModelScope.launch {
            settingsRepository.setDownloadConcurrency(limit)
            DownloadQueueCoordinator.requestSchedule(context)
        }
    }

    internal val bottomNavigationOrder = settingsRepository.bottomNavigationOrder

    internal fun setBottomNavigationOrder(routes: List<String>) {
        viewModelScope.launch { settingsRepository.setBottomNavigationOrder(routes) }
    }

    internal fun switchLibrary(location: WebDavLocation?, password: String) {
        viewModelScope.launch {
            val lease = LocalFileOperationCoordinator.shared.tryAcquire(LocalFileOperation.CHANGE_DIRECTORY)
            if (lease == null) {
                messageManager.showError(appString(R.string.library_busy))
                return@launch
            }
            try {
                playerConnection.pauseAndSave()
                withContext(Dispatchers.IO) { LibraryWorkspace.select(context, location, password) }
                LibrarySwitchActivity.launch(context)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                messageManager.showError(appString(R.string.webdav_switch_failed))
            } finally {
                lease.close()
            }
        }
    }

    fun requestDownloadDirectoryChange(onAllowed: () -> Unit) {
        viewModelScope.launch {
            if (withContext(Dispatchers.IO) { downloadDirectoryCoordinator.hasUnfinishedDownloads() }) {
                messageManager.showError(appString(R.string.ui_please_complete_or_delete_unfinished_tasks_first))
            } else {
                onAllowed()
            }
        }
    }

    fun changeDownloadDirectory(destination: DownloadDestination, onChanged: () -> Unit = {}) {
        viewModelScope.launch {
            when (withContext(Dispatchers.IO) {
                downloadDirectoryCoordinator.changeDestination(destination)
            }) {
                DownloadDirectoryChangeResult.Changed -> {
                    messageManager.showInfo(appString(R.string.ui_the_download_directory_has_been_switched_and_the))
                    onChanged()
                }
                DownloadDirectoryChangeResult.Unchanged -> messageManager.showInfo(appString(R.string.ui_the_download_directory_is_currently_in_use))
                DownloadDirectoryChangeResult.BlockedByUnfinishedTasks -> {
                    messageManager.showError(appString(R.string.ui_please_complete_or_delete_unfinished_tasks_first))
                }
                DownloadDirectoryChangeResult.BlockedByLocalFileOperation -> {
                    messageManager.showInfo(com.asmr.player.util.LocalFileOperationCoordinator.BUSY_MESSAGE)
                }
                DownloadDirectoryChangeResult.DirectoryUnavailable -> {
                    messageManager.showError(appString(R.string.ui_the_download_directory_is_unavailable_please_select_again))
                }
                is DownloadDirectoryChangeResult.Failed -> {
                    messageManager.showError(appString(R.string.ui_failed_to_switch_download_directory))
                }
            }
        }
    }

    val floatingLyricsEnabled: StateFlow<Boolean> = settingsRepository.floatingLyricsEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val floatingLyricsSettings: StateFlow<FloatingLyricsSettings> = settingsRepository.floatingLyricsSettings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FloatingLyricsSettings())

    val lyricsPageSettings: StateFlow<LyricsPageSettings> = settingsDataStore.lyricsPageSettings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LyricsPageSettings())

    val nowPlayingLyricsSettings: StateFlow<NowPlayingLyricsSettings> = settingsDataStore.nowPlayingLyricsSettings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NowPlayingLyricsSettings())

    val dynamicPlayerHueEnabled: StateFlow<Boolean> = settingsDataStore.dynamicPlayerHueEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val themeMode: StateFlow<String> = settingsDataStore.theme
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "system")

    val staticHueArgb: StateFlow<Int?> = settingsDataStore.staticHueArgb
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val staticHueArgbLight: StateFlow<Int?> = settingsDataStore.staticHueArgbLight
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val staticHueArgbDark: StateFlow<Int?> = settingsDataStore.staticHueArgbDark
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val playerBackgroundMode: StateFlow<PlayerBackgroundMode> = settingsDataStore.playerBackgroundMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlayerBackgroundMode.Theme)

    val coverBackgroundEnabled: StateFlow<Boolean> = settingsDataStore.coverBackgroundEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val dynamicFlowingBackgroundEnabled: StateFlow<Boolean> = settingsDataStore.dynamicFlowingBackgroundEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val coverBackgroundClarity: StateFlow<Float> = settingsDataStore.coverBackgroundClarity
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0.35f)

    val coverPreviewMode: StateFlow<CoverPreviewMode> = settingsDataStore.coverPreviewMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CoverPreviewMode.Disabled)

    val autoUpdateCheckEnabled: StateFlow<Boolean> = settingsDataStore.autoUpdateCheckEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val pauseOnOutputDisconnect: StateFlow<Boolean> = settingsRepository.pauseOnOutputDisconnect
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val resumeOnOutputConnect: StateFlow<Boolean> = settingsRepository.resumeOnOutputConnect
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val pauseOnOtherAudio: StateFlow<Boolean> = settingsRepository.pauseOnOtherAudio
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val playFadeInMs: StateFlow<Int> = settingsRepository.playFadeInMs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 500)

    val pauseFadeOutMs: StateFlow<Int> = settingsRepository.pauseFadeOutMs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 500)

    val sfwHideSystemControls: StateFlow<Boolean> = settingsRepository.sfwHideSystemControls
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val searchBlockedKeywords: StateFlow<List<String>> = settingsRepository.searchBlockedKeywords
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val networkRouteSettings: StateFlow<NetworkRouteSettings> = settingsRepository.networkRouteSettings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NetworkRouteSettings())

    internal val deepSeekTranslationSettings: StateFlow<DeepSeekTranslationSettings> =
        settingsRepository.deepSeekTranslationSettings.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            DeepSeekTranslationSettings()
        )

    val appCacheState: StateFlow<AppCacheState> = appCacheManager.state
    internal val subtitleModelState: StateFlow<SubtitleModelState> = subtitleModelRepository.state
    private val _deepSeekApiKeyState = MutableStateFlow(DeepSeekApiKeyUiState())
    internal val deepSeekApiKeyState = _deepSeekApiKeyState.asStateFlow()
    internal val deepSeekAccountState = deepSeekAccountRepository.state
    private val _translationApiState = MutableStateFlow(TranslationApiUiState())
    internal val translationApiState = _translationApiState.asStateFlow()

    private val updateClient = GitHubUpdateClient(okHttpClient)
    private val _updateState = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val updateState = _updateState.asStateFlow()
    private var updateJob: Job? = null
    private var automaticCheckStarted = false
    private var settingsDataPrepared = false

    fun prepareSettingsData() {
        if (settingsDataPrepared) return
        settingsDataPrepared = true
        viewModelScope.launch(Dispatchers.IO) {
            val settings = translationApiStore.readSettings()
            refreshCustomUsageIdentity()
            _translationApiState.value = TranslationApiUiState(settings = settings, loaded = true)
            val apiKey = translationApiStore.readDeepSeekKey()
            val configured = apiKey.isNotBlank()
            _deepSeekApiKeyState.value = _deepSeekApiKeyState.value.copy(configured = configured)
            if (configured && settings.provider == TranslationProvider.DEEPSEEK) {
                deepSeekAccountRepository.bindApiKey(apiKey)
                deepSeekAccountRepository.refreshBalance(apiKey)
            }
        }
    }

    fun setFloatingLyricsEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setFloatingLyricsEnabled(enabled) }
    }

    fun updateFloatingLyricsSettings(settings: FloatingLyricsSettings) {
        viewModelScope.launch { settingsRepository.updateFloatingLyricsSettings(settings) }
    }

    fun updateLyricsPageSettings(settings: LyricsPageSettings) {
        viewModelScope.launch { settingsDataStore.setLyricsPageSettings(settings) }
    }

    fun updateNowPlayingLyricsSettings(settings: NowPlayingLyricsSettings) {
        viewModelScope.launch { settingsDataStore.setNowPlayingLyricsSettings(settings) }
    }

    fun setDynamicPlayerHueEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsDataStore.setDynamicPlayerHueEnabled(enabled) }
    }

    fun setThemeMode(mode: String) {
        viewModelScope.launch { settingsDataStore.setTheme(mode) }
    }

    fun setStaticHueArgb(argb: Int?) {
        viewModelScope.launch { settingsDataStore.setStaticHueArgb(argb) }
    }

    fun setPlayerBackgroundMode(mode: PlayerBackgroundMode) {
        viewModelScope.launch { settingsDataStore.setPlayerBackgroundMode(mode) }
    }

    fun setCoverBackgroundEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsDataStore.setCoverBackgroundEnabled(enabled) }
    }

    fun setDynamicFlowingBackgroundEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsDataStore.setDynamicFlowingBackgroundEnabled(enabled) }
    }

    fun setCoverBackgroundClarity(clarity: Float) {
        viewModelScope.launch { settingsDataStore.setCoverBackgroundClarity(clarity) }
    }

    fun setCoverPreviewMode(mode: CoverPreviewMode) {
        viewModelScope.launch { settingsDataStore.setCoverPreviewMode(mode) }
    }

    fun setPauseOnOutputDisconnect(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setPauseOnOutputDisconnect(enabled) }
    }

    fun openSystemAudioEffects() {
        if (!openSystemAudioEffectsSettings(context)) {
            messageManager.showError(appString(R.string.ui_unable_to_open_system_sound_settings))
        }
    }

    fun setResumeOnOutputConnect(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setResumeOnOutputConnect(enabled) }
    }

    fun setPauseOnOtherAudio(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setPauseOnOtherAudio(enabled) }
    }

    fun setPlayFadeInMs(durationMs: Int) {
        viewModelScope.launch { settingsRepository.setPlayFadeInMs(durationMs) }
    }

    fun setPauseFadeOutMs(durationMs: Int) {
        viewModelScope.launch { settingsRepository.setPauseFadeOutMs(durationMs) }
    }

    fun setSfwHideSystemControls(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setSfwHideSystemControls(enabled) }
    }

    fun addSearchBlockedKeyword(keyword: String) {
        viewModelScope.launch { settingsRepository.addSearchBlockedKeyword(keyword) }
    }

    fun removeSearchBlockedKeyword(keyword: String) {
        viewModelScope.launch { settingsRepository.removeSearchBlockedKeyword(keyword) }
    }

    fun useSystemProxy() {
        viewModelScope.launch { settingsRepository.useSystemProxy() }
    }

    fun setAdvancedProxy(
        mode: AppProxyMode,
        host: String,
        port: Int,
        authenticationEnabled: Boolean,
        username: String,
        password: String
    ) {
        viewModelScope.launch {
            settingsRepository.setAdvancedProxy(
                mode = mode,
                host = host,
                port = port,
                authenticationEnabled = authenticationEnabled,
                username = username,
                password = password
            )
        }
    }

    fun useSystemDns() {
        viewModelScope.launch { settingsRepository.useSystemDns() }
    }

    fun setCustomDnsServer(address: String) {
        viewModelScope.launch { settingsRepository.setCustomDnsServer(address) }
    }

    fun setAppCacheMaxSizeMb(sizeMb: Int) {
        viewModelScope.launch { settingsRepository.setAppCacheMaxSizeMb(sizeMb) }
    }

    fun refreshAppCacheSize() {
        appCacheManager.refreshSize()
    }

    fun clearAppCache() {
        appCacheManager.clearCache()
    }

    internal fun downloadSubtitleModel(
        modelId: String,
        source: SubtitleModelDownloadSource
    ) {
        runCatching { subtitleModelRepository.enqueueDownload(modelId, source) }
            .onFailure { error ->
                subtitleModelRepository.updateFailure(
                    modelId,
                    source,
                    error.message?.takeIf { it.isNotBlank() } ?: appString(R.string.ui_unable_to_start_model_download)
                )
            }
    }

    fun cancelSubtitleModelDownload() {
        viewModelScope.launch { subtitleModelRepository.cancelDownload() }
    }

    fun selectSubtitleModel(modelId: String) {
        subtitleModelRepository.selectModel(modelId)
    }

    fun deleteSubtitleModel(modelId: String) {
        viewModelScope.launch { subtitleModelRepository.deleteModel(modelId) }
    }

    fun clearSubtitleModelFailure(modelId: String) {
        subtitleModelRepository.clearFailure(modelId)
    }

    internal fun saveDeepSeekApiKey(apiKey: String) {
        val normalized = apiKey.trim()
        if (normalized.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            _deepSeekApiKeyState.value = _deepSeekApiKeyState.value.copy(
                saving = true,
                errorMessage = null
            )
            val saved = runCatching { translationApiStore.saveDeepSeekKey(normalized) }.isSuccess
            if (saved) {
                deepSeekAccountRepository.bindApiKey(normalized)
                val current = _deepSeekApiKeyState.value
                _deepSeekApiKeyState.value = current.copy(
                    configured = true,
                    saving = false,
                    errorMessage = null,
                    saveVersion = current.saveVersion + 1L
                )
                deepSeekAccountRepository.refreshBalance(normalized)
            } else {
                _deepSeekApiKeyState.value = _deepSeekApiKeyState.value.copy(
                    saving = false,
                    errorMessage = appString(R.string.ui_api_key_failed_to_save)
                )
            }
        }
    }

    internal fun setDeepSeekThinkingEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setDeepSeekThinkingEnabled(enabled) }
    }

    internal fun selectTranslationProvider(provider: TranslationProvider) {
        updateTranslationApi { translationApiStore.selectProvider(provider) }
    }

    internal fun selectDeepSeekModel(model: String) {
        updateTranslationApi { translationApiStore.saveDeepSeekModel(model) }
    }

    internal suspend fun loadDeepSeekModels(apiKey: String): List<String>? =
        loadTranslationModels("DeepSeek") {
            val key = apiKey.trim().ifBlank { translationApiStore.readDeepSeekKey() }
            translationModelsClient.loadModels(DEEPSEEK_TRANSLATION_BASE_URL, key)
        }

    internal suspend fun loadCustomTranslationModels(baseUrl: String, apiKey: String): List<String>? =
        loadTranslationModels(appString(R.string.ui_custom_translation_service)) {
            val key = apiKey.trim().ifBlank {
                val saved = translationApiStore.readCustomConfiguration()
                require(saved != null) { appString(R.string.ui_enter_an_api_key_first) }
                require(translationModelsUrl(saved.baseUrl) == translationModelsUrl(baseUrl)) {
                    appString(R.string.ui_api_url_changed_enter_your_api_key_again)
                }
                saved.apiKey
            }
            translationModelsClient.loadModels(baseUrl, key)
        }

    private suspend fun loadTranslationModels(
        service: String,
        load: suspend () -> List<String>
    ): List<String>? = try {
        withContext(Dispatchers.IO) { load() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        messageManager.showError(translationModelListError(service, error))
        null
    }

    internal fun saveCustomTranslationApi(
        baseUrl: String,
        model: String,
        apiKey: String,
        maxOutputTokens: Int,
        thinkingMode: CustomThinkingMode,
        reasoningEffort: CustomReasoningEffort,
    ) {
        updateTranslationApi {
            translationApiStore.saveCustom(baseUrl, model, apiKey, maxOutputTokens, thinkingMode, reasoningEffort)
        }
    }

    private fun updateTranslationApi(save: () -> Unit) {
        val current = _translationApiState.value
        if (!current.loaded || current.saving) return
        _translationApiState.value = current.copy(saving = true)
        viewModelScope.launch {
            try {
                val settings = withContext(Dispatchers.IO) {
                    save()
                    refreshCustomUsageIdentity()
                    translationApiStore.readSettings()
                }
                _translationApiState.value = current.copy(
                    settings = settings, saving = false, saveVersion = current.saveVersion + 1L
                )
                messageManager.showSuccess(appString(R.string.ui_translation_settings_saved))
                if (settings.provider == TranslationProvider.DEEPSEEK) {
                    val key = withContext(Dispatchers.IO) { translationApiStore.readDeepSeekKey() }
                    if (key.isNotBlank()) deepSeekAccountRepository.refreshBalance(key)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _translationApiState.value = current.copy(saving = false)
                messageManager.showError(error.message ?: appString(R.string.ui_unable_to_save_translation_settings))
            }
        }
    }

    internal fun setDeepSeekReasoningEffort(effort: DeepSeekReasoningEffort) {
        viewModelScope.launch { settingsRepository.setDeepSeekReasoningEffort(effort) }
    }

    internal fun setDeepSeekFinalPolishEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setDeepSeekFinalPolishEnabled(enabled) }
    }

    fun setAutoUpdateCheckEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsDataStore.setAutoUpdateCheckEnabled(enabled) }
    }

    fun disableAutoUpdateCheck() {
        setAutoUpdateCheckEnabled(false)
        val cur = _updateState.value
        if (cur is AppUpdateState.UpdateAvailable && cur.source == UpdateCheckSource.Automatic) {
            _updateState.value = AppUpdateState.Idle
        }
    }

    fun checkUpdate() {
        startUpdateCheck(UpdateCheckSource.Manual)
    }

    fun checkUpdateAutomatically() {
        if (automaticCheckStarted) return
        automaticCheckStarted = true
        val cur = _updateState.value
        if (cur is AppUpdateState.Checking || cur is AppUpdateState.Downloading) return
        updateJob = viewModelScope.launch(Dispatchers.IO) {
            if (!settingsDataStore.autoUpdateCheckEnabled.first()) return@launch
            performUpdateCheck(UpdateCheckSource.Automatic)
        }
    }

    private fun startUpdateCheck(source: UpdateCheckSource) {
        val cur = _updateState.value
        if (cur is AppUpdateState.Checking || cur is AppUpdateState.Downloading) return
        updateJob?.cancel()
        updateJob = viewModelScope.launch(Dispatchers.IO) {
            performUpdateCheck(source)
        }
    }

    private suspend fun performUpdateCheck(source: UpdateCheckSource) {
        _updateState.value = AppUpdateState.Checking(source)
        try {
            val release =
                updateClient.fetchLatestRelease(
                    owner = BuildConfig.UPDATE_REPO_OWNER,
                    repo = BuildConfig.UPDATE_REPO_NAME
            )
            val currentVersion = BuildConfig.VERSION_NAME
            val newer = updateClient.isNewerThanCurrent(release.versionName, currentVersion)
            _updateState.value = if (newer) {
                AppUpdateState.UpdateAvailable(release, source)
            } else {
                AppUpdateState.UpToDate(latestVersionName = release.versionName, source = source)
            }
        } catch (e: Exception) {
            val msg = e.message?.trim().orEmpty().ifBlank { appString(R.string.ui_check_for_updates_failed) }
            _updateState.value = AppUpdateState.Failed(msg, source)
        }
    }

    fun downloadLatestApk() {
        val state = _updateState.value
        val available = state as? AppUpdateState.UpdateAvailable ?: return
        val release = available.release
        val source = available.source
        updateJob?.cancel()
        updateJob = viewModelScope.launch(Dispatchers.IO) {
            _updateState.value = AppUpdateState.Downloading(release, 0L, 0L, source)
            var targetFile: File? = null
            var touchedTargetFile = false
            try {
                val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
                val safeTag = release.tagName.replace(Regex("""[\\/:*?"<>|]"""), "_").ifBlank { "latest" }
                val file = File(dir, "$UPDATE_APK_PREFIX$safeTag$UPDATE_APK_SUFFIX")
                targetFile = file
                cleanupStaleUpdateApks(dir, file)
                val req = Request.Builder()
                    .url(release.apkUrl)
                    .header("User-Agent", "Eara-Android")
                    .header(NetworkHeaders.HEADER_SILENT_IO_ERROR, NetworkHeaders.SILENT_IO_ERROR_ON)
                    .get()
                    .build()

                okHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw IllegalStateException(appString(R.string.ui_download_failed, resp.code, resp.message))
                    }
                    val body = resp.body ?: throw IllegalStateException(appString(R.string.ui_download_failed_empty_response_body))
                    val total = body.contentLength().coerceAtLeast(0L)
                    val input = body.byteStream()
                    touchedTargetFile = true
                    FileOutputStream(file).use { out ->
                        val buf = ByteArray(256 * 1024)
                        var read: Int
                        var downloaded = 0L
                        var lastEmit = 0L
                        while (true) {
                            read = input.read(buf)
                            if (read <= 0) break
                            out.write(buf, 0, read)
                            downloaded += read.toLong()
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastEmit >= 200L) {
                                _updateState.value = AppUpdateState.Downloading(
                                    release = release,
                                    downloadedBytes = downloaded,
                                    totalBytes = total,
                                    source = source
                                )
                                lastEmit = now
                            }
                        }
                        out.flush()
                        _updateState.value = AppUpdateState.Downloading(
                            release = release,
                            downloadedBytes = downloaded,
                            totalBytes = total,
                            source = source
                        )
                    }
                }

                val ok = withContext(Dispatchers.IO) { file.exists() && file.length() > 0L }
                if (!ok) throw IllegalStateException(appString(R.string.ui_download_file_is_invalid))
                _updateState.value = AppUpdateState.ReadyToInstall(release, apkPath = file.absolutePath, source = source)
            } catch (e: Exception) {
                if (touchedTargetFile) {
                    runCatching { targetFile?.takeIf { it.exists() }?.delete() }
                }
                val msg = e.message?.trim().orEmpty().ifBlank { appString(R.string.ui_download_failed_e0dab2) }
                _updateState.value = AppUpdateState.Failed(msg, source)
            }
        }
    }

    private fun cleanupStaleUpdateApks(dir: File, keepFile: File) {
        dir.listFiles { file ->
            file.isFile &&
                file.name.startsWith(UPDATE_APK_PREFIX) &&
                file.name.endsWith(UPDATE_APK_SUFFIX) &&
                file.absolutePath != keepFile.absolutePath
        }?.forEach { staleFile ->
            runCatching { staleFile.delete() }
        }
    }

    fun resetUpdateState() {
        val cur = _updateState.value
        if (cur is AppUpdateState.Checking || cur is AppUpdateState.Downloading) return
        _updateState.value = AppUpdateState.Idle
    }
}

internal fun translationModelListError(service: String, error: Exception): String {
    val reason = AppErrorMessageFormatter.sanitize(error.message.orEmpty(), appString(R.string.retry_later))
    return appString(R.string.model_list_error, service, reason)
}
