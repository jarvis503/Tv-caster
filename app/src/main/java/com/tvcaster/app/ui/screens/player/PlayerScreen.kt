package com.tvcaster.app.ui.screens.player

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Color as AndroidColor
import android.graphics.Typeface
import android.media.AudioManager
import android.net.Uri
import android.util.Rational
import android.util.TypedValue
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.tvcaster.app.cast.CastState
import com.tvcaster.app.data.SubtitleStyleSettings
import com.tvcaster.app.detect.Source
import com.tvcaster.app.detect.Subtitle
import com.tvcaster.app.di.AppContainer
import com.tvcaster.app.ui.components.EmptyState
import com.tvcaster.app.ui.screens.devices.DevicePickerSheet
import com.tvcaster.app.ui.theme.Spacing
import com.tvcaster.app.ui.theme.TVCasterThemeTokens
import kotlinx.coroutines.delay
import java.util.Locale

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    container: AppContainer,
    onBack: () -> Unit
) {
    val activePair by container.activePlayerSource.collectAsStateWithLifecycle()
    val source = activePair?.first
    val startPosMs = activePair?.second ?: 0L

    if (source == null) {
        EmptyState(
            icon = Icons.Rounded.LockOpen,
            title = "No video selected",
            subtitle = "Pick a video from the browser or library to play on your phone.",
            actionLabel = "Back",
            onAction = onBack
        )
        return
    }

    val context = LocalContext.current
    val viewModel: PlayerViewModel = viewModel(
        key = "${source.id}_$startPosMs",
        factory = PlayerViewModel.Factory(context, container, source, startPosMs)
    )

    PlayerScreenContent(
        source = source,
        viewModel = viewModel,
        routeThroughPhone = container.detectionRepository.routeThroughPhone.collectAsStateWithLifecycle().value,
        onBack = onBack
    )
}

@OptIn(UnstableApi::class)
@Composable
private fun PlayerScreenContent(
    source: Source,
    viewModel: PlayerViewModel,
    routeThroughPhone: Boolean,
    onBack: () -> Unit
) {
    val colors = TVCasterThemeTokens.colors
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val audioManager = remember(context) { context.getSystemService(AudioManager::class.java) }

    val exoPlayer = remember { viewModel.getOrCreatePlayer() }
    val isPlaying by viewModel.isPlaying.collectAsStateWithLifecycle()
    val isBuffering by viewModel.isBuffering.collectAsStateWithLifecycle()
    val positionMs by viewModel.positionMs.collectAsStateWithLifecycle()
    val durationMs by viewModel.durationMs.collectAsStateWithLifecycle()
    val playbackSpeed by viewModel.playbackSpeed.collectAsStateWithLifecycle()
    val aspectMode by viewModel.aspectMode.collectAsStateWithLifecycle()
    val audioOptions by viewModel.audioOptions.collectAsStateWithLifecycle()
    val subtitleOptions by viewModel.subtitleOptions.collectAsStateWithLifecycle()
    val subtitleStyle by viewModel.subtitleStyle.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val castState by viewModel.castState.collectAsStateWithLifecycle()
    val castDevices by viewModel.castDevices.collectAsStateWithLifecycle()

    var showControls by remember { mutableStateOf(true) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var gestureHudText by remember { mutableStateOf<String?>(null) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showAudioDialog by remember { mutableStateOf(false) }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var showSubtitleStyleDialog by remember { mutableStateOf(false) }
    var showSubtitleUrlDialog by remember { mutableStateOf(false) }
    var subtitleUrlInput by remember { mutableStateOf("") }
    var showDevicePicker by remember { mutableStateOf(false) }

    val safSubtitleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val name = uri.lastPathSegment?.substringAfterLast('/') ?: "Local subtitle"
            val format = if (name.endsWith(".srt", ignoreCase = true)) "srt" else "vtt"
            viewModel.addExternalSubtitle(Subtitle(url = uri.toString(), language = name, format = format))
        }
    }

    // Immersive landscape while in player
    DisposableEffect(activity) {
        val prevOrientation = activity?.requestedOrientation
            ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        activity?.window?.let { window ->
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity?.requestedOrientation = prevOrientation
            activity?.window?.let { window ->
                WindowCompat.getInsetsController(window, window.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // Keep screen awake while actively playing
    LaunchedEffect(isPlaying, activity) {
        if (isPlaying) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    LaunchedEffect(showControls, isPlaying) {
        if (showControls && isPlaying) {
            delay(4_000L)
            showControls = false
        }
    }

    LaunchedEffect(gestureHudText) {
        if (gestureHudText != null) {
            delay(900L)
            gestureHudText = null
        }
    }

    val isInPip = activity?.isInPictureInPictureMode == true

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { containerSize = it }
            .pointerInput(containerSize) {
                detectTapGestures(
                    onTap = { showControls = !showControls },
                    onDoubleTap = { offset ->
                        val isLeft = offset.x < containerSize.width / 2f
                        if (isLeft) {
                            viewModel.seekBy(-10_000L)
                            gestureHudText = "-10 s"
                        } else {
                            viewModel.seekBy(10_000L)
                            gestureHudText = "+10 s"
                        }
                    }
                )
            }
            .pointerInput(containerSize, activity, audioManager) {
                detectVerticalDragGestures { change, dragAmount ->
                    val width = containerSize.width.takeIf { it > 0 } ?: return@detectVerticalDragGestures
                    val height = containerSize.height.takeIf { it > 0 } ?: return@detectVerticalDragGestures
                    val isLeftSide = change.position.x < width / 2f
                    val deltaFraction = -dragAmount / height.toFloat()

                    if (isLeftSide && activity != null) {
                        val lp = activity.window.attributes
                        val current = if (lp.screenBrightness < 0f) 0.5f else lp.screenBrightness
                        val next = (current + deltaFraction).coerceIn(0.05f, 1.0f)
                        lp.screenBrightness = next
                        activity.window.attributes = lp
                        gestureHudText = "Brightness ${(next * 100).toInt()}%"
                    } else if (!isLeftSide && audioManager != null) {
                        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                        val step = if (deltaFraction > 0.02f) 1 else if (deltaFraction < -0.02f) -1 else 0
                        if (step != 0) {
                            val next = (curVol + step).coerceIn(0, maxVol)
                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
                            gestureHudText = "Volume ${(next * 100) / maxVol}%"
                        }
                    }
                }
            }
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            update = { pv ->
                pv.resizeMode = when (aspectMode) {
                    PlayerAspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    PlayerAspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                    PlayerAspectMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                }
                pv.subtitleView?.apply {
                    setApplyEmbeddedStyles(false)
                    setApplyEmbeddedFontSizes(false)
                    setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, 18f * subtitleStyle.fontScale)
                    val edgeType = when (subtitleStyle.edgeType) {
                        0 -> CaptionStyleCompat.EDGE_TYPE_NONE
                        2 -> CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
                        else -> CaptionStyleCompat.EDGE_TYPE_OUTLINE
                    }
                    setStyle(
                        CaptionStyleCompat(
                            subtitleStyle.textColor,
                            subtitleStyle.backgroundColor,
                            AndroidColor.TRANSPARENT,
                            edgeType,
                            AndroidColor.BLACK,
                            Typeface.DEFAULT_BOLD
                        )
                    )
                }
            }
        )

        if (isBuffering && errorMessage == null) {
            CircularProgressIndicator(
                color = colors.glowAmber,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        gestureHudText?.let { hud ->
            Surface(
                color = Color.Black.copy(alpha = 0.7f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Text(
                    text = hud,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm)
                )
            }
        }

        errorMessage?.let { err ->
            Surface(
                color = colors.surface.copy(alpha = 0.95f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(Spacing.xl)
            ) {
                Column(
                    modifier = Modifier.padding(Spacing.lg),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm)
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.drmRed
                    )
                    Button(onClick = onBack) {
                        Text("Go back")
                    }
                }
            }
        }

        if (showControls && !isInPip && errorMessage == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .padding(Spacing.lg)
            ) {
                // Top bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White
                        )
                    }
                    Text(
                        text = source.title.ifBlank { "Video" },
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            if (castState is CastState.Connected || castState is CastState.Playing) {
                                viewModel.castCurrentVideo(null, routeThroughPhone) { onBack() }
                            } else {
                                viewModel.startDiscovery()
                                showDevicePicker = true
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Cast,
                            contentDescription = "Cast this",
                            tint = colors.castCyan
                        )
                    }
                    IconButton(
                        onClick = {
                            val params = PictureInPictureParams.Builder()
                                .setAspectRatio(Rational(16, 9))
                                .build()
                            runCatching { activity?.enterPictureInPictureMode(params) }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PictureInPictureAlt,
                            contentDescription = "Picture in picture",
                            tint = Color.White
                        )
                    }
                }

                // Center transport controls
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xl),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { viewModel.seekBy(-10_000L) }) {
                        Icon(
                            imageVector = Icons.Rounded.Replay10,
                            contentDescription = "Back 10 seconds",
                            tint = Color.White,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                    FilledIconButton(
                        onClick = { viewModel.togglePlayPause() },
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = colors.glowAmber,
                            contentColor = Color(0xFF1A1200)
                        ),
                        modifier = Modifier.size(64.dp)
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            modifier = Modifier.size(36.dp)
                        )
                    }
                    IconButton(onClick = { viewModel.seekBy(10_000L) }) {
                        Icon(
                            imageVector = Icons.Rounded.Forward10,
                            contentDescription = "Forward 10 seconds",
                            tint = Color.White,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }

                // Bottom seek & track pills
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                ) {
                    var scrubbing by remember { mutableStateOf(false) }
                    var scrubPos by remember { mutableFloatStateOf(0f) }
                    val sliderVal = if (scrubbing) scrubPos else positionMs.toFloat()

                    Slider(
                        value = if (durationMs > 0L) sliderVal.coerceIn(0f, durationMs.toFloat()) else 0f,
                        onValueChange = {
                            scrubbing = true
                            scrubPos = it
                        },
                        onValueChangeFinished = {
                            scrubbing = false
                            viewModel.seekTo(scrubPos.toLong())
                        },
                        valueRange = 0f..(durationMs.takeIf { it > 0L }?.toFloat() ?: 1f),
                        colors = SliderDefaults.colors(
                            thumbColor = colors.glowAmber,
                            activeTrackColor = colors.glowAmber
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${formatMs(positionMs)} / ${formatMs(durationMs)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { showSpeedDialog = true }) {
                            Icon(Icons.Rounded.Speed, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("${playbackSpeed}x", color = Color.White)
                        }
                        TextButton(onClick = { showAudioDialog = true }) {
                            Icon(Icons.Rounded.Audiotrack, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Audio", color = Color.White)
                        }
                        TextButton(onClick = { showSubtitleDialog = true }) {
                            Icon(Icons.Rounded.Subtitles, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Subs", color = Color.White)
                        }
                        TextButton(onClick = { viewModel.cycleAspectMode() }) {
                            Icon(Icons.Rounded.AspectRatio, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(aspectMode.label, color = Color.White)
                        }
                    }
                }
            }
        }
    }

    if (showSpeedDialog) {
        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        AlertDialog(
            onDismissRequest = { showSpeedDialog = false },
            title = { Text("Playback speed") },
            text = {
                Column {
                    speeds.forEach { spd ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.setPlaybackSpeed(spd)
                                    showSpeedDialog = false
                                }
                                .padding(vertical = Spacing.xs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = spd == playbackSpeed, onClick = {
                                viewModel.setPlaybackSpeed(spd)
                                showSpeedDialog = false
                            })
                            Text("${spd}x", modifier = Modifier.padding(start = Spacing.sm))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSpeedDialog = false }) { Text("Close") } }
        )
    }

    if (showAudioDialog) {
        AlertDialog(
            onDismissRequest = { showAudioDialog = false },
            title = { Text("Audio track") },
            text = {
                if (audioOptions.size <= 1) {
                    Text(
                        text = audioOptions.firstOrNull()?.let { "Only one audio track: ${it.label}" }
                            ?: "Only one audio track",
                        style = MaterialTheme.typography.bodyMedium
                    )
                } else {
                    Column {
                        audioOptions.forEach { opt ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.selectAudioOption(opt)
                                        showAudioDialog = false
                                    }
                                    .padding(vertical = Spacing.xs),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(selected = opt.isSelected, onClick = {
                                    viewModel.selectAudioOption(opt)
                                    showAudioDialog = false
                                })
                                val ch = if (opt.channels > 0) " (${opt.channels}ch)" else ""
                                Text("${opt.label}$ch", modifier = Modifier.padding(start = Spacing.sm))
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAudioDialog = false }) { Text("Close") } }
        )
    }

    if (showSubtitleDialog) {
        AlertDialog(
            onDismissRequest = { showSubtitleDialog = false },
            title = { Text("Subtitles") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    val noneSelected = subtitleOptions.none { it.isSelected }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                viewModel.selectSubtitleOption(null)
                                showSubtitleDialog = false
                            }
                            .padding(vertical = Spacing.xs),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = noneSelected, onClick = {
                            viewModel.selectSubtitleOption(null)
                            showSubtitleDialog = false
                        })
                        Text("Off", modifier = Modifier.padding(start = Spacing.sm))
                    }
                    subtitleOptions.forEach { opt ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.selectSubtitleOption(opt)
                                    showSubtitleDialog = false
                                }
                                .padding(vertical = Spacing.xs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = opt.isSelected, onClick = {
                                viewModel.selectSubtitleOption(opt)
                                showSubtitleDialog = false
                            })
                            Text(opt.label, modifier = Modifier.padding(start = Spacing.sm))
                        }
                    }
                    Spacer(modifier = Modifier.height(Spacing.sm))
                    TextButton(onClick = {
                        showSubtitleDialog = false
                        safSubtitleLauncher.launch(arrayOf("text/*", "application/x-subrip", "*/*"))
                    }) {
                        Text("Pick local .srt / .vtt file")
                    }
                    TextButton(onClick = {
                        showSubtitleDialog = false
                        showSubtitleUrlDialog = true
                    }) {
                        Text("Paste subtitle URL")
                    }
                    TextButton(onClick = {
                        showSubtitleDialog = false
                        showSubtitleStyleDialog = true
                    }) {
                        Text("Subtitle style & timing offset")
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSubtitleDialog = false }) { Text("Close") } }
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
                        val fmt = if (u.contains(".srt", true)) "srt" else "vtt"
                        viewModel.addExternalSubtitle(Subtitle(u, "Custom", fmt))
                    }
                    subtitleUrlInput = ""
                    showSubtitleUrlDialog = false
                }) { Text("Add") }
            },
            dismissButton = {
                TextButton(onClick = { showSubtitleUrlDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showSubtitleStyleDialog) {
        SubtitleStyleDialog(
            current = subtitleStyle,
            onSave = {
                viewModel.updateSubtitleStyle(it)
                showSubtitleStyleDialog = false
            },
            onDismiss = { showSubtitleStyleDialog = false }
        )
    }

    if (showDevicePicker) {
        DevicePickerSheet(
            castState = castState,
            devices = castDevices,
            onSelectDevice = { device ->
                viewModel.castCurrentVideo(device, routeThroughPhone) {
                    showDevicePicker = false
                    onBack()
                }
            },
            onRetryDiscovery = { viewModel.startDiscovery() },
            onDismiss = {
                showDevicePicker = false
                viewModel.stopDiscovery()
            }
        )
    }
}

@Composable
fun SubtitleStyleDialog(
    current: SubtitleStyleSettings,
    onSave: (SubtitleStyleSettings) -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember(current) { mutableStateOf(current) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Subtitle style & timing") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text("Size: ${(draft.fontScale * 100).toInt()}%")
                Slider(
                    value = draft.fontScale,
                    onValueChange = { draft = draft.copy(fontScale = it) },
                    valueRange = 0.75f..1.75f
                )

                Text("Text color")
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    listOf(
                        "White" to AndroidColor.WHITE,
                        "Yellow" to AndroidColor.YELLOW,
                        "Cyan" to AndroidColor.CYAN
                    ).forEach { (label, col) ->
                        TextButton(onClick = { draft = draft.copy(textColor = col) }) {
                            Text(if (draft.textColor == col) "[$label]" else label)
                        }
                    }
                }

                Text("Background")
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    listOf(
                        "None" to AndroidColor.TRANSPARENT,
                        "Dim" to 0x80000000.toInt(),
                        "Dark" to AndroidColor.BLACK
                    ).forEach { (label, col) ->
                        TextButton(onClick = { draft = draft.copy(backgroundColor = col) }) {
                            Text(if (draft.backgroundColor == col) "[$label]" else label)
                        }
                    }
                }

                Text("Edge")
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    listOf("None" to 0, "Outline" to 1, "Shadow" to 2).forEach { (label, mode) ->
                        TextButton(onClick = { draft = draft.copy(edgeType = mode) }) {
                            Text(if (draft.edgeType == mode) "[$label]" else label)
                        }
                    }
                }

                Text("Timing offset: ${draft.offsetMs} ms")
                Row(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { draft = draft.copy(offsetMs = draft.offsetMs - 100L) }) {
                        Text("-100ms")
                    }
                    TextButton(onClick = { draft = draft.copy(offsetMs = 0L) }) {
                        Text("Reset")
                    }
                    TextButton(onClick = { draft = draft.copy(offsetMs = draft.offsetMs + 100L) }) {
                        Text("+100ms")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(draft) }) { Text("Apply") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

private fun formatMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
