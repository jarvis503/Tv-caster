package com.tvcaster.app.ui.screens.library

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberSwipeToDismissBoxState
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tvcaster.app.data.BookmarkEntity
import com.tvcaster.app.data.DownloadItemEntity
import com.tvcaster.app.data.DownloadStatus
import com.tvcaster.app.data.HistoryEntryEntity
import com.tvcaster.app.data.PlaylistEntity
import com.tvcaster.app.data.PlaylistItemEntity
import com.tvcaster.app.detect.Source
import com.tvcaster.app.detect.SourceType
import com.tvcaster.app.di.AppContainer
import com.tvcaster.app.ui.components.EmptyState
import com.tvcaster.app.ui.theme.SheetCardShape
import com.tvcaster.app.ui.theme.Spacing
import com.tvcaster.app.ui.theme.TVCasterThemeTokens
import com.tvcaster.app.util.UrlUtils
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private enum class LibraryTab(val title: String) {
    BOOKMARKS("Bookmarks"),
    HISTORY("History"),
    DOWNLOADS("Downloads"),
    PLAYLISTS("Playlists")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    section: String,
    container: AppContainer,
    onOpenUrlInBrowser: (String) -> Unit,
    onPlayOnPhone: (Source) -> Unit,
    onCastSource: (Source) -> Unit,
    onCastPlaylistItems: (List<PlaylistItemEntity>) -> Unit,
    onBack: () -> Unit
) {
    val colors = TVCasterThemeTokens.colors
    val repo = container.libraryRepository
    val downloader = container.downloader
    val scope = rememberCoroutineScope()

    val initialIndex = when (section.lowercase()) {
        "history" -> LibraryTab.HISTORY.ordinal
        "downloads" -> LibraryTab.DOWNLOADS.ordinal
        "playlists", "queue" -> LibraryTab.PLAYLISTS.ordinal
        else -> LibraryTab.BOOKMARKS.ordinal
    }

    var selectedTabIndex by remember { mutableIntStateOf(initialIndex) }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }

    val bookmarks by repo.bookmarks.collectAsStateWithLifecycle(emptyList())
    var historyQuery by remember { mutableStateOf("") }
    val history by repo.searchHistory(historyQuery).collectAsStateWithLifecycle(emptyList())
    val downloads by repo.downloads.collectAsStateWithLifecycle(emptyList())
    val playlists by repo.playlists.collectAsStateWithLifecycle(emptyList())

    Scaffold(
        containerColor = colors.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (selectedIds.isNotEmpty()) "${selectedIds.size} selected" else "Library"
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.surface,
                    titleContentColor = colors.textPrimary
                ),
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (selectedIds.isNotEmpty()) {
                                selectedIds = emptySet()
                            } else {
                                onBack()
                            }
                        }
                    ) {
                        Icon(
                            imageVector = if (selectedIds.isNotEmpty()) Icons.Rounded.Close else Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = colors.textPrimary
                        )
                    }
                },
                actions = {
                    if (selectedIds.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                val ids = selectedIds.toList()
                                selectedIds = emptySet()
                                scope.launch {
                                    when (LibraryTab.entries[selectedTabIndex]) {
                                        LibraryTab.BOOKMARKS -> repo.deleteBookmarks(ids)
                                        LibraryTab.HISTORY -> repo.deleteHistoryItems(ids)
                                        LibraryTab.DOWNLOADS -> {
                                            val toDelete = downloads.filter { it.id in ids }
                                            downloader.deleteDownloads(toDelete)
                                        }
                                        LibraryTab.PLAYLISTS -> repo.removePlaylistItems(ids)
                                    }
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Delete,
                                contentDescription = "Delete selected",
                                tint = colors.drmRed
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            PrimaryTabRow(
                selectedTabIndex = selectedTabIndex,
                containerColor = colors.surface,
                contentColor = colors.glowAmber
            ) {
                LibraryTab.entries.forEachIndexed { idx, tab ->
                    Tab(
                        selected = selectedTabIndex == idx,
                        onClick = {
                            selectedTabIndex = idx
                            selectedIds = emptySet()
                        },
                        text = { Text(tab.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    )
                }
            }

            when (LibraryTab.entries[selectedTabIndex]) {
                LibraryTab.BOOKMARKS -> BookmarksTabContent(
                    bookmarks = bookmarks,
                    selectedIds = selectedIds,
                    onToggleSelect = { id ->
                        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
                    },
                    onOpen = { url -> onOpenUrlInBrowser(url) },
                    onRename = { bm, title -> scope.launch { repo.updateBookmarkTitle(bm, title) } },
                    onDelete = { bm -> scope.launch { repo.deleteBookmarks(listOf(bm.id)) } }
                )

                LibraryTab.HISTORY -> HistoryTabContent(
                    entries = history,
                    query = historyQuery,
                    selectedIds = selectedIds,
                    onQueryChange = { historyQuery = it },
                    onToggleSelect = { id ->
                        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
                    },
                    onOpen = { url -> onOpenUrlInBrowser(url) },
                    onDeleteSingle = { entry -> scope.launch { repo.deleteHistoryItems(listOf(entry.id)) } },
                    onClearRange = { fromMs, toMs -> scope.launch { repo.clearHistoryRange(fromMs, toMs) } },
                    onClearAll = { scope.launch { repo.clearAllHistory() } }
                )

                LibraryTab.DOWNLOADS -> DownloadsTabContent(
                    downloads = downloads,
                    selectedIds = selectedIds,
                    onToggleSelect = { id ->
                        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
                    },
                    onPause = { downloader.pause(it.id) },
                    onResume = { downloader.startOrResume(it.id) },
                    onCancel = { downloader.cancel(it.id) },
                    onDelete = { item -> scope.launch { downloader.deleteDownloads(listOf(item)) } },
                    onPlay = { item ->
                        onPlayOnPhone(
                            Source(
                                id = "dl_${item.id}",
                                url = item.filePath.ifBlank { item.url },
                                type = SourceType.entries.firstOrNull { it.name == item.sourceType } ?: SourceType.MP4,
                                title = item.title,
                                headers = repo.decodeHeaders(item.headersJson)
                            )
                        )
                    },
                    onCast = { item ->
                        onCastSource(
                            Source(
                                id = "dl_${item.id}",
                                url = item.filePath.ifBlank { item.url },
                                type = SourceType.entries.firstOrNull { it.name == item.sourceType } ?: SourceType.MP4,
                                title = item.title,
                                headers = repo.decodeHeaders(item.headersJson)
                            )
                        )
                    }
                )

                LibraryTab.PLAYLISTS -> PlaylistsTabContent(
                    playlists = playlists,
                    repo = repo,
                    selectedIds = selectedIds,
                    onToggleSelect = { id ->
                        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
                    },
                    onCreatePlaylist = { name -> scope.launch { repo.createPlaylist(name) } },
                    onDeletePlaylist = { pl -> scope.launch { repo.deletePlaylist(pl.id) } },
                    onPlayItem = { item -> onPlayOnPhone(repo.toSource(item)) },
                    onCastAll = onCastPlaylistItems,
                    onReopenPage = { pageUrl -> onOpenUrlInBrowser(pageUrl) },
                    onMoveItem = { plId, from, to -> scope.launch { repo.movePlaylistItem(plId, from, to) } },
                    onDeleteItem = { item -> scope.launch { repo.removePlaylistItems(listOf(item.id)) } }
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun BookmarksTabContent(
    bookmarks: List<BookmarkEntity>,
    selectedIds: Set<Long>,
    onToggleSelect: (Long) -> Unit,
    onOpen: (String) -> Unit,
    onRename: (BookmarkEntity, String) -> Unit,
    onDelete: (BookmarkEntity) -> Unit
) {
    val colors = TVCasterThemeTokens.colors
    var editingBookmark by remember { mutableStateOf<BookmarkEntity?>(null) }
    var editTitleInput by remember { mutableStateOf("") }

    if (bookmarks.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EmptyState(
                icon = Icons.Rounded.BookmarkBorder,
                title = "No bookmarks saved yet",
                subtitle = "Tap the star icon in the browser bar to save your favorite video sites."
            )
        }
        return
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        items(bookmarks, key = { it.id }) { bm ->
            val dismissState = rememberSwipeToDismissBoxState()
            SwipeToDismissBox(
                state = dismissState,
                enableDismissFromStartToEnd = false,
                onDismiss = { direction ->
                    if (direction == SwipeToDismissBoxValue.EndToStart) {
                        onDelete(bm)
                    }
                },
                backgroundContent = {}
            ) {
                val isSelected = bm.id in selectedIds
                Surface(
                    color = colors.surface,
                    shape = SheetCardShape,
                    border = if (isSelected) BorderStroke(1.dp, colors.glowAmber) else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            onClick = {
                                if (selectedIds.isNotEmpty()) onToggleSelect(bm.id) else onOpen(bm.url)
                            },
                            onLongClick = { onToggleSelect(bm.id) }
                        )
                ) {
                    Row(
                        modifier = Modifier.padding(Spacing.md),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = bm.title,
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = UrlUtils.extractHost(bm.url).ifBlank { bm.url },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = {
                            editingBookmark = bm
                            editTitleInput = bm.title
                        }) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Rename bookmark", tint = colors.textSecondary)
                        }
                        IconButton(onClick = { onDelete(bm) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete bookmark", tint = colors.textSecondary)
                        }
                    }
                }
            }
        }
    }

    val targetBm = editingBookmark
    if (targetBm != null) {
        AlertDialog(
            onDismissRequest = { editingBookmark = null },
            title = { Text("Edit bookmark title") },
            text = {
                OutlinedTextField(
                    value = editTitleInput,
                    onValueChange = { editTitleInput = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onRename(targetBm, editTitleInput)
                    editingBookmark = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingBookmark = null }) { Text("Cancel") }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HistoryTabContent(
    entries: List<HistoryEntryEntity>,
    query: String,
    selectedIds: Set<Long>,
    onQueryChange: (String) -> Unit,
    onToggleSelect: (Long) -> Unit,
    onOpen: (String) -> Unit,
    onDeleteSingle: (HistoryEntryEntity) -> Unit,
    onClearRange: (Long, Long) -> Unit,
    onClearAll: () -> Unit
) {
    val colors = TVCasterThemeTokens.colors
    var showClearDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(Spacing.md)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                placeholder = { Text("Search history") },
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(Spacing.sm))
            TextButton(onClick = { showClearDialog = true }) {
                Text("Clear", color = colors.drmRed)
            }
        }

        Spacer(modifier = Modifier.height(Spacing.md))

        if (entries.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(
                    icon = Icons.Rounded.History,
                    title = "Your browsing history is empty",
                    subtitle = "Pages you visit appear here grouped by day."
                )
            }
        } else {
            val grouped = remember(entries) {
                entries.groupBy { formatDayGroup(it.visitedAt) }
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                grouped.forEach { (dayLabel, dayEntries) ->
                    item(key = "header_$dayLabel") {
                        Text(
                            text = dayLabel,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.glowAmber,
                            modifier = Modifier.padding(top = Spacing.sm)
                        )
                    }
                    items(dayEntries, key = { it.id }) { entry ->
                        val isSelected = entry.id in selectedIds
                        Surface(
                            color = colors.surface,
                            shape = SheetCardShape,
                            border = if (isSelected) BorderStroke(1.dp, colors.glowAmber) else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = {
                                        if (selectedIds.isNotEmpty()) onToggleSelect(entry.id) else onOpen(entry.url)
                                    },
                                    onLongClick = { onToggleSelect(entry.id) }
                                )
                        ) {
                            Row(
                                modifier = Modifier.padding(Spacing.md),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = UrlUtils.extractHost(entry.url).ifBlank { entry.url },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = { onDeleteSingle(entry) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Remove entry", tint = colors.textSecondary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showClearDialog) {
        val now = System.currentTimeMillis()
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Clear history") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    TextButton(onClick = {
                        onClearRange(now - 3_600_000L, now)
                        showClearDialog = false
                    }) { Text("Last hour") }
                    TextButton(onClick = {
                        onClearRange(now - 86_400_000L, now)
                        showClearDialog = false
                    }) { Text("Last 24 hours") }
                    TextButton(onClick = {
                        onClearRange(now - 7 * 86_400_000L, now)
                        showClearDialog = false
                    }) { Text("Last 7 days") }
                    TextButton(onClick = {
                        onClearAll()
                        showClearDialog = false
                    }) { Text("All history", color = colors.drmRed) }
                }
            },
            confirmButton = {
                TextButton(onClick = { showClearDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DownloadsTabContent(
    downloads: List<DownloadItemEntity>,
    selectedIds: Set<Long>,
    onToggleSelect: (Long) -> Unit,
    onPause: (DownloadItemEntity) -> Unit,
    onResume: (DownloadItemEntity) -> Unit,
    onCancel: (DownloadItemEntity) -> Unit,
    onDelete: (DownloadItemEntity) -> Unit,
    onPlay: (DownloadItemEntity) -> Unit,
    onCast: (DownloadItemEntity) -> Unit
) {
    val colors = TVCasterThemeTokens.colors
    val context = LocalContext.current

    if (downloads.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EmptyState(
                icon = Icons.Rounded.Download,
                title = "No downloads yet",
                subtitle = "Download MP4 or HLS videos from the source menu to save them to Movies/TV Caster."
            )
        }
        return
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        items(downloads, key = { it.id }) { item ->
            val isSelected = item.id in selectedIds
            Surface(
                color = colors.surface,
                shape = SheetCardShape,
                border = if (isSelected) BorderStroke(1.dp, colors.glowAmber) else null,
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = {
                            if (selectedIds.isNotEmpty()) {
                                onToggleSelect(item.id)
                            } else if (item.status == DownloadStatus.COMPLETED.name) {
                                onPlay(item)
                            }
                        },
                        onLongClick = { onToggleSelect(item.id) }
                    )
            ) {
                Column(modifier = Modifier.padding(Spacing.md)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val stats = buildString {
                                append(item.status.lowercase().replaceFirstChar { it.uppercase() })
                                if (item.bytesDownloaded > 0L) {
                                    append(" · ${formatBytes(item.bytesDownloaded)}")
                                    if (item.totalBytes > item.bytesDownloaded) {
                                        append(" / ${formatBytes(item.totalBytes)}")
                                    }
                                }
                                if (item.speedBytesPerSec > 0L) {
                                    append(" · ${formatBytes(item.speedBytesPerSec)}/s")
                                }
                            }
                            Text(
                                text = item.errorMessage?.let { "$stats ($it)" } ?: stats,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (item.status == DownloadStatus.FAILED.name) colors.drmRed else colors.textSecondary
                            )
                        }

                        when (item.status) {
                            DownloadStatus.DOWNLOADING.name, DownloadStatus.QUEUED.name -> {
                                IconButton(onClick = { onPause(item) }) {
                                    Icon(Icons.Rounded.Pause, contentDescription = "Pause download")
                                }
                                IconButton(onClick = { onCancel(item) }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Cancel download")
                                }
                            }
                            DownloadStatus.PAUSED.name, DownloadStatus.FAILED.name -> {
                                IconButton(onClick = { onResume(item) }) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Resume download", tint = colors.glowAmber)
                                }
                                IconButton(onClick = { onDelete(item) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Delete download")
                                }
                            }
                            DownloadStatus.COMPLETED.name -> {
                                IconButton(onClick = { onPlay(item) }) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Play in phone player", tint = colors.glowAmber)
                                }
                                IconButton(onClick = { onCast(item) }) {
                                    Icon(Icons.Rounded.Cast, contentDescription = "Cast download", tint = colors.castCyan)
                                }
                                IconButton(onClick = {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = item.mimeType
                                        if (item.filePath.startsWith("content://")) {
                                            putExtra(Intent.EXTRA_STREAM, Uri.parse(item.filePath))
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        } else {
                                            putExtra(Intent.EXTRA_TEXT, item.url)
                                        }
                                    }
                                    runCatching {
                                        context.startActivity(Intent.createChooser(shareIntent, "Share video"))
                                    }
                                }) {
                                    Icon(Icons.Rounded.Share, contentDescription = "Share download")
                                }
                                IconButton(onClick = { onDelete(item) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Delete download")
                                }
                            }
                            else -> {
                                IconButton(onClick = { onDelete(item) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Delete download")
                                }
                            }
                        }
                    }

                    if (item.status == DownloadStatus.DOWNLOADING.name || item.status == DownloadStatus.QUEUED.name) {
                        Spacer(modifier = Modifier.height(Spacing.xs))
                        LinearProgressIndicator(
                            progress = { item.progress / 100f },
                            color = colors.glowAmber,
                            trackColor = colors.surfaceHigh,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlaylistsTabContent(
    playlists: List<PlaylistEntity>,
    repo: com.tvcaster.app.data.LibraryRepository,
    selectedIds: Set<Long>,
    onToggleSelect: (Long) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onDeletePlaylist: (PlaylistEntity) -> Unit,
    onPlayItem: (PlaylistItemEntity) -> Unit,
    onCastAll: (List<PlaylistItemEntity>) -> Unit,
    onReopenPage: (String) -> Unit,
    onMoveItem: (Long, Int, Int) -> Unit,
    onDeleteItem: (PlaylistItemEntity) -> Unit
) {
    val colors = TVCasterThemeTokens.colors
    var selectedPlaylistId by remember(playlists) {
        mutableStateOf(playlists.firstOrNull()?.id ?: 0L)
    }
    var showNewPlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }

    val items by repo.observePlaylistItems(selectedPlaylistId)
        .collectAsStateWithLifecycle(emptyList())

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(Spacing.md)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LazyColumn(modifier = Modifier.weight(1f).height(44.dp)) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        playlists.forEach { pl ->
                            FilterChip(
                                selected = pl.id == selectedPlaylistId,
                                onClick = { selectedPlaylistId = pl.id },
                                label = { Text(pl.name) }
                            )
                        }
                    }
                }
            }
            IconButton(onClick = { showNewPlaylistDialog = true }) {
                Icon(Icons.Rounded.Add, contentDescription = "Create playlist", tint = colors.glowAmber)
            }
        }

        if (items.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = Spacing.sm),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                Button(
                    onClick = { onCastAll(items) },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Cast, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(Spacing.xs))
                    Text("Cast all")
                }
                val currentPlaylist = playlists.firstOrNull { it.id == selectedPlaylistId }
                if (currentPlaylist != null && !currentPlaylist.isQueue) {
                    TextButton(onClick = { onDeletePlaylist(currentPlaylist) }) {
                        Text("Delete list", color = colors.drmRed)
                    }
                }
            }
        }

        if (items.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(
                    icon = Icons.Rounded.PlaylistPlay,
                    title = "Your queue is empty",
                    subtitle = "Add videos from the source menu to build your queue or playlists."
                )
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                itemsIndexed(items, key = { _, it -> it.id }) { index, item ->
                    val isSelected = item.id in selectedIds
                    Surface(
                        color = colors.surface,
                        shape = SheetCardShape,
                        border = if (isSelected) BorderStroke(1.dp, colors.glowAmber) else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(
                                onClick = {
                                    if (selectedIds.isNotEmpty()) onToggleSelect(item.id) else onPlayItem(item)
                                },
                                onLongClick = { onToggleSelect(item.id) }
                            )
                    ) {
                        Row(
                            modifier = Modifier.padding(Spacing.md),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${item.type} · ${UrlUtils.extractHost(item.pageUrl).ifBlank { UrlUtils.extractHost(item.sourceUrl) }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (index > 0) {
                                IconButton(onClick = { onMoveItem(selectedPlaylistId, index, index - 1) }) {
                                    Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up")
                                }
                            }
                            if (index < items.lastIndex) {
                                IconButton(onClick = { onMoveItem(selectedPlaylistId, index, index + 1) }) {
                                    Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down")
                                }
                            }
                            if (item.pageUrl.isNotBlank()) {
                                IconButton(onClick = { onReopenPage(item.pageUrl) }) {
                                    Icon(Icons.Rounded.OpenInBrowser, contentDescription = "Reopen page", tint = colors.glowAmber)
                                }
                            }
                            IconButton(onClick = { onDeleteItem(item) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Remove item")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewPlaylistDialog) {
        AlertDialog(
            onDismissRequest = { showNewPlaylistDialog = false },
            title = { Text("New playlist") },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    singleLine = true,
                    placeholder = { Text("Favorites") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newPlaylistName.isNotBlank()) {
                        onCreatePlaylist(newPlaylistName)
                    }
                    newPlaylistName = ""
                    showNewPlaylistDialog = false
                }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewPlaylistDialog = false }) { Text("Cancel") }
            }
        )
    }
}

private fun formatDayGroup(timestampMs: Long): String {
    val target = Calendar.getInstance().apply { timeInMillis = timestampMs }
    val today = Calendar.getInstance()
    if (target.get(Calendar.YEAR) == today.get(Calendar.YEAR) &&
        target.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)
    ) {
        return "Today"
    }
    today.add(Calendar.DAY_OF_YEAR, -1)
    if (target.get(Calendar.YEAR) == today.get(Calendar.YEAR) &&
        target.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)
    ) {
        return "Yesterday"
    }
    return SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(Date(timestampMs))
}

private fun formatBytes(bytes: Long): String {
    return when {
        bytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> "${bytes / 1024L} KB"
        else -> "$bytes B"
    }
}
