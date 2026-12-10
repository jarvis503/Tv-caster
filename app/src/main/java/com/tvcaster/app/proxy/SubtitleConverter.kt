package com.tvcaster.app.proxy

object SubtitleConverter {
    private val srtTimestampCommaRegex = Regex("""(\d{1,2}:\d{2}:\d{2}),(\d{3})""")

    fun srtToVtt(srtContent: String): String {
        val cleaned = srtContent
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .trim()

        if (cleaned.isEmpty()) return "WEBVTT\n\n"
        if (cleaned.startsWith("WEBVTT", ignoreCase = true)) {
            return cleaned + "\n"
        }

        val convertedLines = cleaned.lineSequence().map { line ->
            if (line.contains("-->")) {
                srtTimestampCommaRegex.replace(line, "$1.$2")
            } else {
                line
            }
        }
        return "WEBVTT\n\n" + convertedLines.joinToString("\n") + "\n"
    }
}
