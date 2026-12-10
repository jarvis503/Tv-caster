package com.tvcaster.app.ui.screens.player

import android.content.Context
import android.net.Uri
import com.tvcaster.app.detect.SourceHeaders
import com.tvcaster.app.proxy.SubtitleConverter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.Locale

object SubtitleOffsetHelper {
    private val vttCueRegex = Regex(
        """(\d{1,2}:)?(\d{2}):(\d{2})\.(\d{3})\s*-->\s*(\d{1,2}:)?(\d{2}):(\d{2})\.(\d{3})"""
    )

    fun shiftVttTimestamps(vttContent: String, offsetMs: Long): String {
        if (offsetMs == 0L) return vttContent
        val lines = vttContent.lines()
        return lines.joinToString("\n") { line ->
            if (!line.contains("-->")) {
                line
            } else {
                vttCueRegex.replace(line) { match ->
                    val startMs = parseTimestampMs(
                        match.groupValues[1],
                        match.groupValues[2],
                        match.groupValues[3],
                        match.groupValues[4]
                    ) + offsetMs
                    val endMs = parseTimestampMs(
                        match.groupValues[5],
                        match.groupValues[6],
                        match.groupValues[7],
                        match.groupValues[8]
                    ) + offsetMs
                    val safeStart = startMs.coerceAtLeast(0L)
                    val safeEnd = endMs.coerceAtLeast(safeStart)
                    "${formatVttMs(safeStart)} --> ${formatVttMs(safeEnd)}"
                }
            }
        }
    }

    suspend fun prepareSubtitleUriWithOffset(
        context: Context,
        subtitleUrl: String,
        headers: SourceHeaders,
        offsetMs: Long,
        okHttpClient: OkHttpClient
    ): Uri? = withContext(Dispatchers.IO) {
        if (offsetMs == 0L) {
            return@withContext Uri.parse(subtitleUrl)
        }
        val rawText = runCatching {
            if (subtitleUrl.startsWith("content://", ignoreCase = true) ||
                subtitleUrl.startsWith("file://", ignoreCase = true)
            ) {
                context.contentResolver.openInputStream(Uri.parse(subtitleUrl))
                    ?.bufferedReader()?.use { it.readText() }
            } else {
                val req = Request.Builder().url(subtitleUrl).apply {
                    if (headers.userAgent.isNotBlank()) header("User-Agent", headers.userAgent)
                    if (headers.referer.isNotBlank()) header("Referer", headers.referer)
                    if (headers.origin.isNotBlank()) header("Origin", headers.origin)
                    if (headers.cookie.isNotBlank()) header("Cookie", headers.cookie)
                }.get().build()
                okHttpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) resp.body.string() else null
                }
            }
        }.getOrNull() ?: return@withContext Uri.parse(subtitleUrl)

        val vtt = SubtitleConverter.srtToVtt(rawText)
        val shifted = shiftVttTimestamps(vtt, offsetMs)
        val outFile = File(context.cacheDir, "sub_shifted_${subtitleUrl.hashCode()}_$offsetMs.vtt")
        outFile.writeText(shifted)
        Uri.fromFile(outFile)
    }

    private fun parseTimestampMs(hoursPart: String, min: String, sec: String, ms: String): Long {
        val h = hoursPart.trimEnd(':').toLongOrNull() ?: 0L
        val m = min.toLongOrNull() ?: 0L
        val s = sec.toLongOrNull() ?: 0L
        val millis = ms.toLongOrNull() ?: 0L
        return ((h * 3600L + m * 60L + s) * 1000L) + millis
    }

    private fun formatVttMs(totalMs: Long): String {
        val h = totalMs / 3_600_000L
        val m = (totalMs % 3_600_000L) / 60_000L
        val s = (totalMs % 60_000L) / 1000L
        val ms = totalMs % 1000L
        return String.format(Locale.US, "%02d:%02d:%02d.%03d", h, m, s, ms)
    }
}
