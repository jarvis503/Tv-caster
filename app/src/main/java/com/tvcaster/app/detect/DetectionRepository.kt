package com.tvcaster.app.detect

import com.tvcaster.app.util.UrlUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class DetectionRepository(
    private val sourceProber: SourceProber? = null
) {
    private val publishScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var publishJob: Job? = null
    private val sourcesByTab = ConcurrentHashMap<String, List<Source>>()
    private val subtitlesByTab = ConcurrentHashMap<String, List<Subtitle>>()
    private val failedKeysByTab = ConcurrentHashMap<String, Set<String>>()
    private val lock = Any()

    private val _activeTabId = MutableStateFlow("")
    private val _currentSources = MutableStateFlow<List<Source>>(emptyList())
    val currentSources: StateFlow<List<Source>> = _currentSources.asStateFlow()

    private val _currentSubtitles = MutableStateFlow<List<Subtitle>>(emptyList())
    val currentSubtitles: StateFlow<List<Subtitle>> = _currentSubtitles.asStateFlow()

    private val _rankedSources = MutableStateFlow(RankedSources())
    val rankedSources: StateFlow<RankedSources> = _rankedSources.asStateFlow()

    private val _sessionFailedKeys = MutableStateFlow<Set<String>>(emptySet())
    val sessionFailedKeys: StateFlow<Set<String>> = _sessionFailedKeys.asStateFlow()

    private val _routeThroughPhone = MutableStateFlow(false)
    val routeThroughPhone: StateFlow<Boolean> = _routeThroughPhone.asStateFlow()

    @Volatile
    var preferredAudioLanguage: String = ""
        set(value) {
            field = value
            publishIfActive(_activeTabId.value)
        }

    fun setActiveTab(tabId: String) {
        _activeTabId.value = tabId
        publishIfActiveImmediate(tabId)
    }

    fun setRouteThroughPhone(enabled: Boolean) {
        _routeThroughPhone.value = enabled
    }

    fun clearTab(tabId: String) {
        synchronized(lock) {
            sourcesByTab.remove(tabId)
            subtitlesByTab.remove(tabId)
            failedKeysByTab.remove(tabId)
        }
        publishIfActiveImmediate(tabId)
    }

    fun removeTab(tabId: String) {
        clearTab(tabId)
    }

    fun clearAll() {
        publishJob?.cancel()
        synchronized(lock) {
            sourcesByTab.clear()
            subtitlesByTab.clear()
            failedKeysByTab.clear()
        }
        _currentSources.value = emptyList()
        _currentSubtitles.value = emptyList()
        _rankedSources.value = RankedSources()
        _sessionFailedKeys.value = emptySet()
    }

    fun addOrUpdateSource(tabId: String, incoming: Source) {
        var addedOrNeedsProbe: Source? = null
        synchronized(lock) {
            val currentList = sourcesByTab[tabId].orEmpty().toMutableList()
            val tabSubs = subtitlesByTab[tabId].orEmpty()
            val mergedSubtitles = (incoming.subtitles + tabSubs).distinctBy {
                UrlUtils.canonicalKeyForDedup(it.url)
            }
            val normalizedIncoming = incoming.copy(subtitles = mergedSubtitles)
            val incomingKey = dedupKey(normalizedIncoming)

            val existingIdx = currentList.indexOfFirst { dedupKey(it) == incomingKey }
            if (existingIdx >= 0) {
                val existing = currentList[existingIdx]
                val merged = mergeSources(existing, normalizedIncoming)
                currentList[existingIdx] = merged
            } else {
                currentList.add(normalizedIncoming)
                if (normalizedIncoming.probeState == ProbeState.CHECKING) {
                    addedOrNeedsProbe = normalizedIncoming
                }
            }
            sourcesByTab[tabId] = currentList
        }
        publishIfActive(tabId)

        addedOrNeedsProbe?.let { toProbe ->
            sourceProber?.enqueueProbe(tabId, toProbe) { probedTabId, probedUrl, result ->
                applyProbeResult(probedTabId, probedUrl, result)
            }
        }
    }

    fun applyProbeResult(tabId: String, url: String, result: ProbeResult) {
        val canonical = UrlUtils.canonicalKeyForDedup(url)
        synchronized(lock) {
            val list = sourcesByTab[tabId].orEmpty()
            if (list.isEmpty()) return
            sourcesByTab[tabId] = list.map { source ->
                if (UrlUtils.canonicalKeyForDedup(source.url) == canonical) {
                    source.copy(
                        probeState = result.probeState,
                        failureReason = result.failureReason,
                        sizeBytes = result.sizeBytes ?: source.sizeBytes,
                        durationMs = result.durationMs ?: source.durationMs,
                        isLikelyAd = source.isLikelyAd || result.isLikelyAd,
                        isDrm = source.isDrm || result.isDrm,
                        audioTracks = result.audioTracks.ifEmpty { source.audioTracks }
                    )
                } else {
                    source
                }
            }
        }
        publishIfActive(tabId)
    }

    fun markSourceFailed(url: String, reason: String = "Didn't play", tabId: String = _activeTabId.value) {
        val canonical = UrlUtils.canonicalKeyForDedup(url)
        synchronized(lock) {
            val curFailed = failedKeysByTab[tabId].orEmpty()
            failedKeysByTab[tabId] = curFailed + canonical
            sourcesByTab[tabId] = sourcesByTab[tabId].orEmpty().map { src ->
                if (UrlUtils.canonicalKeyForDedup(src.url) == canonical) {
                    src.copy(probeState = ProbeState.FAILED, failureReason = reason)
                } else {
                    src
                }
            }
        }
        publishIfActive(tabId)
    }

    fun clearSessionFailures(tabId: String = _activeTabId.value) {
        synchronized(lock) {
            failedKeysByTab.remove(tabId)
        }
        publishIfActive(tabId)
    }

    fun selectAudioTrack(sourceId: String, audioTrackId: String) {
        val tabId = _activeTabId.value
        synchronized(lock) {
            sourcesByTab[tabId] = sourcesByTab[tabId].orEmpty().map { src ->
                if (src.id == sourceId) src.copy(selectedAudioTrackId = audioTrackId) else src
            }
        }
        publishIfActive(tabId)
    }

    fun removeSourceByUrl(tabId: String, url: String) {
        val canonical = UrlUtils.canonicalKeyForDedup(url)
        synchronized(lock) {
            val currentList = sourcesByTab[tabId].orEmpty()
            sourcesByTab[tabId] = currentList.filterNot {
                UrlUtils.canonicalKeyForDedup(it.url) == canonical
            }
        }
        publishIfActive(tabId)
    }

    fun addSubtitle(tabId: String, subtitle: Subtitle) {
        val canonical = UrlUtils.canonicalKeyForDedup(subtitle.url)
        synchronized(lock) {
            val subs = subtitlesByTab[tabId].orEmpty().toMutableList()
            if (subs.none { UrlUtils.canonicalKeyForDedup(it.url) == canonical }) {
                subs.add(subtitle)
                subtitlesByTab[tabId] = subs
            }
            val updatedSources = sourcesByTab[tabId].orEmpty().map { source ->
                if (source.subtitles.none { UrlUtils.canonicalKeyForDedup(it.url) == canonical }) {
                    source.copy(subtitles = source.subtitles + subtitle)
                } else {
                    source
                }
            }
            sourcesByTab[tabId] = updatedSources
        }
        publishIfActive(tabId)
    }

    fun addCustomSubtitleToActiveTab(subtitle: Subtitle) {
        val tabId = _activeTabId.value
        if (tabId.isNotBlank()) {
            addSubtitle(tabId, subtitle)
        }
    }

    fun getSourcesSnapshot(tabId: String): List<Source> {
        return synchronized(lock) { sourcesByTab[tabId].orEmpty() }
    }

    private fun publishIfActive(tabId: String) {
        if (_activeTabId.value != tabId) return
        synchronized(lock) {
            publishJob?.cancel()
            publishJob = publishScope.launch {
                delay(300L)
                if (_activeTabId.value == tabId) {
                    publishIfActiveImmediate(tabId)
                }
            }
        }
    }

    private fun publishIfActiveImmediate(tabId: String) {
        if (_activeTabId.value == tabId) {
            synchronized(lock) {
                publishJob?.cancel()
                publishJob = null
                val list = sourcesByTab[tabId].orEmpty()
                val subs = subtitlesByTab[tabId].orEmpty()
                val failed = failedKeysByTab[tabId].orEmpty()
                _currentSources.value = list
                _currentSubtitles.value = subs
                _sessionFailedKeys.value = failed
                _rankedSources.value = SourceRanker.groupAndRank(
                    sources = list,
                    sessionFailedKeys = failed,
                    preferredAudioLanguage = preferredAudioLanguage
                )
            }
        }
    }

    private fun dedupKey(source: Source): String {
        val canonicalUrl = UrlUtils.canonicalKeyForDedup(source.url)
        return listOf(
            canonicalUrl,
            source.headers.referer,
            source.headers.userAgent,
            source.headers.cookie,
            source.headers.origin
        ).joinToString("|")
    }

    private fun mergeSources(existing: Source, incoming: Source): Source {
        val mergedSubs = (existing.subtitles + incoming.subtitles).distinctBy {
            UrlUtils.canonicalKeyForDedup(it.url)
        }
        val mergedProbe = when {
            existing.probeState == ProbeState.VERIFIED || incoming.probeState == ProbeState.VERIFIED -> ProbeState.VERIFIED
            existing.probeState == ProbeState.FAILED || incoming.probeState == ProbeState.FAILED -> ProbeState.FAILED
            else -> ProbeState.CHECKING
        }
        return existing.copy(
            quality = incoming.quality.ifBlank { existing.quality },
            title = chooseBetterTitle(existing.title, incoming.title),
            pageUrl = existing.pageUrl.ifBlank { incoming.pageUrl },
            isDrm = existing.isDrm || incoming.isDrm,
            subtitles = mergedSubs,
            audioTracks = incoming.audioTracks.ifEmpty { existing.audioTracks },
            selectedAudioTrackId = existing.selectedAudioTrackId ?: incoming.selectedAudioTrackId,
            sizeBytes = incoming.sizeBytes ?: existing.sizeBytes,
            bandwidthBps = incoming.bandwidthBps ?: existing.bandwidthBps,
            posterUrl = incoming.posterUrl ?: existing.posterUrl,
            probeState = mergedProbe,
            failureReason = incoming.failureReason ?: existing.failureReason,
            durationMs = incoming.durationMs ?: existing.durationMs,
            isLikelyAd = existing.isLikelyAd || incoming.isLikelyAd
        )
    }

    private fun chooseBetterTitle(oldTitle: String, newTitle: String): String {
        if (oldTitle.isBlank()) return newTitle
        if (newTitle.isBlank()) return oldTitle
        return if (newTitle.length > oldTitle.length && !newTitle.startsWith("http")) newTitle else oldTitle
    }
}
