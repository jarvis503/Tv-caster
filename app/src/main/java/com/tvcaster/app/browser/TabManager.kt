package com.tvcaster.app.browser

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.view.MotionEvent
import android.view.View
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebStorage
import android.webkit.WebView
import com.tvcaster.app.block.HostBlocker
import com.tvcaster.app.block.PopupGuard
import com.tvcaster.app.data.LibraryRepository
import com.tvcaster.app.data.PersistedTabs
import com.tvcaster.app.data.SettingsStore
import com.tvcaster.app.detect.DetectionRepository
import com.tvcaster.app.detect.JsBridge
import com.tvcaster.app.detect.RequestSniffer
import com.tvcaster.app.detect.SourceHeaders
import com.tvcaster.app.util.UrlUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.UUID

data class BrowserTab(
    val id: String = UUID.randomUUID().toString(),
    val url: String = "",
    val title: String = "New tab",
    val host: String = "",
    val progress: Int = 0,
    val isLoading: Boolean = false,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val favicon: Bitmap? = null,
    val errorMessage: String? = null,
    val noHistory: Boolean = false
) {
    val isHome: Boolean get() = url.isBlank()
}

data class FullscreenViewState(
    val customView: View,
    val callback: WebChromeClient.CustomViewCallback
)

sealed interface BrowserEvent {
    data class RedirectBlocked(val url: String) : BrowserEvent
    data class LinkLongPressed(val url: String) : BrowserEvent
    data class MessageToast(val message: String) : BrowserEvent
    data class DownloadRequested(
        val url: String,
        val fileName: String,
        val mimeType: String,
        val contentLength: Long,
        val headers: SourceHeaders
    ) : BrowserEvent
    data class FileChooserRequest(
        val callback: ValueCallback<Array<Uri>>,
        val params: WebChromeClient.FileChooserParams?
    ) : BrowserEvent
}

class TabManager(
    private val webViewFactory: WebViewFactory,
    private val detectionRepository: DetectionRepository,
    private val requestSniffer: RequestSniffer,
    private val hostBlocker: HostBlocker,
    private val popupGuard: PopupGuard,
    private val settingsStore: SettingsStore,
    private val libraryRepository: LibraryRepository? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val webViews = LinkedHashMap<String, WebView>()
    private val webClients = LinkedHashMap<String, TVWebViewClient>()

    private val _tabs = MutableStateFlow<List<BrowserTab>>(emptyList())
    val tabs: StateFlow<List<BrowserTab>> = _tabs.asStateFlow()

    private val _activeTabId = MutableStateFlow("")
    val activeTabId: StateFlow<String> = _activeTabId.asStateFlow()

    private val _fullscreenState = MutableStateFlow<FullscreenViewState?>(null)
    val fullscreenState: StateFlow<FullscreenViewState?> = _fullscreenState.asStateFlow()

    private val _events = MutableSharedFlow<BrowserEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<BrowserEvent> = _events.asSharedFlow()

    private var currentUserAgentMode: UserAgentMode = UserAgentMode.ANDROID
    private var currentDesktopMode: Boolean = false
    private var initialized = false

    fun initialize() {
        if (initialized) return
        initialized = true
        scope.launch {
            currentUserAgentMode = settingsStore.userAgentMode.first()
            currentDesktopMode = settingsStore.desktopMode.first()
            val saved = settingsStore.loadTabs()
            val homeUrl = settingsStore.homePageUrl.first()
            if (saved.urls.isEmpty()) {
                createTab(initialUrl = homeUrl, select = true, persist = false)
            } else {
                saved.urls.forEach { url ->
                    createTab(initialUrl = url, select = false, persist = false)
                }
                val safeIndex = saved.activeIndex.coerceIn(0, _tabs.value.lastIndex)
                val targetId = _tabs.value.getOrNull(safeIndex)?.id
                if (targetId != null) {
                    switchTab(targetId, persist = false)
                }
            }
        }
    }

    fun getWebView(tabId: String): WebView? = webViews[tabId]

    fun getActiveWebView(): WebView? = webViews[_activeTabId.value]

    fun createTab(initialUrl: String = "", select: Boolean = true, persist: Boolean = true): String {
        val tabId = UUID.randomUUID().toString()
        val initialTab = BrowserTab(
            id = tabId,
            url = initialUrl,
            title = if (initialUrl.isBlank()) "Home" else UrlUtils.extractHost(initialUrl).ifBlank { initialUrl },
            host = UrlUtils.extractHost(initialUrl)
        )

        val webView = createTabWebView(tabId)
        webViews[tabId] = webView
        _tabs.value = _tabs.value + initialTab

        if (select || _activeTabId.value.isBlank()) {
            _activeTabId.value = tabId
            webView.onResume()
            detectionRepository.setActiveTab(tabId)
        } else {
            webView.onPause()
        }

        if (initialUrl.isNotBlank()) {
            popupGuard.recordProgrammaticNavigation(initialUrl)
            webView.loadUrl(initialUrl)
        }
        if (persist) persistTabsAsync()
        return tabId
    }

    fun switchTab(tabId: String, persist: Boolean = true) {
        if (_tabs.value.none { it.id == tabId }) return
        val previousId = _activeTabId.value
        if (previousId != tabId) {
            webViews[previousId]?.onPause()
        }
        _activeTabId.value = tabId
        webViews[tabId]?.onResume()
        detectionRepository.setActiveTab(tabId)
        if (persist) persistTabsAsync()
    }

    fun closeTab(tabId: String) {
        val currentList = _tabs.value
        val idx = currentList.indexOfFirst { it.id == tabId }
        if (idx < 0) return

        destroyWebView(tabId)
        detectionRepository.removeTab(tabId)

        val remaining = currentList.filterNot { it.id == tabId }
        if (remaining.isEmpty()) {
            _tabs.value = emptyList()
            _activeTabId.value = ""
            createTab(initialUrl = "", select = true)
            return
        }

        _tabs.value = remaining
        if (_activeTabId.value == tabId) {
            val nextIdx = idx.coerceAtMost(remaining.lastIndex)
            switchTab(remaining[nextIdx].id)
        } else {
            persistTabsAsync()
        }
    }

    fun loadUrlInActiveTab(url: String) {
        val tabId = _activeTabId.value
        if (tabId.isBlank()) {
            createTab(initialUrl = url, select = true)
            return
        }
        val webView = webViews[tabId] ?: return
        val normalized = url.trim()
        if (normalized.isEmpty()) {
            updateTab(tabId) {
                it.copy(url = "", title = "Home", host = "", isLoading = false, progress = 0)
            }
            detectionRepository.clearTab(tabId)
            persistTabsAsync()
            return
        }
        popupGuard.recordProgrammaticNavigation(normalized)
        updateTab(tabId) {
            it.copy(
                url = normalized,
                host = UrlUtils.extractHost(normalized),
                isLoading = true,
                progress = 10
            )
        }
        webView.loadUrl(normalized)
        persistTabsAsync()
    }

    fun allowRedirectUrl(url: String) {
        popupGuard.allowUrlOnce(url)
        loadUrlInActiveTab(url)
    }

    fun goBack(): Boolean {
        val activeId = _activeTabId.value
        val tab = _tabs.value.firstOrNull { it.id == activeId } ?: return false
        val webView = webViews[activeId]
        if (!tab.isHome && webView != null && webView.canGoBack()) {
            webView.goBack()
            return true
        }
        if (_tabs.value.size > 1) {
            closeTab(activeId)
            return true
        }
        if (!tab.isHome) {
            webView?.stopLoading()
            loadUrlInActiveTab("")
            return true
        }
        return false
    }

    fun goForward() {
        val webView = getActiveWebView() ?: return
        if (webView.canGoForward()) {
            webView.goForward()
        }
    }

    fun reloadOrStop() {
        val activeId = _activeTabId.value
        val tab = _tabs.value.firstOrNull { it.id == activeId } ?: return
        val webView = webViews[activeId] ?: return
        if (tab.isHome) return
        if (tab.isLoading) {
            webView.stopLoading()
            updateTab(activeId) { it.copy(isLoading = false, progress = 0) }
        } else {
            webView.reload()
        }
    }

    fun setUserAgentAndDesktopMode(mode: UserAgentMode, desktopMode: Boolean) {
        currentUserAgentMode = mode
        currentDesktopMode = desktopMode
        webViews.forEach { (tabId, webView) ->
            webViewFactory.applyUserAgentAndDesktopMode(webView, mode, desktopMode)
            webClients[tabId]?.currentUserAgent = webView.settings.userAgentString.orEmpty()
        }
        val activeWebView = getActiveWebView()
        val activeTab = _tabs.value.firstOrNull { it.id == _activeTabId.value }
        if (activeWebView != null && activeTab != null && !activeTab.isHome) {
            activeWebView.reload()
        }
    }

    fun triggerManualVideoScan() {
        val activeTab = _tabs.value.firstOrNull { it.id == _activeTabId.value } ?: return
        if (activeTab.isHome) return
        val webView = getActiveWebView() ?: return
        webView.evaluateJavascript(
            JsBridge.DETECTION_SCRIPT + "\nif (window.__tvCasterScan) window.__tvCasterScan();",
            null
        )
    }

    fun findOnPage(query: String) {
        val webView = getActiveWebView() ?: return
        if (query.isBlank()) {
            webView.clearMatches()
        } else {
            webView.findAllAsync(query)
        }
    }

    fun findNext(forward: Boolean) {
        getActiveWebView()?.findNext(forward)
    }

    fun clearFindOnPage() {
        getActiveWebView()?.clearMatches()
    }

    fun exitFullscreen() {
        val current = _fullscreenState.value ?: return
        _fullscreenState.value = null
        runCatching { current.callback.onCustomViewHidden() }
    }

    suspend fun eraseEverything() {
        exitFullscreen()
        val allIds = webViews.keys.toList()
        allIds.forEach { tabId ->
            webViews[tabId]?.apply {
                clearCache(true)
                clearHistory()
                clearFormData()
            }
            destroyWebView(tabId)
        }
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
        detectionRepository.clearAll()
        settingsStore.clearPersistedTabs()
        _tabs.value = emptyList()
        _activeTabId.value = ""
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createTabWebView(tabId: String): WebView {
        lateinit var client: TVWebViewClient
        val jsBridge = JsBridge(
            tabId = tabId,
            repository = detectionRepository,
            hostBlocker = hostBlocker,
            userAgentProvider = { client.currentUserAgent.ifBlank { webViewFactory.defaultUserAgent } },
            pageUrlProvider = { client.currentPageUrl }
        )

        client = TVWebViewClient(
            tabId = tabId,
            detectionRepository = detectionRepository,
            requestSniffer = requestSniffer,
            hostBlocker = hostBlocker,
            popupGuard = popupGuard,
            onNavigationUpdated = { url, title, isLoading, canBack, canForward ->
                val cleanUrl = if (url == "about:blank") "" else url
                val currentTab = _tabs.value.firstOrNull { it.id == tabId }
                updateTab(tabId) { current ->
                    current.copy(
                        url = cleanUrl,
                        title = title?.takeIf { it.isNotBlank() }
                            ?: if (cleanUrl.isBlank()) "Home" else UrlUtils.extractHost(cleanUrl),
                        host = UrlUtils.extractHost(cleanUrl),
                        isLoading = isLoading,
                        canGoBack = canBack,
                        canGoForward = canForward,
                        progress = if (!isLoading) 0 else current.progress
                    )
                }
                if (!isLoading) {
                    persistTabsAsync()
                    if (cleanUrl.isNotBlank()) {
                        val pageTitle = title?.takeIf { it.isNotBlank() } ?: UrlUtils.extractHost(cleanUrl)
                        val hasVideo = detectionRepository.getSourcesSnapshot(tabId).isNotEmpty()
                        scope.launch {
                            libraryRepository?.recordVisit(
                                url = cleanUrl,
                                title = pageTitle,
                                isVideo = hasVideo,
                                skipHistory = currentTab?.noHistory == true
                            )
                        }
                    }
                }
            },
            onRedirectBlocked = { blockedUrl ->
                _events.tryEmit(BrowserEvent.RedirectBlocked(blockedUrl))
            },
            onPageError = { errorMsg ->
                updateTab(tabId) { it.copy(errorMessage = errorMsg, isLoading = false) }
            }
        )
        webClients[tabId] = client

        val chromeClient = TVChromeClient(
            popupGuard = popupGuard,
            onProgress = { progress ->
                updateTab(tabId) { it.copy(progress = progress, isLoading = progress in 1..99) }
            },
            onTitle = { title ->
                client.currentPageTitle = title
                updateTab(tabId) { it.copy(title = title) }
            },
            onIcon = { bitmap ->
                updateTab(tabId) { it.copy(favicon = bitmap) }
            },
            onShowFileChooserCallback = { callback, params ->
                _events.tryEmit(BrowserEvent.FileChooserRequest(callback, params))
            },
            onEnterFullscreen = { view, callback ->
                _fullscreenState.value = FullscreenViewState(view, callback)
            },
            onExitFullscreen = {
                _fullscreenState.value = null
            },
            onOpenWindowInNewTab = { resultMsg ->
                val newTabId = createTab(initialUrl = "", select = true)
                val newWebView = webViews[newTabId] ?: return@TVChromeClient false
                val transport = resultMsg.obj as? WebView.WebViewTransport ?: return@TVChromeClient false
                transport.webView = newWebView
                resultMsg.sendToTarget()
                true
            }
        )

        return webViewFactory.createWebView(
            jsBridge = jsBridge,
            webViewClient = client,
            chromeClient = chromeClient,
            userAgentMode = currentUserAgentMode,
            desktopMode = currentDesktopMode
        ).also { webView ->
            client.currentUserAgent = webView.settings.userAgentString.orEmpty()
            webView.setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    popupGuard.recordUserTap()
                }
                false
            }
            webView.setDownloadListener(DownloadListener { dlUrl, userAgent, contentDisposition, mimetype, contentLength ->
                if (dlUrl.isNullOrBlank()) return@DownloadListener
                val guessedName = URLUtil.guessFileName(dlUrl, contentDisposition, mimetype)
                val pageUrl = client.currentPageUrl
                val cookie = runCatching { CookieManager.getInstance().getCookie(dlUrl).orEmpty() }.getOrDefault("")
                _events.tryEmit(
                    BrowserEvent.DownloadRequested(
                        url = dlUrl,
                        fileName = guessedName,
                        mimeType = mimetype.orEmpty().ifBlank { "application/octet-stream" },
                        contentLength = contentLength,
                        headers = SourceHeaders(
                            referer = pageUrl,
                            userAgent = userAgent.orEmpty().ifBlank { client.currentUserAgent },
                            cookie = cookie
                        )
                    )
                )
            })
            webView.setOnLongClickListener { view ->
                val wv = view as? WebView ?: return@setOnLongClickListener false
                val hit = wv.hitTestResult
                val linkUrl = when (hit.type) {
                    WebView.HitTestResult.SRC_ANCHOR_TYPE,
                    WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> hit.extra
                    else -> null
                }
                if (!linkUrl.isNullOrBlank()) {
                    _events.tryEmit(BrowserEvent.LinkLongPressed(linkUrl))
                    true
                } else {
                    false
                }
            }
        }
    }

    private fun updateTab(tabId: String, transform: (BrowserTab) -> BrowserTab) {
        _tabs.value = _tabs.value.map { tab ->
            if (tab.id == tabId) transform(tab) else tab
        }
    }

    private fun destroyWebView(tabId: String) {
        webClients.remove(tabId)
        val wv = webViews.remove(tabId) ?: return
        (wv.parent as? android.view.ViewGroup)?.removeView(wv)
        wv.stopLoading()
        wv.removeJavascriptInterface(JsBridge.BRIDGE_NAME)
        wv.destroy()
    }

    private fun persistTabsAsync() {
        val snapshot = _tabs.value
        val activeIdx = snapshot.indexOfFirst { it.id == _activeTabId.value }.coerceAtLeast(0)
        val urls = snapshot.map { it.url }
        scope.launch {
            settingsStore.saveTabs(PersistedTabs(urls = urls, activeIndex = activeIdx))
        }
    }
}
