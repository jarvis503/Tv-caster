package com.tvcaster.app.data

import com.tvcaster.app.detect.Source
import com.tvcaster.app.detect.SourceHeaders
import com.tvcaster.app.detect.SourceType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class LibraryRepository(
    private val database: AppDatabase
) {
    private val bookmarkDao = database.bookmarkDao()
    private val historyDao = database.historyDao()
    private val playlistDao = database.playlistDao()
    private val downloadDao = database.downloadDao()
    private val json = Json { ignoreUnknownKeys = true }

    val bookmarks: Flow<List<BookmarkEntity>> = bookmarkDao.observeAll()
    val history: Flow<List<HistoryEntryEntity>> = historyDao.observeAll()
    val mostVisited: Flow<List<HistoryEntryEntity>> = historyDao.observeMostVisited(8)
    val recentVideos: Flow<List<HistoryEntryEntity>> = historyDao.observeRecentVideos(10)
    val playlists: Flow<List<PlaylistEntity>> = playlistDao.observePlaylists()
    val downloads: Flow<List<DownloadItemEntity>> = downloadDao.observeAll()

    fun observeQueueItems(): Flow<List<PlaylistItemEntity>> = flow {
        val queueId = ensureQueuePlaylist().id
        emitAll(playlistDao.observeItems(queueId))
    }

    fun observePlaylistItems(playlistId: Long): Flow<List<PlaylistItemEntity>> =
        playlistDao.observeItems(playlistId)

    fun searchHistory(query: String): Flow<List<HistoryEntryEntity>> =
        if (query.isBlank()) history else historyDao.search(query.trim())

    fun observeIsBookmarked(url: String): Flow<Boolean> =
        bookmarkDao.observeIsBookmarked(url)

    suspend fun toggleBookmark(title: String, url: String, favicon: String? = null): Boolean {
        if (url.isBlank()) return false
        val existing = bookmarkDao.findByUrl(url)
        return if (existing != null) {
            bookmarkDao.deleteById(existing.id)
            false
        } else {
            val order = bookmarkDao.nextSortOrder()
            bookmarkDao.insert(
                BookmarkEntity(
                    title = title.ifBlank { url },
                    url = url,
                    favicon = favicon,
                    sortOrder = order
                )
            )
            true
        }
    }

    suspend fun updateBookmarkTitle(bookmark: BookmarkEntity, newTitle: String) {
        val clean = newTitle.trim()
        if (clean.isEmpty()) return
        bookmarkDao.update(bookmark.copy(title = clean))
    }

    suspend fun deleteBookmarks(ids: List<Long>) {
        if (ids.isNotEmpty()) bookmarkDao.deleteByIds(ids)
    }

    suspend fun reorderBookmarks(ordered: List<BookmarkEntity>) {
        ordered.forEachIndexed { index, item ->
            if (item.sortOrder != index) {
                bookmarkDao.update(item.copy(sortOrder = index))
            }
        }
    }

    suspend fun recordVisit(
        url: String,
        title: String,
        isVideo: Boolean = false,
        skipHistory: Boolean = false
    ) {
        if (skipHistory || url.isBlank() || url == "about:blank") return
        val existing = historyDao.findByUrl(url)
        val now = System.currentTimeMillis()
        if (existing != null) {
            historyDao.update(
                existing.copy(
                    title = title.takeIf { it.isNotBlank() } ?: existing.title,
                    visitedAt = now,
                    visitCount = existing.visitCount + 1,
                    isVideo = existing.isVideo || isVideo
                )
            )
        } else {
            historyDao.insert(
                HistoryEntryEntity(
                    title = title.ifBlank { url },
                    url = url,
                    visitedAt = now,
                    visitCount = 1,
                    isVideo = isVideo
                )
            )
        }
    }

    suspend fun deleteHistoryItems(ids: List<Long>) {
        if (ids.isNotEmpty()) historyDao.deleteByIds(ids)
    }

    suspend fun clearHistoryRange(fromMs: Long, toMs: Long) {
        historyDao.deleteInRange(fromMs, toMs)
    }

    suspend fun clearAllHistory() {
        historyDao.clearAll()
    }

    suspend fun ensureQueuePlaylist(): PlaylistEntity {
        val existing = playlistDao.getQueuePlaylist()
        if (existing != null) return existing
        val id = playlistDao.insertPlaylist(PlaylistEntity(name = "Queue", isQueue = true))
        return PlaylistEntity(id = id, name = "Queue", isQueue = true)
    }

    suspend fun createPlaylist(name: String): Long {
        val clean = name.trim().ifBlank { "Playlist" }
        return playlistDao.insertPlaylist(PlaylistEntity(name = clean, isQueue = false))
    }

    suspend fun deletePlaylist(playlistId: Long) {
        playlistDao.deletePlaylist(playlistId)
    }

    suspend fun addToQueue(source: Source): Long {
        val queue = ensureQueuePlaylist()
        return addToPlaylist(queue.id, source)
    }

    suspend fun addToPlaylist(playlistId: Long, source: Source): Long {
        val pos = playlistDao.nextPosition(playlistId)
        return playlistDao.insertItem(
            PlaylistItemEntity(
                playlistId = playlistId,
                position = pos,
                title = source.title.ifBlank { source.host.ifBlank { "Video" } },
                pageUrl = source.pageUrl,
                sourceUrl = source.url,
                type = source.type.name,
                headersJson = json.encodeToString(source.headers)
            )
        )
    }

    suspend fun getQueueItemsOnce(): List<PlaylistItemEntity> {
        val queue = ensureQueuePlaylist()
        return playlistDao.getItemsOnce(queue.id)
    }

    suspend fun getPlaylistItemsOnce(playlistId: Long): List<PlaylistItemEntity> {
        return playlistDao.getItemsOnce(playlistId)
    }

    suspend fun movePlaylistItem(playlistId: Long, fromIndex: Int, toIndex: Int) {
        val items = playlistDao.getItemsOnce(playlistId).toMutableList()
        if (fromIndex !in items.indices || toIndex !in items.indices || fromIndex == toIndex) return
        val moved = items.removeAt(fromIndex)
        items.add(toIndex, moved)
        val reindexed = items.mapIndexed { idx, item -> item.copy(position = idx) }
        playlistDao.updateItems(reindexed)
    }

    suspend fun removePlaylistItems(ids: List<Long>) {
        if (ids.isNotEmpty()) playlistDao.deleteItemsByIds(ids)
    }

    suspend fun clearQueue() {
        val queue = ensureQueuePlaylist()
        playlistDao.clearPlaylist(queue.id)
    }

    fun toSource(item: PlaylistItemEntity): Source {
        val parsedHeaders = runCatching {
            json.decodeFromString<SourceHeaders>(item.headersJson)
        }.getOrDefault(SourceHeaders())
        val parsedType = SourceType.entries.firstOrNull { it.name == item.type } ?: SourceType.MP4
        return Source(
            id = "pl_${item.id}",
            url = item.sourceUrl,
            type = parsedType,
            quality = if (parsedType == SourceType.HLS) "Adaptive" else parsedType.name,
            title = item.title,
            pageUrl = item.pageUrl,
            headers = parsedHeaders
        )
    }

    suspend fun insertDownload(item: DownloadItemEntity): Long = downloadDao.insert(item)

    suspend fun updateDownload(item: DownloadItemEntity) = downloadDao.update(item)

    suspend fun findDownload(id: Long): DownloadItemEntity? = downloadDao.findById(id)

    suspend fun deleteDownloads(ids: List<Long>) {
        if (ids.isNotEmpty()) downloadDao.deleteByIds(ids)
    }

    fun encodeHeaders(headers: SourceHeaders): String = json.encodeToString(headers)

    fun decodeHeaders(raw: String): SourceHeaders {
        return runCatching { json.decodeFromString<SourceHeaders>(raw) }.getOrDefault(SourceHeaders())
    }
}
