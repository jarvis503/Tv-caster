package com.tvcaster.app.browser

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.tvcaster.app.detect.JsBridge
import com.tvcaster.app.util.Logger

enum class UserAgentMode(val label: String, val userAgent: String?) {
    ANDROID("Android", null),
    DESKTOP(
        "Desktop",
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    ),
    IPHONE(
        "iPhone",
        "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1"
    )
}

class WebViewFactory(private val context: Context) {

    val defaultUserAgent: String by lazy {
        runCatching { WebSettings.getDefaultUserAgent(context) }
            .getOrDefault("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36")
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun createWebView(
        jsBridge: JsBridge,
        webViewClient: TVWebViewClient,
        chromeClient: TVChromeClient,
        userAgentMode: UserAgentMode,
        desktopMode: Boolean
    ): WebView {
        return WebView(context).apply {
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                mediaPlaybackRequiresUserGesture = true
                builtInZoomControls = true
                displayZoomControls = false
                safeBrowsingEnabled = true
                useWideViewPort = true
                loadWithOverviewMode = true
                setSupportMultipleWindows(true)
                javaScriptCanOpenWindowsAutomatically = false
            }

            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            cookieManager.setAcceptThirdPartyCookies(this, true)

            this.webViewClient = webViewClient
            this.webChromeClient = chromeClient
            addJavascriptInterface(jsBridge, JsBridge.BRIDGE_NAME)

            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                runCatching {
                    WebViewCompat.addDocumentStartJavaScript(
                        this,
                        JsBridge.DETECTION_SCRIPT,
                        setOf("*")
                    )
                }.onFailure {
                    Logger.w("WebViewFactory", "Failed to add document start script", it)
                }
            }

            applyUserAgentAndDesktopMode(this, userAgentMode, desktopMode)
        }
    }

    fun applyUserAgentAndDesktopMode(
        webView: WebView,
        userAgentMode: UserAgentMode,
        desktopMode: Boolean
    ) {
        val effectiveUa = when {
            userAgentMode != UserAgentMode.ANDROID -> userAgentMode.userAgent ?: defaultUserAgent
            desktopMode -> UserAgentMode.DESKTOP.userAgent ?: defaultUserAgent
            else -> defaultUserAgent
        }
        webView.settings.userAgentString = effectiveUa
        webView.settings.useWideViewPort = true
        webView.settings.loadWithOverviewMode = desktopMode || userAgentMode == UserAgentMode.DESKTOP
    }
}
