package com.tvcaster.app.ui.screens.browser

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tvcaster.app.MainActivity
import com.tvcaster.app.R
import com.tvcaster.app.browser.BrowserEvent
import com.tvcaster.app.browser.FullscreenVideoHost
import com.tvcaster.app.browser.UserAgentMode
import com.tvcaster.app.browser.WebViewHost
import com.tvcaster.app.cast.CastErrorKind
import com.tvcaster.app.cast.CastState
import com.tvcaster.app.cast.CastUiEvent
import com.tvcaster.app.detect.Source
import com.tvcaster.app.ui.components.EmptyState
import com.tvcaster.app.ui.components.GlowIcon
import com.tvcaster.app.ui.components.MiniController
import com.tvcaster.app.ui.components.SourceAction
import com.tvcaster.app.ui.screens.controller.ControllerSheet
import com.tvcaster.app.ui.screens.devices.DevicePickerSheet
import com.tvcaster.app.ui.screens.sources.SourcesSheet
import com.tvcaster.app.ui.theme.Spacing
import com.tvcaster.app.ui.theme.TVCasterThemeTokens
import com.tvcaster.app.util.SearchEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun BrowserScreen(
    viewModel: BrowserViewModel,
    onNavigateLibrary: (String) -> Unit,
    onNavigatePlayer: (Source) -> Unit,
    onNavigateSettings: () -> Unit,
    onNavigateAbout: () -> Unit,
    onNavigateDebug: () -> Unit,
    onExitApp: () -> Unit
) {
    val colors = TVCasterThemeTokens.colors
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val snackbarHostState = remember { SnackbarHostState() }

    val tabs by viewModel.tabs.collectAsStateWithLifecycle()
    val activeTab by viewModel.activeTab.collectAsStateWithLifecycle()
    val fullscreenState by viewModel.fullscreenState.collectAsStateWithLifecycle()
    val sources by viewModel.sources.collectAsStateWithLifecycle()
    val rankedSources by viewModel.rankedSources.collectAsStateWithLifecycle()
    val subtitles by viewModel.subtitles.collectAsStateWithLifecycle()
    val routeThroughPhone by viewModel.routeThroughPhone.collectAsStateWithLifecycle()
    val castState by viewModel.castState.collectAsStateWithLifecycle()
    val castDevices by viewModel.castDevices.collectAsStateWithLifecycle()
    val fallbackState by viewModel.fallbackState.collectAsStateWithLifecycle()
    val searchEngine by viewModel.searchEngine.collectAsStateWithLifecycle()
    val userAgentMode by viewModel.userAgentMode.collectAsStateWithLifecycle()
    val desktopMode by viewModel.desktopMode.collectAsStateWithLifecycle()
    val bookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
    val mostVisited by viewModel.mostVisited.collectAsStateWithLifecycle()
    val recentVideos by viewModel.recentVideos.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val isBookmarked by viewModel.isCurrentPageBookmarked.collectAsStateWithLifecycle()
    val debugUnlocked by viewModel.debugUnlocked.collectAsStateWithLifecycle()

    var showTabsSheet by remember { mutableStateOf(false) }
    var showSourcesSheet by remember { mutableStateOf(false) }
    var showDevicePicker by remember { mutableStateOf(false) }
    var showControllerSheet by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showSearchEngineDialog by remember { mutableStateOf(false) }
    var showUserAgentDialog by remember { mutableStateOf(false) }
    var showFindBar by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var reportAdHostInput by remember { mutableStateOf<String?>(null) }
    var showEraseDialog by remember { mutableStateOf(false) }
    var longPressedLinkUrl by remember { mutableStateOf<String?>(null) }
    var playlistPickerSource by remember { mutableStateOf<Source?>(null) }
    var newPlaylistNameInput by remember { mutableStateOf("") }
    var pendingDownloadReq by remember { mutableStateOf<BrowserEvent.DownloadRequested?>(null) }

    var showNearbyPermissionDialog by remember { mutableStateOf(false) }
    var showPermissionDeniedDialog by remember { mutableStateOf(false) }
    var showBatteryOptDialog by remember { mutableStateOf(false) }
    var pendingCastActionAfterPermission by remember { mutableStateOf<(() -> Unit)?>(null) }

    val nearbyPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val action = pendingCastActionAfterPermission
        pendingCastActionAfterPermission = null
        if (granted) {
            action?.invoke()
        } else {
            viewModel.clearPendingSource()
            showPermissionDeniedDialog = true
        }
    }

    fun runWithNearbyPermission(action: () -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            action()
            return
        }
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.NEARBY_WIFI_DEVICES
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            action()
        } else {
            pendingCastActionAfterPermission = action
            showNearbyPermissionDialog = true
        }
    }

    fun openDevicePickerWithPermission() {
        runWithNearbyPermission {
            viewModel.startDeviceDiscovery()
            showDevicePicker = true
        }
    }

    fun handleSourceSelected(source: Source) {
        if (source.isDrm) {
            scope.launch {
                snackbarHostState.showSnackbar(context.getString(R.string.drm_not_supported))
            }
            return
        }
        showSourcesSheet = false
        val current = castState
        if (current is CastState.Connected || current is CastState.Playing) {
            viewModel.castSourceOnCurrentDevice(source)
            showControllerSheet = true
        } else {
            viewModel.queueSourceForCasting(source)
            openDevicePickerWithPermission()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is BrowserEvent.RedirectBlocked -> {
                    scope.launch {
                        val result = snackbarHostState.showSnackbar(
                            message = "Redirect blocked",
                            actionLabel = "Allow",
                            duration = SnackbarDuration.Short
                        )
                        if (result == SnackbarResult.ActionPerformed) {
                            viewModel.allowBlockedRedirect(event.url)
                        }
                    }
                }
                is BrowserEvent.LinkLongPressed -> longPressedLinkUrl = event.url
                is BrowserEvent.DownloadRequested -> pendingDownloadReq = event
                is BrowserEvent.MessageToast -> {
                    scope.launch { snackbarHostState.showSnackbar(event.message) }
                }
                is BrowserEvent.FileChooserRequest -> Unit
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.castUiEvents.collect { uiEvent ->
            when (uiEvent) {
                is CastUiEvent.SuggestRouteFallback -> {
                    scope.launch {
                        val result = snackbarHostState.showSnackbar(
                            message = "Couldn't play directly. Try routing through the phone?",
                            actionLabel = "Retry",
                            duration = SnackbarDuration.Long
                        )
                        if (result == SnackbarResult.ActionPerformed) {
                            viewModel.castSourceOnCurrentDevice(uiEvent.source, forceProxy = true)
                            showControllerSheet = true
                        }
                    }
                }
                CastUiEvent.RequestBatteryOptimizationExemption -> {
                    val pm = context.getSystemService(PowerManager::class.java)
                    val alreadyIgnoring = pm?.isIgnoringBatteryOptimizations(context.packageName) == true
                    if (alreadyIgnoring) {
                        viewModel.markBatteryOptimizationAsked()
                    } else {
                        showBatteryOptDialog = true
                    }
                }
                is CastUiEvent.PlaybackCompleted -> {
                    scope.launch {
                        val nextItem = viewModel.findNextQueueItemForAutoAdvance(uiEvent.source)
                        if (nextItem == null) {
                            snackbarHostState.showSnackbar("Playback finished")
                        } else {
                            var canceled = false
                            val timerJob = launch {
                                delay(3_000L)
                                if (!canceled) {
                                    snackbarHostState.currentSnackbarData?.dismiss()
                                    viewModel.playNextQueueItem(nextItem)
                                }
                            }
                            val res = snackbarHostState.showSnackbar(
                                message = "Next: ${nextItem.title}",
                                actionLabel = "Cancel",
                                duration = SnackbarDuration.Indefinite
                            )
                            if (res == SnackbarResult.ActionPerformed) {
                                canceled = true
                                timerJob.cancel()
                            }
                        }
                    }
                }
            }
        }
    }

    LaunchedEffect(castState) {
        val err = castState as? CastState.Error ?: return@LaunchedEffect
        if (err.failedSource != null && !routeThroughPhone && err.kind == CastErrorKind.FORMAT_UNSUPPORTED) {
            return@LaunchedEffect
        }
        val actionLabel = when (err.kind) {
            CastErrorKind.NO_WIFI, CastErrorKind.WIFI_LOST -> "Wi-Fi"
            CastErrorKind.PERMISSION_DENIED -> "Settings"
            CastErrorKind.SITE_BLOCKED -> if (err.failedSource != null) "Route" else null
            CastErrorKind.TV_NOT_FOUND -> "Retry"
            else -> null
        }
        val res = snackbarHostState.showSnackbar(
            message = err.message,
            actionLabel = actionLabel,
            duration = SnackbarDuration.Long
        )
        if (res == SnackbarResult.ActionPerformed) {
            when (err.kind) {
                CastErrorKind.NO_WIFI, CastErrorKind.WIFI_LOST -> {
                    runCatching { context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }
                }
                CastErrorKind.PERMISSION_DENIED -> openAppDetailsSettings(context)
                CastErrorKind.SITE_BLOCKED -> {
                    err.failedSource?.let {
                        viewModel.castSourceOnCurrentDevice(it, forceProxy = true)
                    }
                }
                CastErrorKind.TV_NOT_FOUND -> openDevicePickerWithPermission()
                else -> Unit
            }
        }
    }

    val canHandleBack = drawerState.isOpen ||
        showFindBar ||
        fullscreenState != null ||
        tabs.size > 1 ||
        activeTab?.canGoBack == true ||
        activeTab?.isHome == false

    BackHandler(enabled = canHandleBack) {
        when {
            drawerState.isOpen -> scope.launch { drawerState.close() }
            showFindBar -> {
                showFindBar = false
                findQuery = ""
                viewModel.clearFindOnPage()
            }
            else -> viewModel.handleSystemBack()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        ModalNavigationDrawer(
            drawerState = drawerState,
            gesturesEnabled = fullscreenState == null,
            drawerContent = {
                ModalDrawerSheet(
                    drawerContainerColor = colors.surface,
                    drawerContentColor = colors.textPrimary
                ) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.glowAmber,
                        modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.lg)
                    )
                    HorizontalDivider(color = colors.surfaceHigh)
                    Spacer(modifier = Modifier.height(Spacing.sm))

                    NavigationDrawerItem(
                        label = { Text("Library") },
                        icon = { Icon(Icons.Rounded.VideoLibrary, contentDescription = null) },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onNavigateLibrary("library")
                        }
                    )
                    NavigationDrawerItem(
                        label = { Text("Downloads") },
                        icon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onNavigateLibrary("downloads")
                        }
                    )
                    NavigationDrawerItem(
                        label = { Text("Playlists / Queue") },
                        icon = { Icon(Icons.Rounded.PlaylistPlay, contentDescription = null) },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onNavigateLibrary("playlists")
                        }
                    )
                    NavigationDrawerItem(
                        label = { Text("Settings") },
                        icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onNavigateSettings()
                        }
                    )
                    NavigationDrawerItem(
                        label = { Text("About") },
                        icon = { Icon(Icons.Rounded.Info, contentDescription = null) },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onNavigateAbout()
                        }
                    )
                    if (debugUnlocked) {
                        HorizontalDivider(
                            color = colors.surfaceHigh,
                            modifier = Modifier.padding(vertical = Spacing.sm)
                        )
                        NavigationDrawerItem(
                            label = { Text("Debug") },
                            icon = { Icon(Icons.Rounded.BugReport, contentDescription = null) },
                            selected = false,
                            onClick = {
                                scope.launch { drawerState.close() }
                                onNavigateDebug()
                            }
                        )
                    }
                }
            }
        ) {
            Scaffold(
                containerColor = colors.background,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    Column {
                        Surface(color = colors.surface) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .statusBarsPadding()
                                    .padding(horizontal = Spacing.xs, vertical = Spacing.sm),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    onClick = { scope.launch { drawerState.open() } }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Menu,
                                        contentDescription = "Open menu",
                                        tint = colors.textPrimary
                                    )
                                }

                                UrlBar(
                                    currentUrl = activeTab?.url.orEmpty(),
                                    onSubmit = { viewModel.submitAddress(it) },
                                    onSearchEngineClick = { showSearchEngineDialog = true },
                                    modifier = Modifier.weight(1f)
                                )

                                Spacer(modifier = Modifier.width(Spacing.xs))

                                GlowIcon(
                                    sourceCount = sources.size,
                                    onClick = {
                                        if (sources.isEmpty()) {
                                            scope.launch {
                                                val res = snackbarHostState.showSnackbar(
                                                    message = context.getString(R.string.press_play_first),
                                                    actionLabel = context.getString(R.string.search_page_for_videos),
                                                    duration = SnackbarDuration.Short
                                                )
                                                if (res == SnackbarResult.ActionPerformed) {
                                                    viewModel.triggerManualVideoScan()
                                                }
                                            }
                                        } else {
                                            showSourcesSheet = true
                                        }
                                    }
                                )

                                val isCastConnected = castState is CastState.Connected ||
                                    castState is CastState.Playing ||
                                    castState is CastState.Connecting
                                IconButton(
                                    onClick = {
                                        if (castState is CastState.Playing) {
                                            showControllerSheet = true
                                        } else {
                                            viewModel.clearPendingSource()
                                            openDevicePickerWithPermission()
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (isCastConnected) {
                                            Icons.Rounded.CastConnected
                                        } else {
                                            Icons.Rounded.Cast
                                        },
                                        contentDescription = "Cast to TV",
                                        tint = if (isCastConnected) colors.castCyan else colors.textPrimary
                                    )
                                }
                            }
                        }

                        if (fallbackState.isRunning) {
                            Surface(color = colors.glowAmber.copy(alpha = 0.16f)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = Spacing.md, vertical = Spacing.xs),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = colors.glowAmber
                                    )
                                    Spacer(modifier = Modifier.width(Spacing.sm))
                                    Text(
                                        text = "Trying source ${fallbackState.currentAttempt} of ${fallbackState.totalAttempts}...",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = { viewModel.cancelFallback() }) {
                                        Text("Cancel", color = colors.glowAmber)
                                    }
                                }
                            }
                        }

                        val tab = activeTab
                        if (tab != null && tab.isLoading && tab.progress in 1..99) {
                            LinearProgressIndicator(
                                progress = { tab.progress / 100f },
                                color = colors.glowAmber,
                                trackColor = colors.surfaceHigh,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(2.dp)
                            )
                        }

                        if (showFindBar) {
                            FindOnPageBar(
                                query = findQuery,
                                onQueryChange = {
                                    findQuery = it
                                    viewModel.findOnPage(it)
                                },
                                onPrev = { viewModel.findNext(false) },
                                onNext = { viewModel.findNext(true) },
                                onClose = {
                                    showFindBar = false
                                    findQuery = ""
                                    viewModel.clearFindOnPage()
                                }
                            )
                        }
                    }
                },
                bottomBar = {
                    Column {
                        when (val cs = castState) {
                            is CastState.Connected -> {
                                MiniController(
                                    title = "Connected to ${cs.device.name}",
                                    isPlaying = false,
                                    onTogglePlayPause = { showSourcesSheet = true },
                                    onStop = { viewModel.stopCasting() },
                                    onExpand = { showControllerSheet = true }
                                )
                            }
                            is CastState.Playing -> {
                                MiniController(
                                    title = cs.source.title,
                                    isPlaying = !cs.isPaused,
                                    onTogglePlayPause = { viewModel.toggleCastPlayPause() },
                                    onStop = { viewModel.stopCasting() },
                                    onExpand = { showControllerSheet = true }
                                )
                            }
                            else -> Unit
                        }

                        Surface(color = colors.surface) {
                            val tab = activeTab
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    onClick = { viewModel.handleSystemBack() },
                                    enabled = tab != null && (tab.canGoBack || !tab.isHome)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                        contentDescription = "Back",
                                        tint = if (tab != null && (tab.canGoBack || !tab.isHome)) {
                                            colors.textPrimary
                                        } else {
                                            colors.textSecondary.copy(alpha = 0.4f)
                                        }
                                    )
                                }

                                IconButton(
                                    onClick = { viewModel.goForward() },
                                    enabled = tab?.canGoForward == true
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                        contentDescription = "Forward",
                                        tint = if (tab?.canGoForward == true) {
                                            colors.textPrimary
                                        } else {
                                            colors.textSecondary.copy(alpha = 0.4f)
                                        }
                                    )
                                }

                                IconButton(
                                    onClick = { viewModel.reloadOrStop() },
                                    enabled = tab != null && !tab.isHome
                                ) {
                                    Icon(
                                        imageVector = if (tab?.isLoading == true) {
                                            Icons.Rounded.Close
                                        } else {
                                            Icons.Rounded.Refresh
                                        },
                                        contentDescription = if (tab?.isLoading == true) "Stop" else "Reload",
                                        tint = if (tab != null && !tab.isHome) {
                                            colors.textPrimary
                                        } else {
                                            colors.textSecondary.copy(alpha = 0.4f)
                                        }
                                    )
                                }

                                IconButton(
                                    onClick = {
                                        viewModel.toggleBookmark { saved ->
                                            scope.launch {
                                                snackbarHostState.showSnackbar(
                                                    if (saved) "Bookmark saved" else "Bookmark removed"
                                                )
                                            }
                                        }
                                    },
                                    enabled = tab != null && !tab.isHome
                                ) {
                                    Icon(
                                        imageVector = if (isBookmarked) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                        contentDescription = if (isBookmarked) "Remove bookmark" else "Add bookmark",
                                        tint = if (isBookmarked) colors.glowAmber else colors.textPrimary
                                    )
                                }

                                IconButton(onClick = { showTabsSheet = true }) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        border = BorderStroke(1.5.dp, colors.textPrimary),
                                        color = colors.surface
                                    ) {
                                        Text(
                                            text = if (tabs.size > 99) "99+" else tabs.size.toString(),
                                            color = colors.textPrimary,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }

                                Box {
                                    IconButton(onClick = { showOverflowMenu = true }) {
                                        Icon(
                                            imageVector = Icons.Rounded.MoreVert,
                                            contentDescription = "More options",
                                            tint = colors.textPrimary
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = showOverflowMenu,
                                        onDismissRequest = { showOverflowMenu = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("Desktop site") },
                                            trailingIcon = {
                                                if (desktopMode) {
                                                    Icon(Icons.Rounded.Check, contentDescription = null)
                                                }
                                            },
                                            onClick = {
                                                showOverflowMenu = false
                                                viewModel.toggleDesktopMode()
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Change user agent (${userAgentMode.label})") },
                                            onClick = {
                                                showOverflowMenu = false
                                                showUserAgentDialog = true
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Find on page") },
                                            onClick = {
                                                showOverflowMenu = false
                                                showFindBar = true
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Add to home screen") },
                                            onClick = {
                                                showOverflowMenu = false
                                                val pageUrl = activeTab?.url.orEmpty()
                                                if (pageUrl.isBlank()) {
                                                    scope.launch {
                                                        snackbarHostState.showSnackbar("Open a website first")
                                                    }
                                                } else {
                                                    pinPageShortcut(
                                                        context = context,
                                                        title = activeTab?.title.orEmpty().ifBlank { pageUrl },
                                                        url = pageUrl
                                                    ) { msg ->
                                                        scope.launch { snackbarHostState.showSnackbar(msg) }
                                                    }
                                                }
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Share") },
                                            onClick = {
                                                showOverflowMenu = false
                                                val urlToShare = activeTab?.url.orEmpty()
                                                if (urlToShare.isBlank()) {
                                                    scope.launch {
                                                        snackbarHostState.showSnackbar("Open a website to share")
                                                    }
                                                } else {
                                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                                        type = "text/plain"
                                                        putExtra(Intent.EXTRA_TEXT, urlToShare)
                                                    }
                                                    context.startActivity(Intent.createChooser(intent, "Share link"))
                                                }
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Report ad") },
                                            onClick = {
                                                showOverflowMenu = false
                                                reportAdHostInput = viewModel.getSuggestedAdHost() ?: ""
                                            }
                                        )
                                        HorizontalDivider()
                                        DropdownMenuItem(
                                            text = {
                                                Text("Exit and erase everything", color = colors.drmRed)
                                            },
                                            onClick = {
                                                showOverflowMenu = false
                                                showEraseDialog = true
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    val tab = activeTab
                    when {
                        tab == null || tab.isHome -> {
                            HomePage(
                                searchEngine = searchEngine,
                                bookmarks = bookmarks,
                                mostVisited = mostVisited,
                                recentVideos = recentVideos,
                                onSubmitQuery = { viewModel.submitAddress(it) },
                                onOpenShortcut = { viewModel.openUrl(it) },
                                onSelectSearchEngine = { showSearchEngineDialog = true }
                            )
                        }
                        tab.errorMessage != null -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                EmptyState(
                                    icon = Icons.Rounded.CloudOff,
                                    title = stringResource(R.string.no_internet_title),
                                    subtitle = tab.errorMessage,
                                    actionLabel = stringResource(R.string.retry),
                                    onAction = { viewModel.reloadOrStop() }
                                )
                            }
                        }
                        else -> {
                            WebViewHost(
                                tabId = tab.id,
                                tabManager = viewModel.tabManager,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }
        }

        fullscreenState?.let { fs ->
            FullscreenVideoHost(fullscreenState = fs)
        }
    }

    if (showTabsSheet) {
        TabsSheet(
            tabs = tabs,
            activeTabId = activeTab?.id.orEmpty(),
            onSelectTab = { viewModel.switchTab(it) },
            onCloseTab = { viewModel.closeTab(it) },
            onNewTab = { viewModel.newTab() },
            onDismiss = { showTabsSheet = false }
        )
    }

    if (showSourcesSheet) {
        val activePlayingId = (castState as? CastState.Playing)?.source?.id
        SourcesSheet(
            rankedSources = rankedSources,
            subtitles = subtitles,
            routeThroughPhone = routeThroughPhone,
            activePlayingSourceId = activePlayingId,
            onRouteThroughPhoneChange = { viewModel.setRouteThroughPhone(it) },
            onPlayBest = { best -> handleSourceSelected(best) },
            onSelectSource = { source -> handleSourceSelected(source) },
            onSelectAudioTrack = { src, trackId -> viewModel.selectAudioTrackOnSource(src, trackId) },
            onSourceAction = { source, action ->
                when (action) {
                    SourceAction.CAST -> handleSourceSelected(source)
                    SourceAction.PLAY_ON_PHONE -> {
                        if (source.isDrm) {
                            scope.launch {
                                snackbarHostState.showSnackbar(context.getString(R.string.drm_not_supported))
                            }
                        } else {
                            showSourcesSheet = false
                            onNavigatePlayer(source)
                        }
                    }
                    SourceAction.DOWNLOAD -> {
                        showSourcesSheet = false
                        viewModel.enqueueSourceDownload(source) { msg ->
                            scope.launch { snackbarHostState.showSnackbar(msg) }
                        }
                    }
                    SourceAction.COPY_LINK -> {
                        clipboard.setText(AnnotatedString(source.url))
                        showSourcesSheet = false
                        scope.launch { snackbarHostState.showSnackbar("Link copied") }
                    }
                    SourceAction.ADD_TO_QUEUE -> {
                        showSourcesSheet = false
                        viewModel.addToQueue(source) {
                            scope.launch { snackbarHostState.showSnackbar("Added to Queue") }
                        }
                    }
                    SourceAction.ADD_TO_PLAYLIST -> {
                        showSourcesSheet = false
                        playlistPickerSource = source
                    }
                    SourceAction.MARK_NOT_WORKING -> {
                        viewModel.markSourceNotWorking(source)
                    }
                    SourceAction.TRY_NEXT_SOURCE -> {
                        showSourcesSheet = false
                        viewModel.tryNextSource(source)
                    }
                }
            },
            onCopySubtitleLink = { sub ->
                clipboard.setText(AnnotatedString(sub.url))
                scope.launch { snackbarHostState.showSnackbar("Subtitle link copied") }
            },
            onRescanPage = { viewModel.triggerManualVideoScan() },
            onDismiss = { showSourcesSheet = false }
        )
    }

    if (showDevicePicker) {
        DevicePickerSheet(
            castState = castState,
            devices = castDevices,
            onSelectDevice = { device ->
                viewModel.connectAndMaybeCast(device) { didStartPlayback ->
                    showDevicePicker = false
                    if (didStartPlayback) {
                        showControllerSheet = true
                    }
                }
            },
            onRetryDiscovery = { viewModel.startDeviceDiscovery() },
            onDismiss = {
                showDevicePicker = false
                viewModel.clearPendingSource()
                viewModel.stopDeviceDiscovery()
            }
        )
    }

    if (showControllerSheet) {
        ControllerSheet(
            castState = castState,
            subtitles = viewModel.getCastSubtitles(),
            onPlayPause = { viewModel.toggleCastPlayPause() },
            onSeek = { viewModel.seekCast(it) },
            onVolumeChange = { viewModel.setCastVolume(it) },
            onSelectSubtitle = { viewModel.selectCastSubtitle(it) },
            onPickLocalSubtitle = { uri, label, isSrt ->
                viewModel.addLocalSubtitleToCast(uri, label, isSrt)
            },
            onAddSubtitleUrl = { url -> viewModel.addSubtitleUrlToCast(url) },
            onSelectAudioTrack = { track -> viewModel.selectCastAudioTrack(track) },
            onStopCasting = { viewModel.stopCasting() },
            onDismiss = { showControllerSheet = false }
        )
    }

    if (fallbackState.allFailed) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissFallbackSummary() },
            title = { Text("None of the sources played") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    fallbackState.failures.forEach { failure ->
                        Text(
                            text = "• ${failure.source.quality.ifBlank { failure.source.type.name }} (${failure.route.label}): ${failure.reason}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.dismissFallbackSummary()
                    viewModel.retryFallback()
                }) { Text("Try again") }
            },
            dismissButton = {
                TextButton(onClick = {
                    viewModel.dismissFallbackSummary()
                    viewModel.triggerManualVideoScan()
                }) { Text("Search page for videos") }
            }
        )
    }

    val pendingDl = pendingDownloadReq
    if (pendingDl != null) {
        AlertDialog(
            onDismissRequest = { pendingDownloadReq = null },
            title = { Text("Download file?") },
            text = { Text("${pendingDl.fileName}\n${pendingDl.url}") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDownloadReq = null
                    viewModel.enqueueBrowserDownload(pendingDl) { msg ->
                        scope.launch { snackbarHostState.showSnackbar(msg) }
                    }
                }) { Text("Download") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDownloadReq = null }) { Text("Cancel") }
            }
        )
    }

    val plSource = playlistPickerSource
    if (plSource != null) {
        AlertDialog(
            onDismissRequest = { playlistPickerSource = null },
            title = { Text("Add to playlist") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    playlists.forEach { pl ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    playlistPickerSource = null
                                    viewModel.addToPlaylist(pl.id, plSource) {
                                        scope.launch { snackbarHostState.showSnackbar("Added to ${pl.name}") }
                                    }
                                }
                                .padding(vertical = Spacing.sm)
                        ) {
                            Text(pl.name, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    OutlinedTextField(
                        value = newPlaylistNameInput,
                        onValueChange = { newPlaylistNameInput = it },
                        singleLine = true,
                        placeholder = { Text("New playlist name") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val name = newPlaylistNameInput.trim()
                    playlistPickerSource = null
                    newPlaylistNameInput = ""
                    if (name.isNotEmpty()) {
                        viewModel.createPlaylistAndAdd(name, plSource) {
                            scope.launch { snackbarHostState.showSnackbar("Added to $name") }
                        }
                    }
                }) { Text("Create & add") }
            },
            dismissButton = {
                TextButton(onClick = { playlistPickerSource = null; newPlaylistNameInput = "" }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showNearbyPermissionDialog) {
        AlertDialog(
            onDismissRequest = {
                showNearbyPermissionDialog = false
                pendingCastActionAfterPermission = null
                viewModel.clearPendingSource()
            },
            title = { Text("Allow Nearby Wi-Fi devices") },
            text = {
                Text(
                    "TV Caster uses Nearby Wi-Fi devices access to discover Chromecast and smart TVs on your Wi-Fi network. It never reads your location."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showNearbyPermissionDialog = false
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        nearbyPermissionLauncher.launch(Manifest.permission.NEARBY_WIFI_DEVICES)
                    }
                }) { Text("Allow") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showNearbyPermissionDialog = false
                    pendingCastActionAfterPermission = null
                    viewModel.clearPendingSource()
                }) { Text("Not now") }
            }
        )
    }

    if (showPermissionDeniedDialog) {
        AlertDialog(
            onDismissRequest = { showPermissionDeniedDialog = false },
            title = { Text("Permission needed to find TVs") },
            text = {
                Text("Nearby devices permission was denied. Enable it in App Settings so TV Caster can find TVs on your Wi-Fi.")
            },
            confirmButton = {
                TextButton(onClick = {
                    showPermissionDeniedDialog = false
                    openAppDetailsSettings(context)
                }) { Text("Open Settings") }
            },
            dismissButton = {
                TextButton(onClick = { showPermissionDeniedDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showBatteryOptDialog) {
        AlertDialog(
            onDismissRequest = {
                showBatteryOptDialog = false
                viewModel.markBatteryOptimizationAsked()
            },
            title = { Text("Keep casting when screen is off") },
            text = {
                Text("When routing video through your phone, Android battery optimization can pause the local proxy if the screen turns off. Exempt TV Caster to keep playback uninterrupted.")
            },
            confirmButton = {
                TextButton(onClick = {
                    showBatteryOptDialog = false
                    viewModel.markBatteryOptimizationAsked()
                    val reqIntent = Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:${context.packageName}")
                    )
                    runCatching { context.startActivity(reqIntent) }.onFailure {
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        }
                    }
                }) { Text("Allow") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showBatteryOptDialog = false
                    viewModel.markBatteryOptimizationAsked()
                }) { Text("Skip") }
            }
        )
    }

    if (showSearchEngineDialog) {
        AlertDialog(
            onDismissRequest = { showSearchEngineDialog = false },
            title = { Text("Search engine") },
            text = {
                Column {
                    SearchEngine.entries.forEach { engine ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = Spacing.xs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = engine == searchEngine,
                                onClick = {
                                    viewModel.setSearchEngine(engine)
                                    showSearchEngineDialog = false
                                }
                            )
                            Text(engine.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = Spacing.sm))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSearchEngineDialog = false }) { Text("Close") } }
        )
    }

    if (showUserAgentDialog) {
        AlertDialog(
            onDismissRequest = { showUserAgentDialog = false },
            title = { Text("User agent") },
            text = {
                Column {
                    UserAgentMode.entries.forEach { mode ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = Spacing.xs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = mode == userAgentMode,
                                onClick = {
                                    viewModel.setUserAgentMode(mode)
                                    showUserAgentDialog = false
                                }
                            )
                            Text(mode.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = Spacing.sm))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showUserAgentDialog = false }) { Text("Close") } }
        )
    }

    val pendingAdHost = reportAdHostInput
    if (pendingAdHost != null) {
        AlertDialog(
            onDismissRequest = { reportAdHostInput = null },
            title = { Text("Report ad host") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Text("Add this host to your custom blocklist:", style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(
                        value = pendingAdHost,
                        onValueChange = { reportAdHostInput = it },
                        singleLine = true,
                        label = { Text("Host") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val added = viewModel.reportAdHost(pendingAdHost)
                    reportAdHostInput = null
                    if (added != null) {
                        scope.launch { snackbarHostState.showSnackbar("Blocked $added") }
                    }
                }) { Text("Block host") }
            },
            dismissButton = { TextButton(onClick = { reportAdHostInput = null }) { Text("Cancel") } }
        )
    }

    if (showEraseDialog) {
        AlertDialog(
            onDismissRequest = { showEraseDialog = false },
            title = { Text("Exit and erase everything?") },
            text = {
                Text("This clears WebView cache, cookies, storage, history, and closes all open tabs.")
            },
            confirmButton = {
                TextButton(onClick = {
                    showEraseDialog = false
                    viewModel.eraseEverythingAndExit(onExitApp)
                }) {
                    Text("Erase & Exit", color = colors.drmRed)
                }
            },
            dismissButton = { TextButton(onClick = { showEraseDialog = false }) { Text("Cancel") } }
        )
    }

    val linkUrl = longPressedLinkUrl
    if (linkUrl != null) {
        AlertDialog(
            onDismissRequest = { longPressedLinkUrl = null },
            title = {
                Text(
                    text = linkUrl,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    longPressedLinkUrl = null
                    viewModel.newTab(linkUrl)
                }) { Text("Open in new tab") }
            },
            dismissButton = {
                TextButton(onClick = {
                    longPressedLinkUrl = null
                    clipboard.setText(AnnotatedString(linkUrl))
                    scope.launch { snackbarHostState.showSnackbar("Link copied") }
                }) { Text("Copy link") }
            }
        )
    }
}

private fun pinPageShortcut(
    context: android.content.Context,
    title: String,
    url: String,
    onFeedback: (String) -> Unit
) {
    if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
        onFeedback("Home screen shortcuts are not supported on this launcher")
        return
    }
    val launchIntent = Intent(context, MainActivity::class.java).apply {
        action = Intent.ACTION_VIEW
        putExtra(MainActivity.EXTRA_OPEN_URL, url)
    }
    val shortcut = ShortcutInfoCompat.Builder(context, "tvcaster_${url.hashCode()}")
        .setShortLabel(title.take(24))
        .setLongLabel(title.take(48))
        .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
        .setIntent(launchIntent)
        .build()
    ShortcutManagerCompat.requestPinShortcut(context, shortcut, null)
    onFeedback("Shortcut requested")
}

private fun openAppDetailsSettings(context: android.content.Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null)
    )
    runCatching { context.startActivity(intent) }
}

@Composable
private fun FindOnPageBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit
) {
    val colors = TVCasterThemeTokens.colors
    Surface(color = colors.surfaceHigh) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                placeholder = { Text("Find on page") },
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onPrev) {
                Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Previous match")
            }
            IconButton(onClick = onNext) {
                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Next match")
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, contentDescription = "Close find")
            }
        }
    }
}
