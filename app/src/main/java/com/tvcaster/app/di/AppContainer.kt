package com.tvcaster.app.di

import android.content.Context
import com.tvcaster.app.block.HostBlocker
import com.tvcaster.app.block.PopupGuard
import com.tvcaster.app.browser.TabManager
import com.tvcaster.app.browser.WebViewFactory
import com.tvcaster.app.cast.CastManager
import com.tvcaster.app.cast.DlnaTarget
import com.tvcaster.app.cast.GoogleCastTarget
import com.tvcaster.app.data.AppDatabase
import com.tvcaster.app.data.LibraryRepository
import com.tvcaster.app.data.SettingsStore
import com.tvcaster.app.detect.DetectionRepository
import com.tvcaster.app.detect.RequestSniffer
import com.tvcaster.app.detect.Source
import com.tvcaster.app.detect.SourceProber
import com.tvcaster.app.download.DownloadManagerWrapper
import com.tvcaster.app.proxy.ProxyServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val settingsStore = SettingsStore(appContext)
    val database = AppDatabase.create(appContext)
    val libraryRepository = LibraryRepository(database)
    val downloader = DownloadManagerWrapper(appContext, libraryRepository)

    val hostBlocker = HostBlocker()
    val popupGuard = PopupGuard()
    val sourceProber = SourceProber(hostBlocker)
    val detectionRepository = DetectionRepository(sourceProber)
    val requestSniffer = RequestSniffer(
        repository = detectionRepository,
        hostBlocker = hostBlocker
    )
    val webViewFactory = WebViewFactory(appContext)
    val tabManager = TabManager(
        webViewFactory = webViewFactory,
        detectionRepository = detectionRepository,
        requestSniffer = requestSniffer,
        hostBlocker = hostBlocker,
        popupGuard = popupGuard,
        settingsStore = settingsStore,
        libraryRepository = libraryRepository
    )
    val proxyServer = ProxyServer(appContext)
    val googleCastTarget = GoogleCastTarget(appContext)
    val dlnaTarget = DlnaTarget(appContext)
    val castManager = CastManager(
        context = appContext,
        googleCastTarget = googleCastTarget,
        dlnaTarget = dlnaTarget,
        proxyServer = proxyServer,
        detectionRepository = detectionRepository,
        settingsStore = settingsStore
    )

    // Holds the active source and initial seek position passed into PlayerScreen.
    val activePlayerSource = MutableStateFlow<Pair<Source, Long>?>(null)

    init {
        appScope.launch {
            hostBlocker.loadFromAssets(appContext)
            libraryRepository.ensureQueuePlaylist()
        }
        appScope.launch {
            val defaultRoute = settingsStore.defaultRouteThroughPhone.first()
            detectionRepository.setRouteThroughPhone(defaultRoute)
        }
        appScope.launch {
            settingsStore.preferredAudioLanguage.collect { lang ->
                detectionRepository.preferredAudioLanguage = lang
            }
        }
        appScope.launch {
            settingsStore.adBlockEnabled.collect { enabled ->
                hostBlocker.enabled = enabled
            }
        }
        appScope.launch {
            settingsStore.customBlockedHosts.collect { hosts ->
                hostBlocker.updateUserHosts(hosts)
            }
        }
    }
}
