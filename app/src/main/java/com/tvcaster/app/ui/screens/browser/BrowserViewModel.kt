package com.tvcaster.app.ui.screens.browser

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.tvcaster.app.BuildConfig
import com.tvcaster.app.block.HostBlocker
import com.tvcaster.app.browser.BrowserEvent
import com.tvcaster.app.browser.BrowserTab
import com.tvcaster.app.browser.FullscreenViewState
import com.tvcaster.app.browser.TabManager
import com.tvcaster.app.browser.UserAgentMode
import com.tvcaster.app.cast.CastDevice
import com.tvcaster.app.cast.CastManager
import com.tvcaster.app.cast.CastState
import com.tvcaster.app.cast.CastUiEvent
import com.tvcaster.app.cast.FallbackUiState
import com.tvcaster.app.data.BookmarkEntity
import com.tvcaster.app.data.HistoryEntryEntity
import com.tvcaster.app.data.LibraryRepository
import com.tvcaster.app.data.PlaylistEntity
import com.tvcaster.app.data.PlaylistItemEntity
import com.tvcaster.app.data.SettingsStore
import com.tvcaster.app.detect.AudioTrack
import com.tvcaster.app.detect.DetectionRepository
import com.tvcaster.app.detect.RankedSources
import com.tvcaster.app.detect.Source
import com.tvcaster.app.detect.Subtitle
import com.tvcaster.app.di.AppContainer
import com.tvcaster.app.download.DownloadManagerWrapper
import com.tvcaster.app.util.SearchEngine
import com.tvcaster.app.util.UrlUtils
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class BrowserViewModel(
    val tabManager: TabManager,
    private val detectionRepository: DetectionRepository,
    private val castManager: CastManager,
    private val hostBlocker: HostBlocker,
    private val settingsStore: SettingsStore,
    private val libraryRepository: LibraryRepository,
    private val downloader: DownloadManagerWrapper,
    private val activePlayerSourceHolder: MutableStateFlow<Pair<Source, Long>?>
) : ViewModel() {

    val tabs: StateFlow<List<BrowserTab>> = tabManager.tabs
    val activeTabId: StateFlow<String> = tabManager.activeTabId
    val fullscreenState: StateFlow<FullscreenViewState?> = tabManager.fullscreenState
    val events: SharedFlow<BrowserEvent> = tabManager.events

    val activeTab: StateFlow<BrowserTab?> = combine(tabs, activeTabId) { list, id ->
        list.firstOrNull { it.id == id } ?: list.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val sources: StateFlow<List<Source>> = detectionRepository.currentSources
    val rankedSources: StateFlow<RankedSources> = detectionRepository.rankedSources
    val subtitles: StateFlow<List<Subtitle>> = detectionRepository.currentSubtitles
    val routeThroughPhone: StateFlow<Boolean> = detectionRepository.routeThroughPhone

    val castState: StateFlow<CastState> = castManager.state
    val castDevices: StateFlow<List<CastDevice>> = castManager.devices
    val castUiEvents: SharedFlow<CastUiEvent> = castManager.uiEvents
    val fallbackState: StateFlow<FallbackUiState> = castManager.fallbackState

    val bookmarks: StateFlow<List<BookmarkEntity>> = libraryRepository.bookmarks
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val mostVisited: StateFlow<List<HistoryEntryEntity>> = libraryRepository.mostVisited
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val recentVideos: StateFlow<List<HistoryEntryEntity>> = libraryRepository.recentVideos
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val playlists: StateFlow<List<PlaylistEntity>> = libraryRepository.playlists
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val isCurrentPageBookmarked: StateFlow<Boolean> = activeTab
        .flatMapLatest { tab ->
            val u = tab?.url.orEmpty()
            if (u.isBlank()) flowOf(false) else libraryRepository.observeIsBookmarked(u)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val debugUnlocked: StateFlow<Boolean> = settingsStore.debugUnlocked
        .stateIn(viewModelScope, SharingStarted.Eagerly, BuildConfig.DEBUG)

    private val _pendingSource = MutableStateFlow<Source?>(null)
    val pendingSource: StateFlow<Source?> = _pendingSource.asStateFlow()

    private val _activeQueueList = MutableStateFlow<List<PlaylistItemEntity>>(emptyList())
    private var activeQueueIndex = -1

    val searchEngine: StateFlow<SearchEngine> = settingsStore.searchEngine
        .stateIn(viewModelScope, SharingStarted.Eagerly, SearchEngine.GOOGLE)

    val userAgentMode: StateFlow<UserAgentMode> = settingsStore.userAgentMode
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserAgentMode.ANDROID)

    val desktopMode: StateFlow<Boolean> = settingsStore.desktopMode
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    init {
        tabManager.initialize()
        viewModelScope.launch {
            combine(settingsStore.userAgentMode, settingsStore.desktopMode) { mode, desktop ->
                mode to desktop
            }.drop(1).collect { (mode, desktop) ->
                tabManager.setUserAgentAndDesktopMode(mode, desktop)
            }
        }
    }

    fun submitAddress(rawInput: String) {
        val url = UrlUtils.normalizeAddressInput(rawInput, searchEngine.value)
        if (url.isNotBlank()) {
            castManager.resetPageFallbackSession()
            tabManager.loadUrlInActiveTab(url)
        }
    }

    fun openUrl(url: String) {
        castManager.resetPageFallbackSession()
        tabManager.loadUrlInActiveTab(url)
    }

    fun openUrlInNewTab(url: String) {
        castManager.resetPageFallbackSession()
        tabManager.createTab(initialUrl = url, select = true)
    }

    fun newTab(url: String = "") {
        tabManager.createTab(initialUrl = url, select = true)
    }

    fun closeTab(tabId: String) {
        tabManager.closeTab(tabId)
    }

    fun switchTab(tabId: String) {
        tabManager.switchTab(tabId)
    }

    fun handleSystemBack(): Boolean {
        if (fullscreenState.value != null) {
            tabManager.exitFullscreen()
            return true
        }
        return tabManager.goBack()
    }

    fun goForward() {
        tabManager.goForward()
    }

    fun reloadOrStop() {
        castManager.resetPageFallbackSession()
        detectionRepository.clearSessionFailures()
        tabManager.reloadOrStop()
    }

    fun toggleBookmark(onResult: (Boolean) -> Unit) {
        val tab = activeTab.value ?: return
        if (tab.isHome || tab.url.isBlank()) return
        viewModelScope.launch {
            val saved = libraryRepository.toggleBookmark(tab.title, tab.url)
            onResult(saved)
        }
    }

    fun setSearchEngine(engine: SearchEngine) {
        viewModelScope.launch { settingsStore.setSearchEngine(engine) }
    }

    fun setUserAgentMode(mode: UserAgentMode) {
        viewModelScope.launch {
            settingsStore.setUserAgentMode(mode)
            tabManager.setUserAgentAndDesktopMode(mode, desktopMode.value)
        }
    }

    fun toggleDesktopMode() {
        val next = !desktopMode.value
        viewModelScope.launch {
            settingsStore.setDesktopMode(next)
            tabManager.setUserAgentAndDesktopMode(userAgentMode.value, next)
        }
    }

    fun setRouteThroughPhone(enabled: Boolean) {
        detectionRepository.setRouteThroughPhone(enabled)
    }

    fun selectAudioTrackOnSource(source: Source, trackId: String) {
        detectionRepository.selectAudioTrack(source.id, trackId)
        val cur = castState.value as? CastState.Playing
        if (cur != null && cur.source.id == source.id) {
            val track = source.audioTracks.firstOrNull { it.id == trackId } ?: return
            viewModelScope.launch { castManager.selectAudioTrack(track) }
        }
    }

    fun markSourceNotWorking(source: Source) {
        detectionRepository.markSourceFailed(source.url, "Marked not working")
    }

    fun tryNextSource(afterSource: Source) {
        detectionRepository.markSourceFailed(afterSource.url, "Skipped")
        val next = rankedSources.value.playable.firstOrNull {
            !it.isDrm && UrlUtils.canonicalKeyForDedup(it.url) != UrlUtils.canonicalKeyForDedup(afterSource.url)
        } ?: return
        castSourceOnCurrentDevice(next)
    }

    fun triggerManualVideoScan() {
        tabManager.triggerManualVideoScan()
    }

    fun startDeviceDiscovery() {
        viewModelScope.launch { castManager.startDiscovery() }
    }

    fun stopDeviceDiscovery() {
        viewModelScope.launch { castManager.stopDiscovery() }
    }

    fun queueSourceForCasting(source: Source) {
        _pendingSource.value = source
    }

    fun clearPendingSource() {
        _pendingSource.value = null
    }

    fun connectAndMaybeCast(device: CastDevice, onSuccess: (didStartPlayback: Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = castManager.connect(device)
            if (ok) {
                castManager.stopDiscovery()
                val pending = _pendingSource.value
                _pendingSource.value = null
                if (pending != null) {
                    castManager.loadSourceWithFallback(
                        source = pending,
                        routeViaPhone = routeThroughPhone.value,
                        rankedPlayable = rankedSources.value.playable
                    )
                    onSuccess(true)
                } else {
                    onSuccess(false)
                }
            }
        }
    }

    fun castSourceOnCurrentDevice(source: Source, forceProxy: Boolean = routeThroughPhone.value) {
        viewModelScope.launch {
            if (forceProxy != routeThroughPhone.value) {
                detectionRepository.setRouteThroughPhone(forceProxy)
            }
            castManager.loadSourceWithFallback(
                source = source,
                routeViaPhone = forceProxy,
                rankedPlayable = rankedSources.value.playable
            )
        }
    }

    fun castPlaylistItems(items: List<PlaylistItemEntity>) {
        if (items.isEmpty()) return
        _activeQueueList.value = items
        activeQueueIndex = 0
        val firstSource = libraryRepository.toSource(items.first())
        castSourceOnCurrentDevice(firstSource)
    }

    suspend fun findNextQueueItemForAutoAdvance(completedSource: Source): PlaylistItemEntity? {
        if (_activeQueueList.value.isNotEmpty() && activeQueueIndex in _activeQueueList.value.indices) {
            val nextIdx = activeQueueIndex + 1
            if (nextIdx < _activeQueueList.value.size) {
                activeQueueIndex = nextIdx
                return _activeQueueList.value[nextIdx]
            }
        }
        val queueItems = libraryRepository.getQueueItemsOnce()
        val curIdx = queueItems.indexOfFirst {
            UrlUtils.canonicalKeyForDedup(it.sourceUrl) == UrlUtils.canonicalKeyForDedup(completedSource.url)
        }
        if (curIdx >= 0 && curIdx + 1 < queueItems.size) {
            _activeQueueList.value = queueItems
            activeQueueIndex = curIdx + 1
            return queueItems[curIdx + 1]
        }
        return null
    }

    fun playNextQueueItem(item: PlaylistItemEntity) {
        val src = libraryRepository.toSource(item)
        castSourceOnCurrentDevice(src)
    }

    fun openInPhonePlayer(source: Source, startPosMs: Long = 0L) {
        activePlayerSourceHolder.value = source to startPosMs
    }

    fun addToQueue(source: Source, onDone: () -> Unit) {
        viewModelScope.launch {
            libraryRepository.addToQueue(source)
            onDone()
        }
    }

    fun addToPlaylist(playlistId: Long, source: Source, onDone: () -> Unit) {
        viewModelScope.launch {
            libraryRepository.addToPlaylist(playlistId, source)
            onDone()
        }
    }

    fun createPlaylistAndAdd(name: String, source: Source, onDone: () -> Unit) {
        viewModelScope.launch {
            val id = libraryRepository.createPlaylist(name)
            libraryRepository.addToPlaylist(id, source)
            onDone()
        }
    }

    fun enqueueSourceDownload(source: Source, onResult: (String) -> Unit) {
        viewModelScope.launch {
            val res = downloader.enqueueSource(source)
            res.onSuccess {
                onResult("Download started")
            }.onFailure { err ->
                onResult(err.message ?: "Download failed")
            }
        }
    }

    fun enqueueBrowserDownload(req: BrowserEvent.DownloadRequested, onResult: (String) -> Unit) {
        viewModelScope.launch {
            downloader.enqueueDirectUrl(
                url = req.url,
                title = req.fileName,
                mimeType = req.mimeType,
                headers = req.headers
            )
            onResult("Downloading ${req.fileName}")
        }
    }

    fun retryFallback() {
        val best = rankedSources.value.bestSource ?: return
        castManager.resetPageFallbackSession()
        detectionRepository.clearSessionFailures()
        castSourceOnCurrentDevice(best)
    }

    fun cancelFallback() {
        castManager.fallbackController.cancel()
    }

    fun dismissFallbackSummary() {
        castManager.fallbackController.dismissSummary()
    }

    fun toggleCastPlayPause() {
        viewModelScope.launch {
            val state = castState.value
            if (state is CastState.Playing && !state.isPaused) {
                castManager.pause()
            } else {
                castManager.play()
            }
        }
    }

    fun seekCast(positionMs: Long) {
        viewModelScope.launch { castManager.seek(positionMs) }
    }

    fun setCastVolume(volume: Float) {
        viewModelScope.launch { castManager.setVolume(volume) }
    }

    fun selectCastSubtitle(subtitleUrl: String?) {
        viewModelScope.launch { castManager.selectSubtitle(subtitleUrl) }
    }

    fun addLocalSubtitleToCast(uri: Uri, label: String, isSrt: Boolean) {
        viewModelScope.launch { castManager.addLocalSubtitleAndSelect(uri, label, isSrt) }
    }

    fun addSubtitleUrlToCast(url: String) {
        val fmt = if (url.contains(".srt", true)) "srt" else "vtt"
        val sub = Subtitle(url = url, language = "Custom", format = fmt)
        detectionRepository.addCustomSubtitleToActiveTab(sub)
        val cur = castState.value as? CastState.Playing ?: return
        viewModelScope.launch {
            castManager.loadSource(cur.source.copy(subtitles = cur.source.subtitles + sub), routeThroughPhone.value, cur.positionMs)
        }
    }

    fun selectCastAudioTrack(track: AudioTrack) {
        viewModelScope.launch { castManager.selectAudioTrack(track) }
    }

    fun getCastSubtitles(): List<Subtitle> {
        val current = castManager.getCurrentSubtitles()
        return current.ifEmpty { subtitles.value }
    }

    fun stopCasting() {
        viewModelScope.launch {
            _pendingSource.value = null
            castManager.stop()
        }
    }

    fun markBatteryOptimizationAsked() {
        viewModelScope.launch { settingsStore.markBatteryOptimizationAsked() }
    }

    fun allowBlockedRedirect(url: String) {
        tabManager.allowRedirectUrl(url)
    }

    fun getSuggestedAdHost(): String? {
        return hostBlocker.getSuggestedAdHost(activeTab.value?.url.orEmpty())
    }

    fun reportAdHost(hostInput: String): String? {
        val added = hostBlocker.addUserHost(hostInput) ?: return null
        viewModelScope.launch { settingsStore.addBlockedHost(added) }
        if (activeTab.value?.isHome == false) {
            tabManager.reloadOrStop()
        }
        return added
    }

    fun findOnPage(query: String) {
        tabManager.findOnPage(query)
    }

    fun findNext(forward: Boolean) {
        tabManager.findNext(forward)
    }

    fun clearFindOnPage() {
        tabManager.clearFindOnPage()
    }

    fun eraseEverythingAndExit(onFinished: () -> Unit) {
        viewModelScope.launch {
            castManager.stop()
            libraryRepository.clearAllHistory()
            tabManager.eraseEverything()
            onFinished()
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return BrowserViewModel(
                tabManager = container.tabManager,
                detectionRepository = container.detectionRepository,
                castManager = container.castManager,
                hostBlocker = container.hostBlocker,
                settingsStore = container.settingsStore,
                libraryRepository = container.libraryRepository,
                downloader = container.downloader,
                activePlayerSourceHolder = container.activePlayerSource
            ) as T
        }
    }
}
