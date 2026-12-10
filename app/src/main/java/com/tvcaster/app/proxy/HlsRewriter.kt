package com.tvcaster.app.proxy

import com.tvcaster.app.util.UrlUtils
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Locale

data class HlsRewriteResult(
    val rewrittenPlaylist: String,
    val isLive: Boolean
)

object HlsRewriter {
    private val uriAttrRegex = Regex("""URI\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE)
    private val defaultAttrRegex = Regex("""\bDEFAULT\s*=\s*(?:YES|NO)""", RegexOption.IGNORE_CASE)
    private val autoSelectAttrRegex = Regex("""\bAUTOSELECT\s*=\s*(?:YES|NO)""", RegexOption.IGNORE_CASE)
    private val groupIdAttrRegex = Regex("""\bGROUP-ID\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE)
    private val nameAttrRegex = Regex("""\bNAME\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE)
    private val languageAttrRegex = Regex("""\bLANGUAGE\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE)
    private val typeAttrRegex = Regex("""\bTYPE\s*=\s*([A-Z-]+)""", RegexOption.IGNORE_CASE)

    private val uriTags = listOf(
        "#EXT-X-KEY:",
        "#EXT-X-SESSION-KEY:",
        "#EXT-X-MAP:",
        "#EXT-X-MEDIA:",
        "#EXT-X-I-FRAME-STREAM-INF:"
    )

    fun rewrite(
        playlistUrl: String,
        playlistText: String,
        proxyBaseUrl: String,
        token: String,
        preferredAudioGroupId: String? = null,
        preferredAudioLanguage: String? = null,
        preferredAudioName: String? = null
    ): HlsRewriteResult {
        val cleanBase = proxyBaseUrl.trimEnd('/')
        val lines = playlistText.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val hasAudioSelectionOverride = !preferredAudioGroupId.isNullOrBlank() ||
            !preferredAudioLanguage.isNullOrBlank() ||
            !preferredAudioName.isNullOrBlank()

        var hasSegments = false
        var hasEndList = false
        var isMaster = false

        val rewrittenLines = lines.map { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) return@map rawLine

            if (trimmed.startsWith("#")) {
                if (trimmed.startsWith("#EXT-X-STREAM-INF:", ignoreCase = true)) {
                    isMaster = true
                } else if (trimmed.startsWith("#EXTINF:", ignoreCase = true)) {
                    hasSegments = true
                } else if (trimmed.startsWith("#EXT-X-ENDLIST", ignoreCase = true)) {
                    hasEndList = true
                }

                var updatedLine = if (hasAudioSelectionOverride &&
                    trimmed.startsWith("#EXT-X-MEDIA:", ignoreCase = true) &&
                    typeAttrRegex.find(trimmed)?.groupValues?.getOrNull(1).equals("AUDIO", ignoreCase = true)
                ) {
                    rewriteAudioMediaFlags(
                        line = rawLine,
                        preferredGroupId = preferredAudioGroupId,
                        preferredLanguage = preferredAudioLanguage,
                        preferredName = preferredAudioName
                    )
                } else {
                    rawLine
                }

                if (uriTags.any { trimmed.startsWith(it, ignoreCase = true) }) {
                    updatedLine = uriAttrRegex.replace(updatedLine) { match ->
                        val originalUri = match.groupValues[1]
                        val resolved = UrlUtils.resolveUrl(playlistUrl, originalUri)
                        val proxied = buildProxyPartUrl(cleanBase, token, resolved)
                        """URI="$proxied""""
                    }
                }
                updatedLine
            } else {
                val resolved = UrlUtils.resolveUrl(playlistUrl, trimmed)
                buildProxyPartUrl(cleanBase, token, resolved)
            }
        }

        val isLive = !isMaster && hasSegments && !hasEndList
        return HlsRewriteResult(
            rewrittenPlaylist = rewrittenLines.joinToString("\n"),
            isLive = isLive
        )
    }

    private fun rewriteAudioMediaFlags(
        line: String,
        preferredGroupId: String?,
        preferredLanguage: String?,
        preferredName: String?
    ): String {
        val groupId = groupIdAttrRegex.find(line)?.groupValues?.getOrNull(1).orEmpty()
        val language = languageAttrRegex.find(line)?.groupValues?.getOrNull(1).orEmpty()
        val name = nameAttrRegex.find(line)?.groupValues?.getOrNull(1).orEmpty()

        val matchesGroup = preferredGroupId.isNullOrBlank() || groupId.equals(preferredGroupId, ignoreCase = true)
        val matchesLang = preferredLanguage.isNullOrBlank() || language.equals(preferredLanguage, ignoreCase = true)
        val matchesName = preferredName.isNullOrBlank() || name.equals(preferredName, ignoreCase = true)
        val isChosen = matchesGroup && matchesLang && matchesName

        var result = line
        result = if (defaultAttrRegex.containsMatchIn(result)) {
            defaultAttrRegex.replace(result, if (isChosen) "DEFAULT=YES" else "DEFAULT=NO")
        } else {
            "$result,${if (isChosen) "DEFAULT=YES" else "DEFAULT=NO"}"
        }
        result = if (autoSelectAttrRegex.containsMatchIn(result)) {
            autoSelectAttrRegex.replace(result, if (isChosen) "AUTOSELECT=YES" else "AUTOSELECT=NO")
        } else {
            "$result,${if (isChosen) "AUTOSELECT=YES" else "AUTOSELECT=NO"}"
        }
        return result
    }

    fun buildProxyPartUrl(proxyBaseUrl: String, token: String, targetUrl: String): String {
        val encoded = encodeUrl(targetUrl)
        val suffix = inferSuffix(targetUrl)
        return "${proxyBaseUrl.trimEnd('/')}/h/$token/$suffix?u=$encoded"
    }

    fun encodeUrl(url: String): String {
        return Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(url.toByteArray(StandardCharsets.UTF_8))
    }

    fun decodeUrl(encoded: String): String? {
        return runCatching {
            val bytes = Base64.getUrlDecoder().decode(encoded)
            String(bytes, StandardCharsets.UTF_8)
        }.getOrNull()
    }

    private fun inferSuffix(targetUrl: String): String {
        val lowerPath = UrlUtils.extractPath(targetUrl).lowercase(Locale.ROOT)
        val lowerUrl = targetUrl.lowercase(Locale.ROOT)
        return when {
            lowerPath.endsWith(".m3u8") || lowerUrl.contains("m3u8") -> "playlist.m3u8"
            lowerPath.endsWith(".mpd") -> "manifest.mpd"
            lowerPath.endsWith(".ts") -> "seg.ts"
            lowerPath.endsWith(".m4s") -> "seg.m4s"
            lowerPath.endsWith(".mp4") -> "part.mp4"
            lowerPath.endsWith(".aac") -> "seg.aac"
            lowerPath.endsWith(".vtt") -> "sub.vtt"
            lowerPath.endsWith(".srt") -> "sub.vtt"
            lowerPath.endsWith(".key") -> "key.bin"
            else -> "part.bin"
        }
    }
}
