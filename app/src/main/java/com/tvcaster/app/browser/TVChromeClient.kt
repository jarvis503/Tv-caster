package com.tvcaster.app.browser

import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.view.View
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import com.tvcaster.app.block.PopupGuard
import kotlin.math.abs

class TVChromeClient(
    private val popupGuard: PopupGuard,
    private val onProgress: (Int) -> Unit,
    private val onTitle: (String) -> Unit,
    private val onIcon: (Bitmap?) -> Unit,
    private val onShowFileChooserCallback: (ValueCallback<Array<Uri>>, FileChooserParams?) -> Boolean,
    private val onEnterFullscreen: (View, CustomViewCallback) -> Unit,
    private val onExitFullscreen: () -> Unit,
    private val onOpenWindowInNewTab: (Message) -> Boolean
) : WebChromeClient() {

    private var lastReportedProgress: Int = -1

    override fun onProgressChanged(view: WebView?, newProgress: Int) {
        val clamped = newProgress.coerceIn(0, 100)
        if (clamped == 0 || clamped == 100 || lastReportedProgress < 0 || abs(clamped - lastReportedProgress) >= 5) {
            lastReportedProgress = clamped
            onProgress(clamped)
        }
    }

    override fun onReceivedTitle(view: WebView?, title: String?) {
        if (!title.isNullOrBlank()) {
            onTitle(title)
        }
    }

    override fun onReceivedIcon(view: WebView?, icon: Bitmap?) {
        onIcon(icon)
    }

    override fun onShowFileChooser(
        webView: WebView?,
        filePathCallback: ValueCallback<Array<Uri>>?,
        fileChooserParams: FileChooserParams?
    ): Boolean {
        val callback = filePathCallback ?: return false
        return onShowFileChooserCallback(callback, fileChooserParams)
    }

    override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
        if (view != null && callback != null) {
            onEnterFullscreen(view, callback)
        }
    }

    override fun onHideCustomView() {
        onExitFullscreen()
    }

    override fun onCreateWindow(
        view: WebView?,
        isDialog: Boolean,
        isUserGesture: Boolean,
        resultMsg: Message?
    ): Boolean {
        val msg = resultMsg ?: return false
        if (!popupGuard.allowCreateWindow()) {
            return false
        }
        return onOpenWindowInNewTab(msg)
    }
}
