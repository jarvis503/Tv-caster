package com.tvcaster.app.ui.screens.debug

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tvcaster.app.detect.DetectionRepository
import com.tvcaster.app.detect.Source
import com.tvcaster.app.ui.components.EmptyState
import com.tvcaster.app.ui.theme.SheetCardShape
import com.tvcaster.app.ui.theme.Spacing
import com.tvcaster.app.ui.theme.TVCasterThemeTokens
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebugScreen(
    detectionRepository: DetectionRepository,
    onBack: () -> Unit
) {
    val colors = TVCasterThemeTokens.colors
    val sources by detectionRepository.currentSources.collectAsStateWithLifecycle()
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    Scaffold(
        containerColor = colors.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Debug (${sources.size})") },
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
                },
                actions = {
                    TextButton(
                        enabled = sources.isNotEmpty(),
                        onClick = {
                            val dump = formatDebugReport(sources)
                            clipboard.setText(AnnotatedString(dump))
                            scope.launch {
                                snackbarHostState.showSnackbar("Copied ${sources.size} sources")
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = null,
                            tint = colors.glowAmber
                        )
                        Text(
                            text = " Copy as text",
                            color = colors.glowAmber
                        )
                    }
                }
            )
        }
    ) { padding ->
        if (sources.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                EmptyState(
                    icon = Icons.Rounded.BugReport,
                    title = "No sources detected for current tab",
                    subtitle = "Open a page with a video and press play, then return here to inspect captured headers."
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                items(sources, key = { it.id }) { source ->
                    DebugSourceCard(source = source)
                }
            }
        }
    }
}

@Composable
private fun DebugSourceCard(source: Source) {
    val colors = TVCasterThemeTokens.colors
    Surface(
        color = colors.surface,
        shape = SheetCardShape,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs)
        ) {
            Text(
                text = "${source.type.name} · ${source.quality.ifBlank { "-" }} · ${source.detectionMethod.name}",
                style = MaterialTheme.typography.titleMedium,
                color = colors.glowAmber
            )
            DebugLine("URL", source.url)
            DebugLine("Title", source.title)
            DebugLine("Page", source.pageUrl)
            DebugLine("DRM", source.isDrm.toString(), highlightError = source.isDrm)
            Spacer(modifier = Modifier.height(Spacing.xs))
            DebugLine("Referer", source.headers.referer.ifBlank { "(none)" })
            DebugLine("Origin", source.headers.origin.ifBlank { "(none)" })
            DebugLine("User-Agent", source.headers.userAgent.ifBlank { "(none)" })
            DebugLine("Cookie", source.headers.cookie.ifBlank { "(none)" })
        }
    }
}

@Composable
private fun DebugLine(
    label: String,
    value: String,
    highlightError: Boolean = false
) {
    val colors = TVCasterThemeTokens.colors
    Text(
        text = "$label: $value",
        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
        color = if (highlightError) colors.drmRed else colors.textPrimary
    )
}

private fun formatDebugReport(sources: List<Source>): String {
    return sources.mapIndexed { index, s ->
        buildString {
            appendLine("=== Source ${index + 1} ===")
            appendLine("URL: ${s.url}")
            appendLine("Type: ${s.type.name}")
            appendLine("Quality: ${s.quality}")
            appendLine("Method: ${s.detectionMethod.name}")
            appendLine("DRM: ${s.isDrm}")
            appendLine("Title: ${s.title}")
            appendLine("Page: ${s.pageUrl}")
            appendLine("Referer: ${s.headers.referer}")
            appendLine("Origin: ${s.headers.origin}")
            appendLine("User-Agent: ${s.headers.userAgent}")
            appendLine("Cookie: ${s.headers.cookie}")
        }
    }.joinToString("\n")
}
