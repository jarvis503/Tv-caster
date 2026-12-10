package com.tvcaster.app.detect

import com.tvcaster.app.util.UrlUtils
import java.util.Locale

data class RankedSources(
    val playable: List<Source> = emptyList(),
    val probablyAds: List<Source> = emptyList(),
    val failedOrOther: List<Source> = emptyList(),
    val bestSourceId: String? = null
) {
    val bestSource: Source?
        get() = playable.firstOrNull { it.id == bestSourceId } ?: playable.firstOrNull()
}

object SourceRanker {

    fun groupAndRank(
        sources: List<Source>,
        sessionFailedKeys: Set<String> = emptySet(),
        preferredAudioLanguage: String = ""
    ): RankedSources {
        if (sources.isEmpty()) return RankedSources()

        val withPreferredAudio = sources.map { source ->
            applyPreferredAudio(source, preferredAudioLanguage)
        }

        val grouped = groupDuplicates(withPreferredAudio)

        val ads = mutableListOf<Source>()
        val failed = mutableListOf<Source>()
        val playable = mutableListOf<Source>()

        grouped.forEach { source ->
            val key = UrlUtils.canonicalKeyForDedup(source.url)
            val isSessionFailed = key in sessionFailedKeys
            when {
                source.isLikelyAd -> ads.add(source)
                source.probeState == ProbeState.FAILED || isSessionFailed -> {
                    failed.add(
                        if (isSessionFailed && source.probeState != ProbeState.FAILED) {
                            source.copy(probeState = ProbeState.FAILED, failureReason = source.failureReason ?: "Didn't play")
                        } else {
                            source
                        }
                    )
                }
                else -> playable.add(source)
            }
        }

        val rankedPlayable = playable.sortedWith(
            compareByDescending<Source> { it.probeState == ProbeState.VERIFIED }
                .thenByDescending { !it.isDrm }
                .thenByDescending { qualityScore(it) }
                .thenByDescending { it.bandwidthBps ?: 0L }
        )

        val bestId = rankedPlayable.firstOrNull { !it.isDrm }?.id

        return RankedSources(
            playable = rankedPlayable,
            probablyAds = ads,
            failedOrOther = failed,
            bestSourceId = bestId
        )
    }

    fun groupDuplicates(sources: List<Source>): List<Source> {
        val groups = LinkedHashMap<String, MutableList<Source>>()
        for (source in sources) {
            val groupKey = duplicateGroupKey(source)
            groups.getOrPut(groupKey) { mutableListOf() }.add(source)
        }

        return groups.values.map { list ->
            if (list.size == 1) {
                list.first()
            } else {
                val sorted = list.sortedWith(
                    compareByDescending<Source> { it.probeState == ProbeState.VERIFIED }
                        .thenByDescending { qualityScore(it) }
                )
                val primary = sorted.first()
                val alternates = sorted.drop(1).distinctBy { it.url }
                primary.copy(
                    alternativeSources = alternates,
                    subtitles = (primary.subtitles + alternates.flatMap { it.subtitles })
                        .distinctBy { UrlUtils.canonicalKeyForDedup(it.url) },
                    audioTracks = primary.audioTracks.ifEmpty {
                        alternates.firstOrNull { it.audioTracks.isNotEmpty() }?.audioTracks.orEmpty()
                    }
                )
            }
        }
    }

    private fun duplicateGroupKey(source: Source): String {
        val normTitle = source.title.trim().lowercase(Locale.ROOT)
        val durBucket = source.durationMs?.let { it / 2000L } // 2-second tolerance
        if (normTitle.isNotBlank() && durBucket != null && durBucket > 0L) {
            return "td:$normTitle:$durBucket:${source.quality.lowercase(Locale.ROOT)}"
        }
        return "url:${UrlUtils.canonicalKeyForDedup(source.url)}"
    }

    private fun applyPreferredAudio(source: Source, preferredLang: String): Source {
        if (source.audioTracks.isEmpty()) return source
        if (source.selectedAudioTrackId != null) return source

        val cleanPref = preferredLang.trim().lowercase(Locale.ROOT)
        val matched = if (cleanPref.isNotEmpty()) {
            source.audioTracks.firstOrNull { track ->
                track.language.lowercase(Locale.ROOT).startsWith(cleanPref) ||
                    track.label.lowercase(Locale.ROOT).contains(cleanPref)
            }
        } else {
            null
        }
        val chosen = matched ?: source.audioTracks.firstOrNull { it.isDefault } ?: source.audioTracks.first()
        return source.copy(selectedAudioTrackId = chosen.id)
    }

    /**
     * Ranks concrete high-resolution streams before Adaptive master URLs, and Adaptive above
     * unknown/low-resolution entries, matching Step 3c ("Verified first, then best quality, then Adaptive").
     */
    fun qualityScore(source: Source): Int {
        val q = source.quality.trim().lowercase(Locale.ROOT)
        if (q == "adaptive") return 500
        val dimMatch = Regex("""(\d+)\s*[x×]\s*(\d+)""").find(q)
        if (dimMatch != null) {
            val h = dimMatch.groupValues[2].toIntOrNull() ?: 0
            return 1000 + h
        }
        val pMatch = Regex("""(\d{3,4})p""").find(q)
        if (pMatch != null) {
            val h = pMatch.groupValues[1].toIntOrNull() ?: 0
            return 1000 + h
        }
        return when (source.type) {
            SourceType.HLS, SourceType.DASH -> 450
            SourceType.MP4, SourceType.WEBM -> 400
        }
    }
}
