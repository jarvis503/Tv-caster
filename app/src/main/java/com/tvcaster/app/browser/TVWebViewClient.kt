package com.tvcaster.app.browser

import android.graphics.Bitmap
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.tvcaster.app.block.HostBlocker
import com.tvcaster.app.block.PopupGuard
import com.tvcaster.app.detect.DetectionRepository
import com.tvcaster.app.detect.JsBridge
import com.tvcaster.app.detect.RequestSniffer
import com.tvcaster.app.util.UrlUtils

class TVWebViewClient(
    private val tabId: String,
    private val detectionRepository: DetectionRepository,
    private val requestSniffer: RequestSniffer,
    private val hostBlocker: HostBlocker,
    private val popupGuard: PopupGuard,
    private val onNavigationUpdated: (url: String, title: String?, isLoading: Boolean, canBack: Boolean, canForward: Boolean) -> Unit,
    private val onRedirectBlocked: (blockedUrl: String) -> Unit,
    private val onPageError: (errorMessage: String?) -> Unit = {}
) : WebViewClient() {

    // Updated on the main thread so background shouldInterceptRequest never calls WebView methods.
    @Volatile
    var currentPageUrl: String = ""

    @Volatile
    var currentPageTitle: String = ""

    @Volatile
    var currentUserAgent: String = ""

    override fun shouldInterceptRequest(
        view: WebView?,
        request: WebResourceRequest?
    ): WebResourceResponse? {
        val req = request ?: return null
        val url = req.url?.toString().orEmpty()
        if (url.isEmpty()) return null

        hostBlocker.recordRequestContext(url, currentPageUrl)
        if (!req.isForMainFrame && hostBlocker.isBlocked(url)) {
            return hostBlocker.emptyResponse()
        }

        requestSniffer.inspectRequest(
            tabId = tabId,
            request = req,
            pageUrl = currentPageUrl,
            pageTitle = currentPageTitle,
            defaultUserAgent = currentUserAgent
        )
        return null
    }

    override fun shouldOverrideUrlLoading(
        view: WebView?,
        request: WebResourceRequest?
    ): Boolean {
        val req = request ?: return false
        val targetUrl = req.url?.toString().orEmpty()
        if (targetUrl.isEmpty()) return false

        if (!targetUrl.startsWith("http://", ignoreCase = true) &&
            !targetUrl.startsWith("https://", ignoreCase = true)
        ) {
            return true
        }

        if (req.isForMainFrame && hostBlocker.isBlocked(targetUrl)) {
            onRedirectBlocked(targetUrl)
            return true
        }

        if (req.isForMainFrame && popupGuard.shouldBlockCrossHostNavigation(
                targetUrl = targetUrl,
                currentPageUrl = currentPageUrl,
                hasGesture = req.hasGesture(),
                isRedirect = req.isRedirect
            )
        ) {
            onRedirectBlocked(targetUrl)
            return true
        }

        return false
    }

    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
        super.onPageStarted(view, url, favicon)
        onPageError(null)
        val newUrl = url.orEmpty()
        if (newUrl.isNotBlank() &&
            UrlUtils.canonicalKeyForDedup(newUrl) != UrlUtils.canonicalKeyForDedup(currentPageUrl)
        ) {
            detectionRepository.clearTab(tabId)
        }
        currentPageUrl = newUrl
        currentUserAgent = view?.settings?.userAgentString.orEmpty()
        onNavigationUpdated(
            newUrl,
            view?.title,
            true,
            view?.canGoBack() == true,
            view?.canGoForward() == true
        )
    }

    override fun onPageFinished(view: WebView?, url: String?) {
        super.onPageFinished(view, url)
        val finishedUrl = url.orEmpty()
        currentPageUrl = finishedUrl
        currentPageTitle = view?.title.orEmpty()
        currentUserAgent = view?.settings?.userAgentString.orEmpty()

        view?.evaluateJavascript(
            JsBridge.DETECTION_SCRIPT + "\nif (window.__tvCasterScan) window.__tvCasterScan();",
            null
        )

        onNavigationUpdated(
            finishedUrl,
            view?.title,
            false,
            view?.canGoBack() == true,
            view?.canGoForward() == true
        )
    }

    override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
        super.doUpdateVisitedHistory(view, url, isReload)
        val updatedUrl = url.orEmpty()
        if (updatedUrl.isNotBlank() &&
            !isReload &&
            UrlUtils.canonicalKeyForDedup(updatedUrl) != UrlUtils.canonicalKeyForDedup(currentPageUrl)
        ) {
            // SPA pushState navigation clears previous page sources.
            detectionRepository.clearTab(tabId)
            currentPageUrl = updatedUrl
        }
        onNavigationUpdated(
            updatedUrl.ifBlank { currentPageUrl },
            view?.title,
            false,
            view?.canGoBack() == true,
            view?.canGoForward() == true
        )
    }

    override fun onReceivedError(
        view: WebView?,
        request: WebResourceRequest?,
        error: WebResourceError?
    ) {
        super.onReceivedError(view, request, error)
        if (request?.isForMainFrame == true) {
            val desc = error?.description?.toString()?.takeIf { it.isNotBlank() }
                ?: "Check your internet connection and try again."
            onPageError(desc)
        }
    }
}
