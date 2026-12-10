package com.tvcaster.app.ui.screens.sources

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tvcaster.app.cast.CastManager
import com.tvcaster.app.detect.RankedSources
import com.tvcaster.app.detect.Source
import com.tvcaster.app.detect.Subtitle
import com.tvcaster.app.ui.components.AppBottomSheet
import com.tvcaster.app.ui.components.EmptyState
import com.tvcaster.app.ui.components.SourceAction
import com.tvcaster.app.ui.components.SourceRow
import com.tvcaster.app.ui.theme.SheetCardShape
import com.tvcaster.app.ui.theme.Spacing
import com.tvcaster.app.ui.theme.TVCasterShapes
import com.tvcaster.app.ui.theme.TVCasterThemeTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourcesSheet(
    rankedSources: RankedSources,
    subtitles: List<Subtitle>,
    routeThroughPhone: Boolean,
    activePlayingSourceId: String? = null,
    onRouteThroughPhoneChange: (Boolean) -> Unit,
    onPlayBest: (Source) -> Unit,
    onSelectSource: (Source) -> Unit,
    onSelectAudioTrack: (Source, String) -> Unit,
    onSourceAction: (Source, SourceAction) -> Unit,
    onCopySubtitleLink: (Subtitle) -> Unit,
    onRescanPage: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = TVCasterThemeTokens.colors
    val totalCount = rankedSources.playable.size +
        rankedSources.failedOrOther.size +
        rankedSources.probablyAds.size
    val shouldSuggestRouting = !routeThroughPhone &&
        rankedSources.playable.any { !it.isDrm && CastManager.shouldRecommendPhoneRouting(it) }

    var showAdsSection by remember { mutableStateOf(false) }
    var showOtherSection by remember { mutableStateOf(false) }
    var audioPickerSource by remember { mutableStateOf<Source?>(null) }

    AppBottomSheet(
        title = "Videos found ($totalCount)",
        onDismiss = onDismiss,
        headerContent = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Spacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Route video through phone",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = routeThroughPhone,
                    onCheckedChange = onRouteThroughPhoneChange
                )
            }

            val best = rankedSources.bestSource
            if (best != null) {
                Spacer(modifier = Modifier.height(Spacing.sm))
                Button(
                    onClick = { onPlayBest(best) },
                    shape = TVCasterShapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(Spacing.xs))
                    Text("Play best (${best.quality.ifBlank { best.type.name }})")
                }
            }

            if (shouldSuggestRouting) {
                Surface(
                    color = colors.glowAmber.copy(alpha = 0.14f),
                    shape = SheetCardShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = Spacing.sm)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Spacing.md, vertical = Spacing.sm),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "This stream uses headers, HLS/DASH, or subtitles. Phone routing helps avoid CORS errors.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { onRouteThroughPhoneChange(true) }) {
                            Text("Enable", color = colors.glowAmber)
                        }
                    }
                }
            }
        }
    ) {
        if (totalCount == 0) {
            EmptyState(
                icon = Icons.Rounded.VideoLibrary,
                title = "No videos found yet",
                subtitle = "Press play on the video first",
                actionLabel = "Search page for videos",
                onAction = onRescanPage
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 400.dp),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs)
            ) {
                items(rankedSources.playable, key = { it.id }) { source ->
                    SourceRow(
                        source = source,
                        isPlaying = source.id == activePlayingSourceId,
                        isBestSource = source.id == rankedSources.bestSourceId,
                        onClick = { onSelectSource(source) },
                        onAction = { action -> onSourceAction(source, action) },
                        onSelectAudioClick = if (source.audioTracks.size >= 2) {
                            { audioPickerSource = source }
                        } else null,
                        onSelectAlternate = { alt -> onSelectSource(alt) }
                    )
                }

                if (rankedSources.probablyAds.isNotEmpty()) {
                    item {
                        SectionToggleHeader(
                            title = "Probably ads (${rankedSources.probablyAds.size})",
                            expanded = showAdsSection,
                            onClick = { showAdsSection = !showAdsSection }
                        )
                    }
                    if (showAdsSection) {
                        items(rankedSources.probablyAds, key = { "ad_${it.id}" }) { ad ->
                            SourceRow(
                                source = ad,
                                onClick = { onSelectSource(ad) },
                                onAction = { action -> onSourceAction(ad, action) }
                            )
                        }
                    }
                }

                if (rankedSources.failedOrOther.isNotEmpty()) {
                    item {
                        SectionToggleHeader(
                            title = "Other sources (${rankedSources.failedOrOther.size})",
                            expanded = showOtherSection,
                            onClick = { showOtherSection = !showOtherSection }
                        )
                    }
                    if (showOtherSection) {
                        items(rankedSources.failedOrOther, key = { "other_${it.id}" }) { failed ->
                            SourceRow(
                                source = failed,
                                onClick = { onSelectSource(failed) },
                                onAction = { action -> onSourceAction(failed, action) }
                            )
                        }
                    }
                }

                if (subtitles.isNotEmpty()) {
                    item {
                        HorizontalDivider(
                            color = colors.surfaceHigh,
                            modifier = Modifier.padding(vertical = Spacing.sm)
                        )
                        Text(
                            text = "Subtitles (${subtitles.size})",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                            modifier = Modifier.padding(vertical = Spacing.xs)
                        )
                    }
                    items(subtitles, key = { it.url }) { sub ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = Spacing.xs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Subtitles,
                                contentDescription = null,
                                tint = colors.textSecondary
                            )
                            Spacer(modifier = Modifier.width(Spacing.sm))
                            Text(
                                text = "${sub.language} .${sub.format}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { onCopySubtitleLink(sub) }) {
                                Text("Copy")
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(Spacing.xs))
        }
    }

    val targetSource = audioPickerSource
    if (targetSource != null) {
        val currentId = targetSource.selectedAudioTrackId
            ?: targetSource.audioTracks.firstOrNull { it.isDefault }?.id
            ?: targetSource.audioTracks.firstOrNull()?.id

        AlertDialog(
            onDismissRequest = { audioPickerSource = null },
            title = { Text("Audio track") },
            text = {
                Column {
                    targetSource.audioTracks.forEach { track ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectAudioTrack(targetSource, track.id)
                                    audioPickerSource = null
                                }
                                .padding(vertical = Spacing.xs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = track.id == currentId,
                                onClick = {
                                    onSelectAudioTrack(targetSource, track.id)
                                    audioPickerSource = null
                                }
                            )
                            val ch = track.channels?.let { " · ${it}ch" }.orEmpty()
                            val lang = track.language.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                            Text(
                                text = "${track.label}$lang$ch",
                                modifier = Modifier.padding(start = Spacing.sm)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { audioPickerSource = null }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun SectionToggleHeader(
    title: String,
    expanded: Boolean,
    onClick: () -> Unit
) {
    val colors = TVCasterThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = colors.textSecondary,
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            contentDescription = null,
            tint = colors.textSecondary
        )
    }
}
