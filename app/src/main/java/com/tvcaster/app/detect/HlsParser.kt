package com.tvcaster.app.detect

import com.tvcaster.app.util.UrlUtils
import java.util.Locale

data class HlsVariant(
    val url: String,
    val qualityLabel: String,
    val bandwidthBps: Long? = null,
    val isAdaptiveMaster: Boolean = false,
    val audioGroupId: String? = null
)

data class HlsParseResult(
    val isMasterPlaylist: Boolean,
    val isDrm: Boolean,
    val variants: List<HlsVariant>,
    val audioTracks: List<AudioTrack> = emptyList(),
    val durationMs: Long? = null,
    val firstSegmentUrl: String? = null
)

object HlsParser {
    private val resolutionRegex = Regex("""RESOLUTION\s*=\s*(\d+)\s*x\s*(\d+)""", RegexOption.IGNORE_CASE)
    private val bandwidthRegex = Regex("""(?:AVERAGE-)?BANDWIDTH\s*=\s*(\d+)""", RegexOption.IGNORE_CASE)
    private val extInfRegex = Regex("""#EXTINF:([0-9]+(?:\.[0-9]+)?)""", RegexOption.IGNORE_CASE)
    private val audioGroupAttrRegex = Regex("""AUDIO\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE)

    fun parse(masterUrl: String, playlistText: String): HlsParseResult {
        val lines = playlistText.lineSequence().map { it.trim() }.toList()
        val isDrm = DrmDetector.isHlsPlaylistDrm(playlistText)
        val hasStreamInf = lines.any { it.startsWith("#EXT-X-STREAM-INF:", ignoreCase = true) }
        val audioTracks = parseAudioMediaTags(masterUrl, lines)

        if (!hasStreamInf) {
            var totalSeconds = 0.0
            var hasDuration = false
            var firstSeg: String? = null
            for (line in lines) {
                if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                    val secs = extInfRegex.find(line)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
                    if (secs != null) {
                        totalSeconds += secs
                        hasDuration = true
                    }
                } else if (firstSeg == null && line.isNotEmpty() && !line.startsWith("#")) {
                    firstSeg = UrlUtils.resolveUrl(masterUrl, line)
                }
            }
            val durationMs = if (hasDuration && totalSeconds > 0.0) (totalSeconds * 1000.0).toLong() else null
            return HlsParseResult(
                isMasterPlaylist = false,
                isDrm = isDrm,
                variants = listOf(
                    HlsVariant(
                        url = masterUrl,
                        qualityLabel = "HLS",
                        isAdaptiveMaster = false
                    )
                ),
                audioTracks = audioTracks,
                durationMs = durationMs,
                firstSegmentUrl = firstSeg
            )
        }

        val parsedVariants = mutableListOf<HlsVariant>()
        var index = 0
        while (index < lines.size) {
            val line = lines[index]
            if (line.startsWith("#EXT-X-STREAM-INF:", ignoreCase = true)) {
                val nextUrl = findNextUriLine(lines, index + 1)
                if (nextUrl != null) {
                    val resolvedUrl = UrlUtils.resolveUrl(masterUrl, nextUrl)
                    val resMatch = resolutionRegex.find(line)
                    val bwMatch = bandwidthRegex.find(line)
                    val bandwidth = bwMatch?.groupValues?.getOrNull(1)?.toLongOrNull()
                    val audioGroup = audioGroupAttrRegex.find(line)?.groupValues?.getOrNull(1)
                    val qualityLabel = if (resMatch != null) {
                        val w = resMatch.groupValues[1]
                        val h = resMatch.groupValues[2]
                        "${w}×${h}"
                    } else if (bandwidth != null) {
                        formatBandwidth(bandwidth)
                    } else {
                        "Stream"
                    }
                    parsedVariants.add(
                        HlsVariant(
                            url = resolvedUrl,
                            qualityLabel = qualityLabel,
                            bandwidthBps = bandwidth,
                            isAdaptiveMaster = false,
                            audioGroupId = audioGroup
                        )
                    )
                }
            }
            index++
        }

        val sortedVariants = parsedVariants
            .distinctBy { it.url }
            .sortedWith(
                compareByDescending<HlsVariant> { extractHeight(it.qualityLabel) }
                    .thenByDescending { it.bandwidthBps ?: 0L }
            )

        val result = buildList {
            add(
                HlsVariant(
                    url = masterUrl,
                    qualityLabel = "Adaptive",
                    isAdaptiveMaster = true,
                    audioGroupId = sortedVariants.firstOrNull()?.audioGroupId
                )
            )
            addAll(sortedVariants)
        }

        return HlsParseResult(
            isMasterPlaylist = true,
            isDrm = isDrm,
            variants = result,
            audioTracks = audioTracks
        )
    }

    fun parseAudioMediaTags(masterUrl: String, lines: List<String>): List<AudioTrack> {
        val tracks = mutableListOf<AudioTrack>()
        var counter = 0
        for (line in lines) {
            if (!line.startsWith("#EXT-X-MEDIA:", ignoreCase = true)) continue
            val type = extractAttr(line, "TYPE") ?: continue
            if (!type.equals("AUDIO", ignoreCase = true)) continue

            val name = extractAttr(line, "NAME").orEmpty()
            val language = extractAttr(line, "LANGUAGE").orEmpty()
            val groupId = extractAttr(line, "GROUP-ID").orEmpty()
            val isDefault = extractAttr(line, "DEFAULT").equals("YES", ignoreCase = true)
            val uri = extractAttr(line, "URI")?.let { UrlUtils.resolveUrl(masterUrl, it) }
            val channels = extractAttr(line, "CHANNELS")?.substringBefore('/')?.toIntOrNull()
            val label = name.ifBlank { language.uppercase(Locale.ROOT) }.ifBlank { "Audio ${counter + 1}" }
            val id = "${groupId}_${language}_${name}_${counter}".trim('_')
            tracks.add(
                AudioTrack(
                    id = id,
                    label = label,
                    language = language,
                    groupId = groupId,
                    isDefault = isDefault,
                    uri = uri,
                    channels = channels
                )
            )
            counter++
        }
        return tracks
    }

    private fun extractAttr(line: String, key: String): String? {
        val quoted = Regex("""\b$key\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE)
            .find(line)?.groupValues?.getOrNull(1)
        if (quoted != null) return quoted
        return Regex("""\b$key\s*=\s*([^,\s]+)""", RegexOption.IGNORE_CASE)
            .find(line)?.groupValues?.getOrNull(1)
    }

    private fun findNextUriLine(lines: List<String>, startIndex: Int): String? {
        for (i in startIndex until lines.size) {
            val candidate = lines[i]
            if (candidate.isBlank() || candidate.startsWith("#")) continue
            return candidate
        }
        return null
    }

    private fun extractHeight(label: String): Int {
        return label.substringAfter('×', "").toIntOrNull() ?: 0
    }

    private fun formatBandwidth(bps: Long): String {
        return if (bps >= 1_000_000L) {
            String.format(Locale.US, "%.1f Mbps", bps / 1_000_000.0)
        } else {
            "${bps / 1_000L} kbps"
        }
    }
}
