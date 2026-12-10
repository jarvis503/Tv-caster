package com.tvcaster.app.proxy

sealed interface ParsedRange {
    data object None : ParsedRange
    data object Invalid : ParsedRange
    data class Satisfiable(val start: Long, val end: Long) : ParsedRange {
        val length: Long get() = (end - start) + 1L
    }
}

object RangeParser {
    fun parse(rangeHeader: String?, totalLength: Long): ParsedRange {
        if (rangeHeader.isNullOrBlank()) return ParsedRange.None
        if (totalLength <= 0L) return ParsedRange.Invalid

        val trimmed = rangeHeader.trim()
        if (!trimmed.startsWith("bytes=", ignoreCase = true)) return ParsedRange.Invalid

        val spec = trimmed.substringAfter('=').trim()
        // Multi-part byte ranges are rejected cleanly in favor of single range requests.
        if (spec.isEmpty() || spec.contains(',')) return ParsedRange.Invalid

        val dashIdx = spec.indexOf('-')
        if (dashIdx < 0) return ParsedRange.Invalid

        val startPart = spec.substring(0, dashIdx).trim()
        val endPart = spec.substring(dashIdx + 1).trim()

        return if (startPart.isEmpty()) {
            // Suffix byte range: bytes=-500
            val suffixLen = endPart.toLongOrNull() ?: return ParsedRange.Invalid
            if (suffixLen <= 0L) return ParsedRange.Invalid
            val start = (totalLength - suffixLen).coerceAtLeast(0L)
            val end = totalLength - 1L
            ParsedRange.Satisfiable(start, end)
        } else {
            val start = startPart.toLongOrNull() ?: return ParsedRange.Invalid
            if (start < 0L || start >= totalLength) return ParsedRange.Invalid
            val end = if (endPart.isEmpty()) {
                totalLength - 1L
            } else {
                val parsedEnd = endPart.toLongOrNull() ?: return ParsedRange.Invalid
                if (parsedEnd < start) return ParsedRange.Invalid
                parsedEnd.coerceAtMost(totalLength - 1L)
            }
            ParsedRange.Satisfiable(start, end)
        }
    }

    fun buildContentRange(start: Long, end: Long, totalLength: Long?): String {
        val total = totalLength?.takeIf { it > 0L }?.toString() ?: "*"
        return "bytes $start-$end/$total"
    }

    fun buildUnsatisfiableContentRange(totalLength: Long): String {
        return "bytes */${totalLength.coerceAtLeast(0L)}"
    }
}
