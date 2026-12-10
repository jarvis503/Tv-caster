package com.tvcaster.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tvcaster.app.detect.ProbeState
import com.tvcaster.app.detect.Source
import com.tvcaster.app.ui.theme.Spacing
import com.tvcaster.app.ui.theme.TVCasterShapes
import com.tvcaster.app.ui.theme.TVCasterThemeTokens

enum class SourceAction(val label: String) {
    CAST("Cast"),
    PLAY_ON_PHONE("Play on phone"),
    DOWNLOAD("Download"),
    COPY_LINK("Copy link"),
    ADD_TO_QUEUE("Add to queue"),
    ADD_TO_PLAYLIST("Add to playlist"),
    MARK_NOT_WORKING("Mark as not working"),
    TRY_NEXT_SOURCE("Try next source")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SourceRow(
    source: Source,
    onClick: () -> Unit,
    onAction: (SourceAction) -> Unit,
    modifier: Modifier = Modifier,
    isPlaying: Boolean = false,
    isBestSource: Boolean = false,
    onSelectAudioClick: (() -> Unit)? = null,
    onSelectAlternate: ((Source) -> Unit)? = null
) {
    val colors = TVCasterThemeTokens.colors
    var menuExpanded by remember { mutableStateOf(false) }
    var alternatesExpanded by remember { mutableStateOf(false) }
    val isFailed = source.probeState == ProbeState.FAILED

    Column(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (isFailed) 0.6f else 1f)
            .clip(TVCasterShapes.small)
            .clickable(onClick = onClick)
            .padding(horizontal = Spacing.sm, vertical = Spacing.md)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            when {
                isPlaying -> Icon(
                    imageVector = Icons.Rounded.CastConnected,
                    contentDescription = "Currently casting",
                    tint = colors.castCyan,
                    modifier = Modifier.size(22.dp)
                )
                source.probeState == ProbeState.CHECKING -> CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = colors.glowAmber
                )
                source.probeState == ProbeState.FAILED -> Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = "Failed source",
                    tint = colors.drmRed,
                    modifier = Modifier.size(22.dp)
                )
                else -> Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = if (source.isDrm) colors.textSecondary else colors.glowAmber,
                    modifier = Modifier.size(22.dp)
                )
            }

            Spacer(modifier = Modifier.width(Spacing.md))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = source.title.ifBlank { source.host.ifBlank { "Video" } },
                        style = MaterialTheme.typography.bodyMedium,
                        color = when {
                            isPlaying -> colors.castCyan
                            source.isDrm || isFailed -> colors.textSecondary
                            else -> colors.textPrimary
                        },
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isBestSource) {
                        Surface(
                            color = colors.successGreen.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "Best source",
                                color = colors.successGreen,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                }

                val metaParts = buildList {
                    add(source.type.name)
                    if (source.host.isNotBlank()) add(source.host)
                    source.sizeLabel?.let { add(it) }
                    if (isPlaying) add("Playing")
                    if (source.probeState == ProbeState.FAILED) {
                        add(source.failureReason?.let { "Didn't play ($it)" } ?: "Didn't play")
                    }
                }
                Text(
                    text = metaParts.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isPlaying) colors.castCyan else colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(Spacing.sm))

            if (source.isDrm) {
                Surface(
                    color = colors.drmRed.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "DRM",
                        color = colors.drmRed,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = Spacing.sm, vertical = Spacing.xs)
                    )
                }
            } else {
                val qualityText = source.quality.ifBlank {
                    if (source.type.name == "HLS") "Adaptive" else "Video"
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (source.probeState == ProbeState.VERIFIED) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Verified",
                            tint = colors.successGreen,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .background(colors.surfaceHigh, RoundedCornerShape(8.dp))
                            .padding(horizontal = Spacing.sm, vertical = Spacing.xs)
                    ) {
                        Text(
                            text = qualityText,
                            color = colors.textPrimary,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }

            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Source options",
                        tint = colors.textSecondary
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    SourceAction.entries.forEach { action ->
                        DropdownMenuItem(
                            text = { Text(action.label) },
                            onClick = {
                                menuExpanded = false
                                onAction(action)
                            }
                        )
                    }
                }
            }
        }

        // Audio track chip & duplicate group toggle
        val hasMultiAudio = source.audioTracks.size >= 2
        val hasSingleAudio = source.audioTracks.size == 1
        val hasAlternates = source.alternativeSources.isNotEmpty()
        if (hasMultiAudio || hasSingleAudio || hasAlternates) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 34.dp, top = Spacing.xs),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs)
            ) {
                if (hasMultiAudio) {
                    val activeAudio = source.audioTracks.firstOrNull { it.id == source.selectedAudioTrackId }
                        ?: source.audioTracks.firstOrNull { it.isDefault }
                        ?: source.audioTracks.first()
                    Surface(
                        color = colors.surfaceHigh,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.clickable(enabled = onSelectAudioClick != null) {
                            onSelectAudioClick?.invoke()
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = Spacing.sm, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Audiotrack,
                                contentDescription = null,
                                tint = colors.glowAmber,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Audio: ${activeAudio.label}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textPrimary
                            )
                        }
                    }
                } else if (hasSingleAudio) {
                    Text(
                        text = "Only one audio track",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                }

                if (hasAlternates) {
                    Surface(
                        color = colors.surfaceHigh,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.clickable { alternatesExpanded = !alternatesExpanded }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = Spacing.sm, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "+${source.alternativeSources.size} links",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary
                            )
                            Icon(
                                imageVector = if (alternatesExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = colors.textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }

        if (alternatesExpanded && source.alternativeSources.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 34.dp, top = Spacing.xs),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs)
            ) {
                source.alternativeSources.forEach { alt ->
                    Text(
                        text = "• ${alt.quality.ifBlank { alt.type.name }} · ${alt.host}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.castCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectAlternate?.invoke(alt) }
                            .padding(vertical = 2.dp)
                    )
                }
            }
        }
    }
}
