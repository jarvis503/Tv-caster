package com.tvcaster.app.proxy

import com.tvcaster.app.detect.DrmDetector
import com.tvcaster.app.detect.HlsParser
import com.tvcaster.app.detect.SourceHeaders
import com.tvcaster.app.util.Logger
import com.tvcaster.app.util.UrlUtils
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.writeFully
import okhttp3.OkHttpClient
import okhttp3.Request
import java.nio.ByteBuffer
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Experimental progressive MPEG-TS stream builder for DLNA TVs that cannot play HLS natively.
 * Fetches media playlist segments sequentially, decrypting plain AES-128 segments if keyed.
 */
class TsHlsMuxer(private val okHttpClient: OkHttpClient) {

    private data class KeyState(
        val method: String = "NONE",
        val keyBytes: ByteArray? = null,
        val explicitIv: ByteArray? = null
    )

    suspend fun streamAsProgressiveTs(
        playlistUrl: String,
        headers: SourceHeaders,
        output: ByteWriteChannel
    ) {
        Logger.w("TsHlsMuxer", "EXPERIMENTAL: Starting HLS -> progressive MPEG-TS stream for $playlistUrl")

        val initialPlaylist = fetchText(playlistUrl, headers)
            ?: throw IllegalStateException("Could not fetch HLS playlist")

        val parsedInitial = HlsParser.parse(playlistUrl, initialPlaylist)
        if (parsedInitial.isDrm) {
            throw IllegalStateException("DRM-protected HLS cannot be muxed")
        }

        val mediaPlaylistUrl: String
        val mediaPlaylistText: String
        if (parsedInitial.isMasterPlaylist) {
            val bestVariant = parsedInitial.variants.firstOrNull { !it.isAdaptiveMaster }
                ?: throw IllegalStateException("No playable variant in HLS master playlist")
            mediaPlaylistUrl = bestVariant.url
            mediaPlaylistText = fetchText(mediaPlaylistUrl, headers)
                ?: throw IllegalStateException("Could not fetch HLS variant playlist")
        } else {
            mediaPlaylistUrl = playlistUrl
            mediaPlaylistText = initialPlaylist
        }

        if (DrmDetector.isHlsPlaylistDrm(mediaPlaylistText)) {
            throw IllegalStateException("DRM-protected HLS cannot be muxed")
        }

        var mediaSequence = 0L
        var keyState = KeyState()
        val segments = mutableListOf<Triple<String, Long, KeyState>>()

        var currentSeq = 0L
        mediaPlaylistText.lineSequence().map { it.trim() }.forEach { rawLine ->
            when {
                rawLine.startsWith("#EXT-X-MEDIA-SEQUENCE:", ignoreCase = true) -> {
                    mediaSequence = rawLine.substringAfter(':').trim().toLongOrNull() ?: 0L
                    currentSeq = mediaSequence
                }
                rawLine.startsWith("#EXT-X-KEY:", ignoreCase = true) -> {
                    keyState = parseKeyTag(rawLine, mediaPlaylistUrl, headers)
                }
                rawLine.isNotEmpty() && !rawLine.startsWith("#") -> {
                    val segUrl = UrlUtils.resolveUrl(mediaPlaylistUrl, rawLine)
                    segments.add(Triple(segUrl, currentSeq, keyState))
                    currentSeq++
                }
            }
        }

        for ((segUrl, seq, segKey) in segments) {
            val bytes = fetchBytes(segUrl, headers) ?: continue
            val payload = if (segKey.method.equals("AES-128", ignoreCase = true) && segKey.keyBytes != null) {
                decryptAes128(bytes, segKey.keyBytes, segKey.explicitIv ?: sequenceToIv(seq))
            } else {
                bytes
            }
            output.writeFully(payload, 0, payload.size)
            output.flush()
        }
    }

    private fun parseKeyTag(
        line: String,
        playlistUrl: String,
        headers: SourceHeaders
    ): KeyState {
        val method = Regex("""METHOD=([A-Z0-9-]+)""", RegexOption.IGNORE_CASE)
            .find(line)?.groupValues?.getOrNull(1) ?: "NONE"
        if (!method.equals("AES-128", ignoreCase = true)) {
            return KeyState(method = method)
        }
        val uriRaw = Regex("""URI="([^"]+)"""", RegexOption.IGNORE_CASE)
            .find(line)?.groupValues?.getOrNull(1) ?: return KeyState()
        val keyUrl = UrlUtils.resolveUrl(playlistUrl, uriRaw)
        val keyBytes = fetchBytes(keyUrl, headers) ?: return KeyState()
        val ivHex = Regex("""IV=0x([0-9a-fA-F]+)""", RegexOption.IGNORE_CASE)
            .find(line)?.groupValues?.getOrNull(1)
        val ivBytes = ivHex?.let(::hexTo16Bytes)
        return KeyState(method = "AES-128", keyBytes = keyBytes, explicitIv = ivBytes)
    }

    private fun decryptAes128(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(data)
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

    private fun fetchText(url: String, headers: SourceHeaders): String? {
        val req = buildRequest(url, headers).get().build()
        return okHttpClient.newCall(req).execute().use { resp ->
            if (resp.isSuccessful) resp.body.string() else null
        }
    }

    private fun fetchBytes(url: String, headers: SourceHeaders): ByteArray? {
        val req = buildRequest(url, headers).get().build()
        return okHttpClient.newCall(req).execute().use { resp ->
            if (resp.isSuccessful) resp.body.bytes() else null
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
