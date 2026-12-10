package com.tvcaster.app.detect

import java.util.Locale

object DrmDetector {
    private val drmKeyFormats = listOf(
        "edef8ba9-79d6-4ace-a3c8-27dcd51d21ed", // Widevine
        "widevine",
        "9a04f079-9840-4286-ab92-e65be0885f95", // PlayReady
        "playready",
        "com.apple.streamingkeydelivery",       // FairPlay
        "fairplay"
    )

    private val dashDrmIdentifiers = listOf(
        "edef8ba9-79d6-4ace-a3c8-27dcd51d21ed", // Widevine
        "widevine",
        "9a04f079-9840-4286-ab92-e65be0885f95", // PlayReady
        "playready"
    )

    /**
     * Marks HLS playlists as DRM only when an EXT-X-KEY or EXT-X-SESSION-KEY declares a
     * Widevine, PlayReady, or FairPlay KEYFORMAT. Plain AES-128 is NOT treated as DRM.
     */
    fun isHlsPlaylistDrm(playlistText: String): Boolean {
        if (playlistText.isBlank()) return false
        for (rawLine in playlistText.lineSequence()) {
            val line = rawLine.trim()
            if (!line.startsWith("#EXT-X-KEY:", ignoreCase = true) &&
                !line.startsWith("#EXT-X-SESSION-KEY:", ignoreCase = true)
            ) {
                continue
            }
            val lower = line.lowercase(Locale.ROOT)
            val keyFormat = extractAttribute(lower, "keyformat") ?: continue
            if (drmKeyFormats.any { keyFormat.contains(it) }) {
                return true
            }
        }
        return false
    }

    /**
     * Marks DASH manifests as DRM when a ContentProtection tag references Widevine or PlayReady.
     */
    fun isDashManifestDrm(mpdText: String): Boolean {
        if (mpdText.isBlank()) return false
        val lower = mpdText.lowercase(Locale.ROOT)
        val contentProtectionRegex = Regex("<[a-z0-9:_-]*contentprotection\\b[^>]*>", RegexOption.DOT_MATCHES_ALL)
        return contentProtectionRegex.findAll(lower).any { match ->
            val tag = match.value
            dashDrmIdentifiers.any { tag.contains(it) }
        }
    }

    private fun extractAttribute(lowerLine: String, attrName: String): String? {
        val pattern = Regex("""\b$attrName\s*=\s*"([^"]*)"""")
        val quoted = pattern.find(lowerLine)?.groupValues?.getOrNull(1)
        if (quoted != null) return quoted
        val unquotedPattern = Regex("""\b$attrName\s*=\s*([^,\s]+)""")
        return unquotedPattern.find(lowerLine)?.groupValues?.getOrNull(1)
    }
}
