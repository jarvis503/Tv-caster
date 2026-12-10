package com.tvcaster.app.ui.screens.controller

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tvcaster.app.cast.CastProtocol
import com.tvcaster.app.cast.CastState
import com.tvcaster.app.detect.AudioTrack
import com.tvcaster.app.detect.Subtitle
import com.tvcaster.app.ui.components.AppBottomSheet
import com.tvcaster.app.ui.theme.Spacing
import com.tvcaster.app.ui.theme.TVCasterShapes
import com.tvcaster.app.ui.theme.TVCasterThemeTokens
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ControllerSheet(
    castState: CastState,
    subtitles: List<Subtitle>,
    onPlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onSelectSubtitle: (String?) -> Unit,
    onPickLocalSubtitle: ((Uri, String, Boolean) -> Unit)? = null,
    onAddSubtitleUrl: ((String) -> Unit)? = null,
    onSelectAudioTrack: ((AudioTrack) -> Unit)? = null,
    onStopCasting: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = TVCasterThemeTokens.colors
    val context = LocalContext.current
    var showRemainingTime by remember { mutableStateOf(true) }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var showSubtitleUrlDialog by remember { mutableStateOf(false) }
    var subtitleUrlInput by remember { mutableStateOf("") }
    var showAudioDialog by remember { mutableStateOf(false) }

    val safSubLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null && onPickLocalSubtitle != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val name = uri.lastPathSegment?.substringAfterLast('/') ?: "Local subtitle"
            val isSrt = name.endsWith(".srt", ignoreCase = true)
            onPickLocalSubtitle(uri, name, isSrt)
        }
    }

    val sheetTitle = when (castState) {
        is CastState.Playing -> castState.source.title.ifBlank { "Casting" }
        is CastState.Connected -> castState.device.name
        is CastState.Connecting -> "Connecting to ${castState.device.name}"
        is CastState.Error -> "Cast error"
        else -> "Cast controller"
    }

    AppBottomSheet(
        title = sheetTitle,
        onDismiss = onDismiss
    ) {
        when (castState) {
            is CastState.Playing -> {
                val durationMs = castState.durationMs.coerceAtLeast(0L)
                var isScrubbing by remember { mutableStateOf(false) }
                var scrubPositionMs by remember { mutableFloatStateOf(castState.positionMs.toFloat()) }
                val effectivePositionMs = if (isScrubbing) {
                    scrubPositionMs.toLong()
                } else {
                    castState.positionMs.coerceAtLeast(0L)
                }

                // Route badge + buffering / switching-audio indicator
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.castCyan.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = castState.route.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.castCyan,
                            modifier = Modifier.padding(horizontal = Spacing.sm, vertical = Spacing.xs)
                        )
                    }
                    castState.device?.let { dev ->
                        Text(
                            text = dev.name,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                            modifier = Modifier.weight(1f)
                        )
                    } ?: Spacer(modifier = Modifier.weight(1f))

                    if (castState.isSwitchingAudio) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = colors.glowAmber
                        )
                        Text(
                            text = "Switching audio...",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.glowAmber
                        )
                    } else if (castState.isBuffering) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = colors.glowAmber
                        )
                        Text(
                            text = "Buffering",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.glowAmber
                        )
                    }
                }

                Spacer(modifier = Modifier.height(Spacing.md))

                Slider(
                    value = if (durationMs > 0L) effectivePositionMs.toFloat().coerceIn(0f, durationMs.toFloat()) else 0f,
                    onValueChange = {
                        isScrubbing = true
                        scrubPositionMs = it
                    },
                    onValueChangeFinished = {
                        isScrubbing = false
                        onSeek(scrubPositionMs.toLong())
                    },
                    valueRange = 0f..(durationMs.takeIf { it > 0L }?.toFloat() ?: 1f),
                    enabled = durationMs > 0L,
                    colors = SliderDefaults.colors(
                        thumbColor = colors.castCyan,
                        activeTrackColor = colors.castCyan
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = formatDuration(effectivePositionMs),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                    Text(
                        text = if (durationMs > 0L && showRemainingTime) {
                            "-${formatDuration((durationMs - effectivePositionMs).coerceAtLeast(0L))}"
                        } else if (durationMs > 0L) {
                            formatDuration(durationMs)
                        } else {
                            "Live"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        modifier = Modifier.clickable { showRemainingTime = !showRemainingTime }
                    )
                }

                Spacer(modifier = Modifier.height(Spacing.md))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { onSeek((effectivePositionMs - 10_000L).coerceAtLeast(0L)) }) {
                        Icon(
                            imageVector = Icons.Rounded.Replay10,
                            contentDescription = "Back 10 seconds",
                            tint = colors.textPrimary,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(Spacing.xl))
                    FilledIconButton(
                        onClick = onPlayPause,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = colors.castCyan,
                            contentColor = Color(0xFF001F29)
                        ),
                        modifier = Modifier.size(56.dp)
                    ) {
                        Icon(
                            imageVector = if (castState.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            contentDescription = if (castState.isPaused) "Play" else "Pause",
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(Spacing.xl))
                    IconButton(onClick = { onSeek(effectivePositionMs + 10_000L) }) {
                        Icon(
                            imageVector = Icons.Rounded.Forward10,
                            contentDescription = "Forward 10 seconds",
                            tint = colors.textPrimary,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(Spacing.md))

                var localVolume by remember(castState.volume) { mutableFloatStateOf(castState.volume) }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = "Volume",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(Spacing.sm))
                    Slider(
                        value = localVolume,
                        onValueChange = {
                            localVolume = it
                            onVolumeChange(it)
                        },
                        valueRange = 0f..1f,
                        colors = SliderDefaults.colors(
                            thumbColor = colors.glowAmber,
                            activeTrackColor = colors.glowAmber
                        ),
                        modifier = Modifier.weight(1f)
                    )
                }

                // Audio picker (hidden on DLNA per Step 3b)
                val isDlna = castState.device?.protocol == CastProtocol.DLNA
                if (!isDlna && castState.audioTracks.size >= 2) {
                    val activeAudioLabel = castState.audioTracks
                        .firstOrNull { it.id == castState.activeAudioTrackId }
                        ?.label
                        ?: castState.audioTracks.firstOrNull()?.label
                        ?: "Default"
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showAudioDialog = true }
                            .padding(vertical = Spacing.sm),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Audiotrack,
                            contentDescription = null,
                            tint = colors.textSecondary
                        )
                        Spacer(modifier = Modifier.width(Spacing.md))
                        Text(
                            text = "Audio",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = activeAudioLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.glowAmber
                        )
                    }
                }

                // Subtitle picker
                val activeSubLabel = subtitles
                    .firstOrNull { it.url == castState.activeSubtitleUrl }
                    ?.language
                    ?: "Off"
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showSubtitleDialog = true }
                        .padding(vertical = Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Subtitles,
                        contentDescription = null,
                        tint = colors.textSecondary
                    )
                    Spacer(modifier = Modifier.width(Spacing.md))
                    Text(
                        text = "Subtitles",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = activeSubLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.castCyan
                    )
                }

                Spacer(modifier = Modifier.height(Spacing.md))

                OutlinedButton(
                    onClick = {
                        onStopCasting()
                        onDismiss()
                    },
                    shape = TVCasterShapes.small,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.drmRed),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Stop,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(Spacing.sm))
                    Text("Stop casting")
                }
            }

            is CastState.Connected -> {
                Text(
                    text = "Connected to ${castState.device.name}. Pick a detected video from the glowing icon to start playback.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
                Spacer(modifier = Modifier.height(Spacing.lg))
                OutlinedButton(
                    onClick = {
                        onStopCasting()
                        onDismiss()
                    },
                    shape = TVCasterShapes.small,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.drmRed),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Stop casting")
                }
            }

            is CastState.Error -> {
                Text(
                    text = castState.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.drmRed
                )
                Spacer(modifier = Modifier.height(Spacing.md))
                OutlinedButton(
                    onClick = {
                        onStopCasting()
                        onDismiss()
                    },
                    shape = TVCasterShapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Disconnect")
                }
            }

            else -> {
                Text(
                    text = "Not currently casting.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
            }
        }
    }

    if (showAudioDialog && castState is CastState.Playing) {
        AlertDialog(
            onDismissRequest = { showAudioDialog = false },
            title = { Text("Audio track") },
            text = {
                Column {
                    castState.audioTracks.forEach { track ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectAudioTrack?.invoke(track)
                                    showAudioDialog = false
                                }
                                .padding(vertical = Spacing.xs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = track.id == castState.activeAudioTrackId,
                                onClick = {
                                    onSelectAudioTrack?.invoke(track)
                                    showAudioDialog = false
                                }
                            )
                            val lang = track.language.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                            Text("${track.label}$lang", modifier = Modifier.padding(start = Spacing.sm))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAudioDialog = false }) { Text("Close") }
            }
        )
    }

    if (showSubtitleDialog && castState is CastState.Playing) {
        AlertDialog(
            onDismissRequest = { showSubtitleDialog = false },
            title = { Text("Subtitles") },
            text = {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelectSubtitle(null)
                                showSubtitleDialog = false
                            }
                            .padding(vertical = Spacing.xs),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = castState.activeSubtitleUrl == null,
                            onClick = {
                                onSelectSubtitle(null)
                                showSubtitleDialog = false
                            }
                        )
                        Text("Off", modifier = Modifier.padding(start = Spacing.sm))
                    }
                    subtitles.forEach { sub ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectSubtitle(sub.url)
                                    showSubtitleDialog = false
                                }
                                .padding(vertical = Spacing.xs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = castState.activeSubtitleUrl == sub.url,
                                onClick = {
                                    onSelectSubtitle(sub.url)
                                    showSubtitleDialog = false
                                }
                            )
                            Text(
                                text = "${sub.language} (.${sub.format})",
                                modifier = Modifier.padding(start = Spacing.sm)
                            )
                        }
                    }
                    if (onPickLocalSubtitle != null) {
                        TextButton(onClick = {
                            showSubtitleDialog = false
                            safSubLauncher.launch(arrayOf("text/*", "application/x-subrip", "*/*"))
                        }) {
                            Text("Pick local .srt / .vtt file")
                        }
                    }
                    if (onAddSubtitleUrl != null) {
                        TextButton(onClick = {
                            showSubtitleDialog = false
                            showSubtitleUrlDialog = true
                        }) {
                            Text("Paste subtitle URL")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSubtitleDialog = false }) {
                    Text("Close")
                }
            }
        )
    }

    if (showSubtitleUrlDialog) {
        AlertDialog(
            onDismissRequest = { showSubtitleUrlDialog = false },
            title = { Text("Add subtitle URL") },
            text = {
                OutlinedTextField(
                    value = subtitleUrlInput,
                    onValueChange = { subtitleUrlInput = it },
                    singleLine = true,
                    placeholder = { Text("https://example.com/sub.vtt") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val u = subtitleUrlInput.trim()
                    if (u.startsWith("http", ignoreCase = true)) {
                        onAddSubtitleUrl?.invoke(u)
                    }
                    subtitleUrlInput = ""
                    showSubtitleUrlDialog = false
                }) { Text("Add") }
            },
            dismissButton = {
                TextButton(onClick = { subtitleUrlInput = ""; showSubtitleUrlDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

private fun formatDuration(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}
