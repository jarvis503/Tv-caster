package com.tvcaster.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.tvcaster.app.browser.BrowserEvent
import com.tvcaster.app.ui.navigation.TVCasterNavGraph
import com.tvcaster.app.ui.theme.TVCasterTheme
import com.tvcaster.app.ui.theme.ThemeMode
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var pendingFileCallback: ValueCallback<Array<Uri>>? = null
    private var incomingExternalUrl by mutableStateOf<String?>(null)

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = pendingFileCallback
        pendingFileCallback = null
        if (callback == null) return@registerForActivityResult

        val uris = WebChromeClient.FileChooserParams.parseResult(
            result.resultCode,
            result.data
        ) ?: if (result.resultCode == Activity.RESULT_OK && result.data?.data != null) {
            arrayOf(result.data!!.data!!)
        } else {
            null
        }
        callback.onReceiveValue(uris)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        extractUrlFromIntent(intent)

        val container = (application as TVCasterApp).container

        lifecycleScope.launch {
            container.tabManager.events.collect { event ->
                if (event is BrowserEvent.FileChooserRequest) {
                    launchFileChooser(event.callback, event.params)
                }
            }
        }

        setContent {
            val themeMode by container.settingsStore.themeMode
                .collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)

            TVCasterTheme(themeMode = themeMode) {
                TVCasterNavGraph(
                    container = container,
                    initialExternalUrl = incomingExternalUrl,
                    onConsumeExternalUrl = { incomingExternalUrl = null },
                    onExitApp = { finishAffinity() }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractUrlFromIntent(intent)
    }

    private fun extractUrlFromIntent(intent: Intent?) {
        val shortcutUrl = intent?.getStringExtra(EXTRA_OPEN_URL)
        val dataUrl = intent?.dataString
        val candidate = shortcutUrl?.takeIf { it.isNotBlank() } ?: dataUrl?.takeIf { it.startsWith("http", true) }
        if (!candidate.isNullOrBlank()) {
            incomingExternalUrl = candidate
        }
    }

    private fun launchFileChooser(
        callback: ValueCallback<Array<Uri>>,
        params: WebChromeClient.FileChooserParams?
    ) {
        pendingFileCallback?.onReceiveValue(null)
        pendingFileCallback = callback

        val intent = runCatching { params?.createIntent() }.getOrNull()
            ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }

        runCatching {
            fileChooserLauncher.launch(intent)
        }.onFailure {
            pendingFileCallback?.onReceiveValue(null)
            pendingFileCallback = null
        }
    }

    override fun onDestroy() {
        pendingFileCallback?.onReceiveValue(null)
        pendingFileCallback = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_OPEN_URL = "com.tvcaster.app.EXTRA_OPEN_URL"
    }
}
