package com.asmr.player.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import com.asmr.player.cache.AppCacheLimits
import com.asmr.player.data.remote.crawler.AlbumResourceSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SettingsRepositoryTest {
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var repository: SettingsRepository
    private lateinit var proxyPasswordStorage: InMemoryProxyPasswordStorage

    @Before
    fun setUp() {
        dataStore = InMemoryPreferencesDataStore()
        proxyPasswordStorage = InMemoryProxyPasswordStorage()
        repository = SettingsRepository(dataStore, proxyPasswordStorage)
    }

    @Test
    fun bottomNavigationOrder_defaultsForExistingPreferencesAndPersistsWithoutChangingThem() = runBlocking {
        dataStore.edit { it[SettingsKeys.DOWNLOAD_CONCURRENCY] = 4 }
        assertEquals(emptyList<String>(), repository.bottomNavigationOrder.first())

        val customOrder = listOf("groups", "playlist_system/favorites", "library")
        repository.setBottomNavigationOrder(customOrder)

        val recreated = SettingsRepository(dataStore, proxyPasswordStorage)
        assertEquals(customOrder, recreated.bottomNavigationOrder.first())
        assertEquals(4, recreated.downloadConcurrency.first())
    }

    @Test
    fun loadPlaybackRuntimeSettings_returnsDefaultsWhenUnset() = runBlocking {
        assertEquals(PlaybackRuntimeSettings(), repository.loadPlaybackRuntimeSettings())
    }

    @Test
    fun floatingLyricsSettings_ignoreLegacyHorizontalOffsetAndKeepExistingOptions() = runBlocking {
        dataStore.edit {
            it[SettingsKeys.FLOATING_LYRICS_X] = 240
            it[SettingsKeys.FLOATING_LYRICS_Y] = 360
            it[SettingsKeys.FLOATING_LYRICS_SIZE] = 24f
            it[SettingsKeys.FLOATING_LYRICS_BACKGROUND_OPACITY] = 0.5f
        }

        val settings = repository.floatingLyricsSettings.first()
        assertEquals(FloatingLyricsSettings(yOffset = 360, size = 24f, backgroundOpacity = 0.5f), settings)
        repository.updateFloatingLyricsSettings(settings.copy(backgroundOpacity = 0.65f))

        val recreated = SettingsRepository(dataStore, proxyPasswordStorage)
        assertEquals(settings.copy(backgroundOpacity = 0.65f), recreated.floatingLyricsSettings.first())
        assertFalse(dataStore.data.first().contains(SettingsKeys.FLOATING_LYRICS_X))
    }

    @Test
    fun floatingLyricsBackgroundOpacity_supportsTransparentAndOpaqueLimits() = runBlocking {
        assertEquals(0.75f, repository.floatingLyricsSettings.first().backgroundOpacity)
        for ((input, expected) in listOf(-1f to 0f, 0f to 0f, 1f to 1f, 2f to 1f)) {
            repository.updateFloatingLyricsSettings(FloatingLyricsSettings(backgroundOpacity = input))
            assertEquals(expected, repository.floatingLyricsSettings.first().backgroundOpacity)
        }
    }

    @Test
    fun loadPlaybackRuntimeSettings_returnsStoredValues() = runBlocking {
        dataStore.edit { prefs ->
            prefs[SettingsKeys.PAUSE_ON_OUTPUT_DISCONNECT] = false
            prefs[SettingsKeys.RESUME_ON_OUTPUT_CONNECT] = true
            prefs[SettingsKeys.PAUSE_ON_OTHER_AUDIO] = false
            prefs[SettingsKeys.PLAY_FADE_IN_MS] = 1200
            prefs[SettingsKeys.PAUSE_FADE_OUT_MS] = 900
            prefs[SettingsKeys.SFW_HIDE_SYSTEM_CONTROLS] = true
            prefs[SettingsKeys.FLOATING_LYRICS_ENABLED] = true
        }

        assertEquals(
            PlaybackRuntimeSettings(
                pauseOnOutputDisconnect = false,
                resumeOnOutputConnect = true,
                pauseOnOtherAudio = false,
                playFadeInMs = 1200,
                pauseFadeOutMs = 900,
                sfwHideSystemControls = true,
                floatingLyricsEnabled = true
            ),
            repository.loadPlaybackRuntimeSettings()
        )
    }

    @Test
    fun setAsmrOneSite_persistsBackupSelection() = runBlocking {
        repository.setAsmrOneSite(-1)

        assertEquals(-1, repository.asmrOneSite.first())
    }

    @Test
    fun preferredResourceSource_defaultsToAsmrOne() = runBlocking {
        assertEquals(AlbumResourceSource.AsmrOne, repository.preferredAlbumResourceSource.first())
    }

    @Test
    fun preferredResourceSource_survivesRepositoryRecreationWithoutChangingMirror() = runBlocking {
        repository.setAsmrOneSite(-1)
        repository.setPreferredAlbumResourceSource(AlbumResourceSource.JapaneseAsmr)
        val recreated = SettingsRepository(dataStore, proxyPasswordStorage)
        assertEquals(AlbumResourceSource.JapaneseAsmr, recreated.preferredAlbumResourceSource.first())
        assertEquals(-1, recreated.asmrOneSite.first())
        recreated.setPreferredAlbumResourceSource(AlbumResourceSource.AsmrOne)
        assertEquals(AlbumResourceSource.AsmrOne, repository.preferredAlbumResourceSource.first())
    }

    @Test
    fun preferredResourceSource_ignoresUnknownStoredSource() = runBlocking {
        dataStore.edit { it[SettingsKeys.PREFERRED_ALBUM_RESOURCE_SOURCE] = "removed-source" }
        assertEquals(AlbumResourceSource.AsmrOne, repository.preferredAlbumResourceSource.first())
    }

    @Test
    fun setAppVolumePercent_storesClampedPercent() = runBlocking {
        repository.setAppVolumePercent(47)

        assertEquals(48, repository.appVolumePercentValue())
    }

    @Test
    fun setAppVolumePercent_overwritesStoredValue() = runBlocking {
        repository.setAppVolumePercent(72)
        repository.setAppVolumePercent(32)

        assertEquals(32, repository.appVolumePercentValue())
    }

    @Test
    fun syncAppVolumePercentFromSystem_marksNextMatchingValueAsSystemSync() = runBlocking {
        repository.setAppVolumePercent(72)

        repository.syncAppVolumePercentFromSystem(32)

        assertEquals(32, repository.appVolumePercentValue())
        assertEquals(true, repository.consumePendingSystemVolumeSync(32))
        assertEquals(false, repository.consumePendingSystemVolumeSync(32))
    }

    @Test
    fun setAppVolumePercent_clearsPendingSystemSync() = runBlocking {
        repository.syncAppVolumePercentFromSystem(32)

        repository.setAppVolumePercent(48)

        assertEquals(false, repository.consumePendingSystemVolumeSync(32))
    }

    @Test
    fun downloadConcurrency_defaultsForOlderSettingsAndPersistsEachAllowedValue() = runBlocking {
        dataStore.edit { it[SettingsKeys.DOWNLOAD_DIRECTORY_LABEL] = "Existing folder" }

        assertEquals(2, repository.downloadConcurrency.first())
        for (limit in 2..8) {
            repository.setDownloadConcurrency(limit)
            assertEquals(limit, SettingsRepository(dataStore).downloadConcurrency.first())
        }
        assertEquals("Existing folder", dataStore.data.first()[SettingsKeys.DOWNLOAD_DIRECTORY_LABEL])
    }

    @Test
    fun downloadConcurrency_staysWithinSupportedLimits() = runBlocking {
        dataStore.edit { it[SettingsKeys.DOWNLOAD_CONCURRENCY] = 1 }
        assertEquals(2, repository.downloadConcurrency.first())
        repository.setDownloadConcurrency(9)
        assertEquals(8, dataStore.data.first()[SettingsKeys.DOWNLOAD_CONCURRENCY])
    }

    @Test
    fun appCacheMaxSizeMb_defaultsTo150() = runBlocking {
        assertEquals(AppCacheLimits.DefaultSizeMb, repository.appCacheMaxSizeMb.first())
    }

    @Test
    fun setAppCacheMaxSizeMb_clampsToSupportedRange() = runBlocking {
        repository.setAppCacheMaxSizeMb(1)
        assertEquals(AppCacheLimits.MinSizeMb, repository.appCacheMaxSizeMb.first())

        repository.setAppCacheMaxSizeMb(2_000)
        assertEquals(AppCacheLimits.MaxSizeMb, repository.appCacheMaxSizeMb.first())
    }

    @Test
    fun clearSleepTimer_skipsDataStoreWriteWhenAlreadyCleared() = runBlocking {
        val inMemoryDataStore = dataStore as InMemoryPreferencesDataStore

        repository.clearSleepTimer()

        assertEquals(0, inMemoryDataStore.updateCount)

        repository.setSleepTimerEndAtMs(1_000L)
        repository.clearSleepTimer()

        assertEquals(0L, repository.sleepTimerEndAtMs.first())
        assertEquals(2, inMemoryDataStore.updateCount)
    }

    @Test
    fun deepSeekTranslationSettings_defaultToThinkingDisabled() = runBlocking {
        val defaults = repository.loadDeepSeekTranslationSettings()
        assertFalse(defaults.thinkingEnabled)
        assertEquals(DeepSeekTranslationSettings(), defaults)
        assertEquals(
            listOf("low", "high", "max"),
            DeepSeekReasoningEffort.entries.map { it.wireValue }
        )
    }

    @Test
    fun deepSeekTranslationSettings_persistToggleAndMaxEffort() = runBlocking {
        repository.setDeepSeekThinkingEnabled(false)
        repository.setDeepSeekReasoningEffort(DeepSeekReasoningEffort.MAX)

        assertEquals(
            DeepSeekTranslationSettings(
                thinkingEnabled = false,
                reasoningEffort = DeepSeekReasoningEffort.MAX
            ),
            repository.deepSeekTranslationSettings.first()
        )
    }

    @Test
    fun deepSeekTranslationSettings_persistLowEffort() = runBlocking {
        repository.setDeepSeekReasoningEffort(DeepSeekReasoningEffort.LOW)

        assertEquals(
            DeepSeekReasoningEffort.LOW,
            repository.loadDeepSeekTranslationSettings().reasoningEffort
        )
    }

    @Test
    fun deepSeekTranslationSettings_fallBackToHighForUnknownEffort() = runBlocking {
        dataStore.edit { prefs ->
            prefs[SettingsKeys.DEEPSEEK_REASONING_EFFORT] = "unknown"
        }

        assertEquals(
            DeepSeekReasoningEffort.HIGH,
            repository.loadDeepSeekTranslationSettings().reasoningEffort
        )
    }

    @Test
    fun equalizerSettings_includeSceneEffectDefaultsAndStoredValues() = runBlocking {
        val defaults = repository.equalizerSettings.first()
        assertFalse(defaults.sceneEffectEnabled)
        assertEquals(SceneEffectPresets.DefaultPresetId, defaults.sceneEffectPresetId)
        assertEquals(SceneEffectPresets.DefaultAmount, defaults.sceneEffectAmount)
        assertEquals(true, defaults.sceneEffectExpanded)

        repository.updateEqualizerSettings(
            defaults.copy(
                sceneEffectEnabled = true,
                sceneEffectPresetId = "tunnel",
                sceneEffectAmount = 73,
                sceneEffectExpanded = false
            )
        )

        val stored = repository.equalizerSettings.first()
        assertEquals(true, stored.sceneEffectEnabled)
        assertEquals("tunnel", stored.sceneEffectPresetId)
        assertEquals(73, stored.sceneEffectAmount)
        assertEquals(false, stored.sceneEffectExpanded)
    }

    @Test
    fun searchBlockedKeywords_defaultToEmptyList() = runBlocking {
        assertEquals(emptyList<String>(), repository.searchBlockedKeywords.first())
    }

    @Test
    fun addSearchBlockedKeyword_trimsIgnoresBlankAndDeduplicatesIgnoringCase() = runBlocking {
        repository.addSearchBlockedKeyword("  言语侵犯  ")
        repository.addSearchBlockedKeyword("")
        repository.addSearchBlockedKeyword("言语侵犯")
        repository.addSearchBlockedKeyword("VOICE")
        repository.addSearchBlockedKeyword("voice")

        assertEquals(listOf("言语侵犯", "VOICE"), repository.searchBlockedKeywords.first())
    }

    @Test
    fun removeSearchBlockedKeyword_removesIgnoringCase() = runBlocking {
        repository.addSearchBlockedKeyword("言语侵犯")
        repository.addSearchBlockedKeyword("VOICE")

        repository.removeSearchBlockedKeyword("voice")

        assertEquals(listOf("言语侵犯"), repository.searchBlockedKeywords.first())
    }

    @Test
    fun networkRouteSettings_defaultToSystemNetwork() = runBlocking {
        assertEquals(NetworkRouteSettings(), repository.networkRouteSettings.first())
    }

    @Test
    fun advancedProxy_persistsNormalizedManualRoute() = runBlocking {
        assertEquals(
            true,
            repository.setAdvancedProxy(
                mode = AppProxyMode.SOCKS5,
                host = " [::1] ",
                port = 1080,
                authenticationEnabled = false,
                username = "",
                password = ""
            )
        )

        val settings = repository.networkRouteSettings.first()
        assertEquals(AppProxyMode.SOCKS5, settings.proxyMode)
        assertEquals("::1", settings.proxyHost)
        assertEquals(1080, settings.proxyPort)
    }

    @Test
    fun advancedProxy_encryptsCredentialsAndRetainsSavedPasswordWhenBlank() = runBlocking {
        assertEquals(
            true,
            repository.setAdvancedProxy(
                mode = AppProxyMode.HTTP,
                host = "proxy.example.com",
                port = 8080,
                authenticationEnabled = true,
                username = " user ",
                password = "secret password"
            )
        )

        val first = repository.networkRouteSettings.first()
        assertTrue(first.proxyAuthenticationEnabled)
        assertEquals("user", first.proxyUsername)
        assertTrue(first.proxyPasswordConfigured)
        assertEquals("secret password", proxyPasswordStorage.read())

        assertEquals(
            true,
            repository.setAdvancedProxy(
                mode = AppProxyMode.HTTP,
                host = "proxy.example.com",
                port = 8080,
                authenticationEnabled = true,
                username = "user",
                password = ""
            )
        )
        assertEquals("secret password", proxyPasswordStorage.read())
        assertEquals(2L, repository.networkRouteSettings.first().proxyCredentialVersion)
    }

    @Test
    fun advancedProxy_disablingAuthenticationClearsSavedPassword() = runBlocking {
        repository.setAdvancedProxy(
            AppProxyMode.HTTP,
            "proxy.example.com",
            8080,
            true,
            "user",
            "secret"
        )

        repository.setAdvancedProxy(
            AppProxyMode.HTTP,
            "proxy.example.com",
            8080,
            false,
            "",
            ""
        )

        assertFalse(repository.networkRouteSettings.first().proxyAuthenticationEnabled)
        assertEquals("", proxyPasswordStorage.read())
    }

    @Test
    fun dnsServer_persistsNormalizedAddressAndCanReturnToSystem() = runBlocking {
        assertEquals(true, repository.setCustomDnsServer(" 223.005.5.5 "))
        assertEquals("223.5.5.5", repository.networkRouteSettings.first().customDnsServer)

        repository.useSystemDns()
        assertEquals("", repository.networkRouteSettings.first().customDnsServer)
    }

    private suspend fun SettingsRepository.appVolumePercentValue(): Int {
        return appVolumePercent.first()
    }

    private class InMemoryPreferencesDataStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val updateMutex = Mutex()
        var updateCount: Int = 0
            private set

        override val data: StateFlow<Preferences> = state

        override suspend fun updateData(
            transform: suspend (t: Preferences) -> Preferences
        ): Preferences = updateMutex.withLock {
            updateCount += 1
            transform(state.value).also { state.value = it }
        }
    }
}
