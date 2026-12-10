package com.tvcaster.app.download

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.tvcaster.app.data.DownloadItemEntity
import com.tvcaster.app.data.DownloadStatus
import com.tvcaster.app.data.LibraryRepository
import com.tvcaster.app.detect.Source
import com.tvcaster.app.detect.SourceHeaders
import com.tvcaster.app.detect.SourceType
import com.tvcaster.app.util.Logger
import com.tvcaster.app.util.UrlUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Coordinates queued downloads (max 2 concurrent), Range-resumable progressive files,
 * HLS segment joining, and saving outputs into Movies/TV Caster via MediaStore.
 */
class DownloadManagerWrapper(
    private val context: Context,
    private val repository: LibraryRepository,
    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val concurrencySemaphore = Semaphore(2)
    private val activeJobs = ConcurrentHashMap<Long, Job>()
    private val pausedOrCanceledFlags = ConcurrentHashMap<Long, Boolean>()
    private val hlsDownloader = HlsDownloader(okHttpClient)

    val downloads: Flow<List<DownloadItemEntity>> = repository.downloads

    private val partialDir: File
        get() = File(context.filesDir, "downloads_partial").apply { mkdirs() }

    suspend fun enqueueSource(source: Source): Result<Long> {
        if (source.isDrm) {
            return Result.failure(IllegalStateException("DRM-protected streams cannot be downloaded"))
        }
        val safeTitle = sanitizeFileName(source.title.ifBlank { UrlUtils.extractFileName(source.url) ?: "video" })
        val mime = when (source.type) {
            SourceType.MP4 -> "video/mp4"
            SourceType.WEBM -> "video/webm"
            SourceType.HLS -> "video/mp2t"
            SourceType.DASH -> return Result.failure(
                IllegalStateException("DASH stream download is not supported; use HLS or MP4")
            )
        }
        val entity = DownloadItemEntity(
            title = safeTitle,
            url = source.url,
            status = DownloadStatus.QUEUED.name,
            mimeType = mime,
            sourceType = source.type.name,
            headersJson = repository.encodeHeaders(source.headers)
        )
        val id = repository.insertDownload(entity)
        startOrResume(id)
        return Result.success(id)
    }

    suspend fun enqueueDirectUrl(
        url: String,
        title: String,
        mimeType: String,
        headers: SourceHeaders
    ): Long {
        val safeTitle = sanitizeFileName(title.ifBlank { UrlUtils.extractFileName(url) ?: "download" })
        val isHls = url.contains(".m3u8", ignoreCase = true) || mimeType.contains("mpegurl", ignoreCase = true)
        val entity = DownloadItemEntity(
            title = safeTitle,
            url = url,
            status = DownloadStatus.QUEUED.name,
            mimeType = if (isHls) "video/mp2t" else mimeType.ifBlank { "video/mp4" },
            sourceType = if (isHls) SourceType.HLS.name else SourceType.MP4.name,
            headersJson = repository.encodeHeaders(headers)
        )
        val id = repository.insertDownload(entity)
        startOrResume(id)
        return id
    }

    fun startOrResume(downloadId: Long) {
        if (activeJobs[downloadId]?.isActive == true) return
        pausedOrCanceledFlags[downloadId] = false
        DownloadService.start(context)

        val job = scope.launch {
            val initial = repository.findDownload(downloadId) ?: return@launch
            repository.updateDownload(initial.copy(status = DownloadStatus.QUEUED.name, errorMessage = null))

            concurrencySemaphore.withPermit {
                val current = repository.findDownload(downloadId) ?: return@withPermit
                if (pausedOrCanceledFlags[downloadId] == true) return@withPermit

                try {
                    runDownload(current)
                } catch (_: InterruptedException) {
                    // Handled by pause/cancel methods.
                } catch (_: CancellationException) {
                    // Handled by pause/cancel methods.
                } catch (err: Exception) {
                    Logger.w("Downloader", "Download $downloadId failed: ${err.message}", err)
                    val latest = repository.findDownload(downloadId) ?: return@withPermit
                    if (latest.status != DownloadStatus.PAUSED.name &&
                        latest.status != DownloadStatus.CANCELED.name
                    ) {
                        repository.updateDownload(
                            latest.copy(
                                status = DownloadStatus.FAILED.name,
                                speedBytesPerSec = 0L,
                                errorMessage = err.message ?: "Download failed"
                            )
                        )
                    }
                }
            }
            activeJobs.remove(downloadId)
        }
        activeJobs[downloadId] = job
    }

    fun pause(downloadId: Long) {
        pausedOrCanceledFlags[downloadId] = true
        activeJobs.remove(downloadId)?.cancel()
        scope.launch {
            val item = repository.findDownload(downloadId) ?: return@launch
            if (item.status == DownloadStatus.DOWNLOADING.name || item.status == DownloadStatus.QUEUED.name) {
                repository.updateDownload(
                    item.copy(status = DownloadStatus.PAUSED.name, speedBytesPerSec = 0L)
                )
            }
        }
    }

    fun cancel(downloadId: Long) {
        pausedOrCanceledFlags[downloadId] = true
        activeJobs.remove(downloadId)?.cancel()
        partialFileFor(downloadId).delete()
        scope.launch {
            val item = repository.findDownload(downloadId) ?: return@launch
            repository.updateDownload(
                item.copy(status = DownloadStatus.CANCELED.name, speedBytesPerSec = 0L)
            )
        }
    }

    suspend fun deleteDownloads(items: List<DownloadItemEntity>) {
        items.forEach { item ->
            pausedOrCanceledFlags[item.id] = true
            activeJobs.remove(item.id)?.cancel()
            partialFileFor(item.id).delete()
            if (item.filePath.startsWith("content://")) {
                runCatching { context.contentResolver.delete(Uri.parse(item.filePath), null, null) }
            } else if (item.filePath.isNotBlank()) {
                runCatching { File(item.filePath).delete() }
            }
        }
        repository.deleteDownloads(items.map { it.id })
    }

    private suspend fun runDownload(item: DownloadItemEntity) {
        val headers = repository.decodeHeaders(item.headersJson)
        val tempFile = partialFileFor(item.id)
        val isHls = item.sourceType == SourceType.HLS.name

        repository.updateDownload(item.copy(status = DownloadStatus.DOWNLOADING.name, errorMessage = null))

        if (isHls) {
            val totalWritten = hlsDownloader.downloadAndJoin(
                playlistUrl = item.url,
                headers = headers,
                outputFile = tempFile,
                isCanceledOrPaused = { pausedOrCanceledFlags[item.id] == true },
                onProgress = { prog ->
                    val pct = ((prog.completedSegments * 100) / prog.totalSegments.coerceAtLeast(1))
                        .coerceIn(0, 99)
                    scope.launch {
                        val latest = repository.findDownload(item.id) ?: return@launch
                        repository.updateDownload(
                            latest.copy(
                                status = DownloadStatus.DOWNLOADING.name,
                                progress = pct,
                                bytesDownloaded = prog.bytesWritten
                            )
                        )
                    }
                }
            )
            val savedPath = commitToMoviesGallery(tempFile, item.title + ".ts", "video/mp2t")
            tempFile.delete()
            val done = repository.findDownload(item.id) ?: item
            repository.updateDownload(
                done.copy(
                    status = DownloadStatus.COMPLETED.name,
                    progress = 100,
                    bytesDownloaded = totalWritten,
                    totalBytes = totalWritten,
                    speedBytesPerSec = 0L,
                    filePath = savedPath
                )
            )
            return
        }

        val existingBytes = if (tempFile.exists()) tempFile.length() else 0L
        val reqBuilder = Request.Builder().url(item.url).apply {
            if (headers.userAgent.isNotBlank()) header("User-Agent", headers.userAgent)
            if (headers.referer.isNotBlank()) header("Referer", headers.referer)
            if (headers.origin.isNotBlank()) header("Origin", headers.origin)
            if (headers.cookie.isNotBlank()) header("Cookie", headers.cookie)
            if (existingBytes > 0L) header("Range", "bytes=$existingBytes-")
        }

        okHttpClient.newCall(reqBuilder.get().build()).execute().use { resp ->
            val appendMode = resp.code == 206 && existingBytes > 0L
            if (!resp.isSuccessful && resp.code != 206) {
                throw IOException("HTTP ${resp.code}")
            }

            val startOffset = if (appendMode) existingBytes else 0L
            val contentLen = resp.header("Content-Length")?.toLongOrNull() ?: -1L
            val totalExpected = if (contentLen > 0L) startOffset + contentLen else -1L
            var downloaded = startOffset
            var lastTickMs = System.currentTimeMillis()
            var bytesSinceTick = 0L

            FileOutputStream(tempFile, appendMode).use { out ->
                val buffer = ByteArray(64 * 1024)
                resp.body.byteStream().use { input ->
                    while (true) {
                        if (pausedOrCanceledFlags[item.id] == true) {
                            throw InterruptedException("Paused or canceled")
                        }
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read > 0) {
                            out.write(buffer, 0, read)
                            downloaded += read
                            bytesSinceTick += read
                            val now = System.currentTimeMillis()
                            val elapsed = now - lastTickMs
                            if (elapsed >= 700L) {
                                val speed = (bytesSinceTick * 1000L) / elapsed.coerceAtLeast(1L)
                                val pct = if (totalExpected > 0L) {
                                    ((downloaded * 100L) / totalExpected).toInt().coerceIn(0, 99)
                                } else {
                                    0
                                }
                                lastTickMs = now
                                bytesSinceTick = 0L
                                val latest = repository.findDownload(item.id)
                                if (latest != null) {
                                    repository.updateDownload(
                                        latest.copy(
                                            status = DownloadStatus.DOWNLOADING.name,
                                            progress = pct,
                                            bytesDownloaded = downloaded,
                                            totalBytes = totalExpected.coerceAtLeast(downloaded),
                                            speedBytesPerSec = speed
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
                out.flush()
            }

            val ext = if (item.mimeType.contains("webm", ignoreCase = true)) ".webm" else ".mp4"
            val displayName = if (item.title.endsWith(ext, ignoreCase = true)) item.title else item.title + ext
            val savedPath = commitToMoviesGallery(tempFile, displayName, item.mimeType)
            tempFile.delete()

            val done = repository.findDownload(item.id) ?: item
            repository.updateDownload(
                done.copy(
                    status = DownloadStatus.COMPLETED.name,
                    progress = 100,
                    bytesDownloaded = downloaded,
                    totalBytes = downloaded,
                    speedBytesPerSec = 0L,
                    filePath = savedPath
                )
            )
        }
    }

    private fun commitToMoviesGallery(sourceFile: File, fileName: String, mimeType: String): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, mimeType)
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/TV Caster")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Could not create MediaStore entry")

            try {
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { input -> input.copyTo(out) }
                } ?: throw IOException("Could not open MediaStore stream")
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                return uri.toString()
            } catch (err: Exception) {
                resolver.delete(uri, null, null)
                throw err
            }
        } else {
            @Suppress("DEPRECATION")
            val moviesDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "TV Caster"
            ).apply { mkdirs() }
            val destFile = File(moviesDir, fileName)
            sourceFile.copyTo(destFile, overwrite = true)
            MediaScannerConnection.scanFile(context, arrayOf(destFile.absolutePath), arrayOf(mimeType), null)
            return destFile.absolutePath
        }
    }

    private fun partialFileFor(downloadId: Long): File = File(partialDir, "$downloadId.part")

    private fun sanitizeFileName(raw: String): String {
        return raw.replace(Regex("""[\\/:*?"<>|]"""), "_").take(80).ifBlank { "video" }
    }
}
