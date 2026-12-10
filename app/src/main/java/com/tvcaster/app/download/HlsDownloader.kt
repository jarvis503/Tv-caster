package com.tvcaster.app.download

import com.tvcaster.app.detect.DrmDetector
import com.tvcaster.app.detect.HlsParser
import com.tvcaster.app.detect.SourceHeaders
import com.tvcaster.app.util.UrlUtils
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

data class HlsDownloadProgress(
    val completedSegments: Int,
    val totalSegments: Int,
    val bytesWritten: Long
)

class HlsDownloader(
    private val okHttpClient: OkHttpClient
) {
    private data class SegmentKey(
        val method: String = "NONE",
        val keyBytes: ByteArray? = null,
        val explicitIv: ByteArray? = null
    )

    fun downloadAndJoin(
        playlistUrl: String,
        headers: SourceHeaders,
        outputFile: File,
        isCanceledOrPaused: () -> Boolean,
        onProgress: (HlsDownloadProgress) -> Unit = {}
    ): Long {
        val initialText = fetchString(playlistUrl, headers)
        if (DrmDetector.isHlsPlaylistDrm(initialText)) {
            throw IllegalStateException("DRM-protected HLS cannot be downloaded")
        }

        val initialParsed = HlsParser.parse(playlistUrl, initialText)
        val mediaPlaylistUrl: String
        val mediaPlaylistText: String
        if (initialParsed.isMasterPlaylist) {
            val chosenVariant = initialParsed.variants.firstOrNull { !it.isAdaptiveMaster }
                ?: throw IllegalStateException("No downloadable variant found in HLS playlist")
            mediaPlaylistUrl = chosenVariant.url
            mediaPlaylistText = fetchString(mediaPlaylistUrl, headers)
        } else {
            mediaPlaylistUrl = playlistUrl
            mediaPlaylistText = initialText
        }

        if (DrmDetector.isHlsPlaylistDrm(mediaPlaylistText)) {
            throw IllegalStateException("DRM-protected HLS cannot be downloaded")
        }

        var mediaSequence = 0L
        var activeKey = SegmentKey()
        val segments = mutableListOf<Triple<String, Long, SegmentKey>>()

        mediaPlaylistText.lineSequence().map { it.trim() }.forEach { line ->
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:", ignoreCase = true) -> {
                    mediaSequence = line.substringAfter(':').trim().toLongOrNull() ?: 0L
                }
                line.startsWith("#EXT-X-KEY:", ignoreCase = true) -> {
                    activeKey = parseKey(line, mediaPlaylistUrl, headers)
                }
                line.isNotEmpty() && !line.startsWith("#") -> {
                    val segUrl = UrlUtils.resolveUrl(mediaPlaylistUrl, line)
                    segments.add(Triple(segUrl, mediaSequence, activeKey))
                    mediaSequence++
                }
            }
        }

        if (segments.isEmpty()) {
            throw IllegalStateException("HLS playlist contains no segments")
        }

        outputFile.parentFile?.mkdirs()
        var totalBytes = 0L
        outputFile.outputStream().buffered().use { out ->
            totalBytes = writeSegmentsToStream(
                segments = segments,
                headers = headers,
                output = out,
                isCanceledOrPaused = isCanceledOrPaused,
                onProgress = onProgress
            )
        }
        return totalBytes
    }

    private fun writeSegmentsToStream(
        segments: List<Triple<String, Long, SegmentKey>>,
        headers: SourceHeaders,
        output: OutputStream,
        isCanceledOrPaused: () -> Boolean,
        onProgress: (HlsDownloadProgress) -> Unit
    ): Long {
        var totalBytes = 0L
        for ((index, entry) in segments.withIndex()) {
            if (isCanceledOrPaused()) {
                throw InterruptedException("Download paused or canceled")
            }
            val (segUrl, seq, keyState) = entry
            val rawBytes = fetchBytes(segUrl, headers)
            val data = if (keyState.method.equals("AES-128", ignoreCase = true) && keyState.keyBytes != null) {
                decryptAes128(rawBytes, keyState.keyBytes, keyState.explicitIv ?: sequenceToIv(seq))
            } else {
                rawBytes
            }
            output.write(data)
            totalBytes += data.size
            onProgress(HlsDownloadProgress(index + 1, segments.size, totalBytes))
        }
        output.flush()
        return totalBytes
    }

    private fun parseKey(line: String, baseUrl: String, headers: SourceHeaders): SegmentKey {
        val method = Regex("""METHOD=([A-Z0-9-]+)""", RegexOption.IGNORE_CASE)
            .find(line)?.groupValues?.getOrNull(1) ?: "NONE"
        if (!method.equals("AES-128", ignoreCase = true)) {
            return SegmentKey(method = method)
        }
        val uriRaw = Regex("""URI="([^"]+)"""", RegexOption.IGNORE_CASE)
            .find(line)?.groupValues?.getOrNull(1)
            ?: throw IllegalStateException("Missing AES-128 key URI")
        val keyUrl = UrlUtils.resolveUrl(baseUrl, uriRaw)
        val keyBytes = fetchBytes(keyUrl, headers)
        val ivHex = Regex("""IV=0x([0-9a-fA-F]+)""", RegexOption.IGNORE_CASE)
            .find(line)?.groupValues?.getOrNull(1)
        return SegmentKey(
            method = "AES-128",
            keyBytes = keyBytes,
            explicitIv = ivHex?.let(::hexTo16Bytes)
        )
    }

    private fun decryptAes128(cipherBytes: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(cipherBytes)
    }

    private fun sequenceToIv(seq: Long): ByteArray {
        return ByteBuffer.allocate(16).apply {
            putLong(0L)
            putLong(seq)
        }.array()
    }

    private fun hexTo16Bytes(hex: String): ByteArray {
        val padded = hex.padStart(32, '0').takeLast(32)
        return ByteArray(16) { i ->
            padded.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    private fun fetchString(url: String, headers: SourceHeaders): String {
        val req = buildRequest(url, headers).get().build()
        okHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code} fetching playlist")
            return resp.body.string()
        }
    }

    private fun fetchBytes(url: String, headers: SourceHeaders): ByteArray {
        val req = buildRequest(url, headers).get().build()
        okHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code} fetching segment")
            return resp.body.bytes()
        }
    }

    private fun buildRequest(url: String, headers: SourceHeaders): Request.Builder {
        return Request.Builder().url(url).apply {
            if (headers.userAgent.isNotBlank()) header("User-Agent", headers.userAgent)
            if (headers.referer.isNotBlank()) header("Referer", headers.referer)
            if (headers.origin.isNotBlank()) header("Origin", headers.origin)
            if (headers.cookie.isNotBlank()) header("Cookie", headers.cookie)
        }
    }
}
