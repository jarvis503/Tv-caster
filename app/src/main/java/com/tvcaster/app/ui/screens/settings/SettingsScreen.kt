package com.tvcaster.app.ui.screens.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tvcaster.app.BuildConfig
import com.tvcaster.app.block.HostBlocker
import com.tvcaster.app.browser.UserAgentMode
import com.tvcaster.app.data.CastRoutePreference
import com.tvcaster.app.data.SubtitleStyleSettings
import com.tvcaster.app.di.AppContainer
import com.tvcaster.app.ui.screens.player.SubtitleStyleDialog
import com.tvcaster.app.ui.theme.SheetCardShape
import com.tvcaster.app.ui.theme.Spacing
import com.tvcaster.app.ui.theme.TVCasterThemeTokens
import com.tvcaster.app.ui.theme.ThemeMode
import com.tvcaster.app.util.SearchEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

const val LEGAL_DISCLAIMER =
    "TV Caster does not host, store or provide any video. You are responsible for having the right to view or download the content you play."

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    onOpenAbout: () -> Unit,
    onEraseEverythingAndExit: () -> Unit,
    onBack: () -> Unit
) {
    val colors = TVCasterThemeTokens.colors
    val context = LocalContext.current
    val settingsStore = container.settingsStore
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val themeMode by settingsStore.themeMode.collectAsStateWithLifecycle(ThemeMode.SYSTEM)
    val searchEngine by settingsStore.searchEngine.collectAsStateWithLifecycle(SearchEngine.GOOGLE)
    val userAgentMode by settingsStore.userAgentMode.collectAsStateWithLifecycle(UserAgentMode.ANDROID)
    val desktopMode by settingsStore.desktopMode.collectAsStateWithLifecycle(false)
    val homePageUrl by settingsStore.homePageUrl.collectAsStateWithLifecycle("")
    val restoreTabs by settingsStore.restoreTabs.collectAsStateWithLifecycle(true)
    val adBlockEnabled by settingsStore.adBlockEnabled.collectAsStateWithLifecycle(true)
    val customHosts by settingsStore.customBlockedHosts.collectAsStateWithLifecycle(emptySet())
    val castRoutePref by settingsStore.castRoutePreference.collectAsStateWithLifecycle(CastRoutePreference.ASK)
    val dlnaAlwaysProxy by settingsStore.dlnaAlwaysProxy.collectAsStateWithLifecycle(true)
    val experimentalDlnaHls by settingsStore.experimentalDlnaHls.collectAsStateWithLifecycle(false)
    val preferredAudioLang by settingsStore.preferredAudioLanguage.collectAsStateWithLifecycle("")
    val subtitleStyle by settingsStore.subtitleStyle.collectAsStateWithLifecycle(SubtitleStyleSettings())
    val debugUnlocked by settingsStore.debugUnlocked.collectAsStateWithLifecycle(BuildConfig.DEBUG)

    var showAddHostDialog by remember { mutableStateOf(false) }
    var newHostInput by remember { mutableStateOf("") }
    var showImportUrlDialog by remember { mutableStateOf(false) }
    var importUrlInput by remember { mutableStateOf("") }
    var homeInput by remember(homePageUrl) { mutableStateOf(homePageUrl) }
    var audioLangInput by remember(preferredAudioLang) { mutableStateOf(preferredAudioLang) }
    var showSubtitleStyleDialog by remember { mutableStateOf(false) }
    var showLicensesDialog by remember { mutableStateOf(false) }
    var versionTapCount by remember { mutableIntStateOf(0) }

    val safHostsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val parsed = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.useLines { lines ->
                        HostBlocker.parseHostsFile(lines)
                    }.orEmpty()
                }
                settingsStore.addBlockedHosts(parsed)
                snackbarHostState.showSnackbar("Imported ${parsed.size} hosts")
            }
        }
    }

    Scaffold(
        containerColor = colors.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.surface,
                    titleContentColor = colors.textPrimary
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = colors.textPrimary
                        )
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            item {
                Spacer(modifier = Modifier.height(Spacing.sm))
                SectionHeader("Cast & Audio")
                Text(
                    text = "Default route mode",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
                CastRoutePreference.entries.forEach { pref ->
                    RadioRow(
                        label = pref.label,
                        selected = pref == castRoutePref,
                        onClick = {
                            scope.launch {
                                settingsStore.setCastRoutePreference(pref)
                                container.detectionRepository.setRouteThroughPhone(pref == CastRoutePreference.VIA_PHONE)
                            }
                        }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Always proxy DLNA streams", style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary)
                        Text("Recommended because DLNA TVs often reject site headers", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                    }
                    Switch(checked = dlnaAlwaysProxy, onCheckedChange = { scope.launch { settingsStore.setDlnaAlwaysProxy(it) } })
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("HLS for DLNA TVs (Experimental)", style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary)
                        Text("Experimental: converts HLS playlists into continuous TS streams", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                    }
                    Switch(checked = experimentalDlnaHls, onCheckedChange = { scope.launch { settingsStore.setExperimentalDlnaHls(it) } })
                }
                Spacer(modifier = Modifier.height(Spacing.xs))
                OutlinedTextField(
                    value = audioLangInput,
                    onValueChange = { audioLangInput = it },
                    label = { Text("Preferred audio language (e.g. en, hi, ta)") },
                    singleLine = true,
                    trailingIcon = {
                        TextButton(onClick = {
                            scope.launch {
                                settingsStore.setPreferredAudioLanguage(audioLangInput)
                                snackbarHostState.showSnackbar("Saved audio preference")
                            }
                        }) { Text("Save") }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(Spacing.xs))
                OutlinedButton(
                    onClick = { showSubtitleStyleDialog = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Subtitle style & timing offset")
                }
                HorizontalDivider(color = colors.surfaceHigh, modifier = Modifier.padding(vertical = Spacing.sm))
            }

            item {
                SectionHeader("Browser")
                OutlinedTextField(
                    value = homeInput,
                    onValueChange = { homeInput = it },
                    label = { Text("Custom home page URL (blank = TV Caster Home)") },
                    singleLine = true,
                    trailingIcon = {
                        TextButton(onClick = {
                            scope.launch {
                                settingsStore.setHomePageUrl(homeInput)
                                snackbarHostState.showSnackbar("Saved home page")
                            }
                        }) { Text("Save") }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(Spacing.sm))
                Text("Search engine", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                SearchEngine.entries.forEach { engine ->
                    RadioRow(
                        label = engine.label,
                        selected = engine == searchEngine,
                        onClick = { scope.launch { settingsStore.setSearchEngine(engine) } }
                    )
                }
                Spacer(modifier = Modifier.height(Spacing.sm))
                Text("Default user agent", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                UserAgentMode.entries.forEach { mode ->
                    RadioRow(
                        label = mode.label,
                        selected = mode == userAgentMode,
                        onClick = { scope.launch { settingsStore.setUserAgentMode(mode) } }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Desktop mode default", style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary, modifier = Modifier.weight(1f))
                    Switch(checked = desktopMode, onCheckedChange = { scope.launch { settingsStore.setDesktopMode(it) } })
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Restore open tabs on startup", style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary, modifier = Modifier.weight(1f))
                    Switch(checked = restoreTabs, onCheckedChange = { scope.launch { settingsStore.setRestoreTabs(it) } })
                }
                HorizontalDivider(color = colors.surfaceHigh, modifier = Modifier.padding(vertical = Spacing.sm))
            }

            item {
                SectionHeader("Blocking")
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Enable ad & pop-up blocking", style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary, modifier = Modifier.weight(1f))
                    Switch(checked = adBlockEnabled, onCheckedChange = { scope.launch { settingsStore.setAdBlockEnabled(it) } })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    OutlinedButton(onClick = { showAddHostDialog = true }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Add, contentDescription = null)
                        Text(" Add host")
                    }
                    OutlinedButton(onClick = { showImportUrlDialog = true }, modifier = Modifier.weight(1f)) {
                        Text("Import URL")
                    }
                    OutlinedButton(onClick = { safHostsLauncher.launch(arrayOf("text/*", "*/*")) }, modifier = Modifier.weight(1f)) {
                        Text("Import file")
                    }
                }
                Text(
                    text = "Custom blocked hosts (${customHosts.size})",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(top = Spacing.xs)
                )
            }

            items(customHosts.sorted(), key = { it }) { host ->
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(host, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary, modifier = Modifier.weight(1f))
                    IconButton(onClick = { scope.launch { settingsStore.removeBlockedHost(host) } }) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Remove host", tint = colors.textSecondary)
                    }
                }
            }

            item {
                HorizontalDivider(color = colors.surfaceHigh, modifier = Modifier.padding(vertical = Spacing.sm))
                SectionHeader("Downloads")
                Text(
                    text = "Saved to Movies/TV Caster (visible in your phone Gallery).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
                HorizontalDivider(color = colors.surfaceHigh, modifier = Modifier.padding(vertical = Spacing.sm))
            }

            item {
                SectionHeader("Appearance")
                ThemeMode.entries.forEach { mode ->
                    RadioRow(
                        label = mode.label,
                        selected = mode == themeMode,
                        onClick = { scope.launch { settingsStore.setThemeMode(mode) } }
                    )
                }
                HorizontalDivider(color = colors.surfaceHigh, modifier = Modifier.padding(vertical = Spacing.sm))
            }

            item {
                SectionHeader("Privacy & Battery")
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                container.libraryRepository.clearAllHistory()
                                snackbarHostState.showSnackbar("History cleared")
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Clear history") }
                    OutlinedButton(
                        onClick = {
                            CookieManager.getInstance().removeAllCookies(null)
                            CookieManager.getInstance().flush()
                            WebStorage.getInstance().deleteAllData()
                            container.tabManager.getActiveWebView()?.clearCache(true)
                            scope.launch { snackbarHostState.showSnackbar("Cookies & cache cleared") }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Clear cache") }
                }
                Spacer(modifier = Modifier.height(Spacing.xs))
                OutlinedButton(
                    onClick = {
                        val reqIntent = Intent(
                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:${context.packageName}")
                        )
                        runCatching { context.startActivity(reqIntent) }.onFailure {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Battery optimization settings")
                }
                Spacer(modifier = Modifier.height(Spacing.xs))
                OutlinedButton(
                    onClick = onEraseEverythingAndExit,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Exit and erase everything", color = colors.drmRed)
                }
                HorizontalDivider(color = colors.surfaceHigh, modifier = Modifier.padding(vertical = Spacing.sm))
            }

            item {
                SectionHeader("About")
                Surface(
                    color = colors.surface,
                    shape = SheetCardShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            versionTapCount++
                            if (versionTapCount >= 7) {
                                versionTapCount = 0
                                val next = !debugUnlocked
                                scope.launch {
                                    settingsStore.setDebugUnlocked(next)
                                    snackbarHostState.showSnackbar(
                                        if (next) "Debug menu unlocked in drawer" else "Debug menu hidden"
                                    )
                                }
                            }
                        }
                ) {
                    Column(modifier = Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        Text(
                            text = "TV Caster v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary
                        )
                        Text(
                            text = LEGAL_DISCLAIMER,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            TextButton(onClick = onOpenAbout) { Text("About details") }
                            TextButton(onClick = { showLicensesDialog = true }) { Text("Open source licenses") }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(Spacing.xl))
            }
        }
    }

    if (showAddHostDialog) {
        AlertDialog(
            onDismissRequest = { showAddHostDialog = false },
            title = { Text("Add blocked host") },
            text = {
                OutlinedTextField(
                    value = newHostInput,
                    onValueChange = { newHostInput = it },
                    singleLine = true,
                    placeholder = { Text("ads.example.com") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val normalized = HostBlocker.normalizeHost(newHostInput)
                    if (normalized != null) scope.launch { settingsStore.addBlockedHost(normalized) }
                    newHostInput = ""
                    showAddHostDialog = false
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { newHostInput = ""; showAddHostDialog = false }) { Text("Cancel") } }
        )
    }

    if (showImportUrlDialog) {
        AlertDialog(
            onDismissRequest = { showImportUrlDialog = false },
            title = { Text("Import hosts from URL") },
            text = {
                OutlinedTextField(
                    value = importUrlInput,
                    onValueChange = { importUrlInput = it },
                    singleLine = true,
                    placeholder = { Text("https://example.com/hosts.txt") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val url = importUrlInput.trim()
                    showImportUrlDialog = false
                    importUrlInput = ""
                    if (url.startsWith("http", true)) {
                        scope.launch {
                            val imported = withContext(Dispatchers.IO) {
                                runCatching {
                                    OkHttpClient().newCall(Request.Builder().url(url).get().build())
                                        .execute().use { resp ->
                                            if (!resp.isSuccessful) emptySet()
                                            else HostBlocker.parseHostsFile(resp.body.charStream().buffered().lineSequence())
                                        }
                                }.getOrDefault(emptySet())
                            }
                            settingsStore.addBlockedHosts(imported)
                            snackbarHostState.showSnackbar("Imported ${imported.size} hosts")
                        }
                    }
                }) { Text("Import") }
            },
            dismissButton = { TextButton(onClick = { importUrlInput = ""; showImportUrlDialog = false }) { Text("Cancel") } }
        )
    }

    if (showSubtitleStyleDialog) {
        SubtitleStyleDialog(
            current = subtitleStyle,
            onSave = {
                scope.launch {
                    settingsStore.updateSubtitleStyle(it)
                    container.castManager.updateSubtitleStyle(it)
                }
                showSubtitleStyleDialog = false
            },
            onDismiss = { showSubtitleStyleDialog = false }
        )
    }

    if (showLicensesDialog) {
        AlertDialog(
            onDismissRequest = { showLicensesDialog = false },
            title = { Text("Open source licenses") },
            text = {
                Text(
                    text = "TV Caster uses:\n" +
                        "• Jetpack Compose, AndroidX, Media3 ExoPlayer, Room, DataStore (Apache 2.0)\n" +
                        "• OkHttp & Ktor CIO Server (Apache 2.0)\n" +
                        "• Kotlin & kotlinx-serialization (Apache 2.0)\n" +
                        "• Google Play Services Cast Framework",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                TextButton(onClick = { showLicensesDialog = false }) { Text("Close") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val colors = TVCasterThemeTokens.colors
    Scaffold(
        containerColor = colors.background,
        topBar = {
            TopAppBar(
                title = { Text("About") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.surface,
                    titleContentColor = colors.textPrimary
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = colors.textPrimary
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            Text(
                text = "TV Caster",
                style = MaterialTheme.typography.titleLarge,
                color = colors.glowAmber
            )
            Text(
                text = "Version ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary
            )
            Surface(
                color = colors.surface,
                shape = SheetCardShape,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = LEGAL_DISCLAIMER,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textPrimary,
                    modifier = Modifier.padding(Spacing.lg)
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    val colors = TVCasterThemeTokens.colors
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = colors.glowAmber,
        modifier = Modifier.padding(vertical = Spacing.xs)
    )
}

@Composable
private fun RadioRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = TVCasterThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textPrimary,
            modifier = Modifier.padding(start = Spacing.sm)
        )
    }
}
