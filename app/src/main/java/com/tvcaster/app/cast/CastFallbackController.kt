package com.tvcaster.app.cast

import com.tvcaster.app.detect.Source
import com.tvcaster.app.util.UrlUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class FailedAttemptSummary(
    val source: Source,
    val route: CastRoute,
    val reason: String
)

data class FallbackUiState(
    val isRunning: Boolean = false,
    val currentAttempt: Int = 0,
    val totalAttempts: Int = 0,
    val currentTitle: String = "",
    val allFailed: Boolean = false,
    val failures: List<FailedAttemptSummary> = emptyList()
)

/**
 * Pure state machine driving Step 3c automatic source fallback and loop prevention.
 * Decoupled from Android framework classes so it is unit-testable with a fake CastTarget.
 */
class CastFallbackController(
    private val scope: CoroutineScope,
    private val attemptTimeoutMs: Long = 15_000L,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val loadAttempt: suspend (source: Source, route: CastRoute, startPosMs: Long) -> Result<Unit>,
    private val waitForPlaying: suspend (timeoutMs: Long) -> Result<Unit>,
    private val onSourceFailedInSession: (source: Source, reason: String) -> Unit = { _, _ -> }
) {
    private val triedKeysThisPage = LinkedHashSet<String>()
    private var lastTapKey: String? = null
    private var lastTapMs: Long = 0L
    private var activeJob: Job? = null

    private val _uiState = MutableStateFlow(FallbackUiState())
    val uiState: StateFlow<FallbackUiState> = _uiState.asStateFlow()

    fun resetPageSession() {
        cancel()
        triedKeysThisPage.clear()
        lastTapKey = null
        lastTapMs = 0L
        _uiState.value = FallbackUiState()
    }

    fun shouldIgnoreRapidTap(source: Source): Boolean {
        val key = UrlUtils.canonicalKeyForDedup(source.url)
        val now = nowMs()
        if (lastTapKey == key && (now - lastTapMs) < MIN_TAP_INTERVAL_MS) {
            return true
        }
        lastTapKey = key
        lastTapMs = now
        return false
    }

    fun startWithFallback(
        initialSource: Source,
        initialRoute: CastRoute,
        rankedPlayable: List<Source>,
        dlnaForceProxy: Boolean = false,
        startPositionMs: Long = 0L
    ) {
        if (activeJob?.isActive == true) {
            activeJob?.cancel()
        }

        val candidates = buildAttemptChain(
            initialSource = initialSource,
            initialRoute = initialRoute,
            rankedPlayable = rankedPlayable,
            dlnaForceProxy = dlnaForceProxy
        )

        if (candidates.isEmpty()) {
            _uiState.value = FallbackUiState(
                isRunning = false,
                allFailed = true,
                failures = listOf(FailedAttemptSummary(initialSource, initialRoute, "Already failed in this session"))
            )
            return
        }

        activeJob = scope.launch {
            val failures = mutableListOf<FailedAttemptSummary>()
            try {
                for ((idx, attempt) in candidates.withIndex()) {
                    val (source, route) = attempt
                    val attemptKey = attemptKey(source, route)
                    if (!triedKeysThisPage.add(attemptKey)) continue

                    _uiState.value = FallbackUiState(
                        isRunning = true,
                        currentAttempt = idx + 1,
                        totalAttempts = candidates.size,
                        currentTitle = source.title.ifBlank { source.host },
                        allFailed = false,
                        failures = failures.toList()
                    )

                    val loadRes = loadAttempt(source, route, if (idx == 0) startPositionMs else 0L)
                    if (loadRes.isFailure) {
                        val reason = loadRes.exceptionOrNull()?.message ?: "Load failed"
                        failures.add(FailedAttemptSummary(source, route, reason))
                        onSourceFailedInSession(source, reason)
                        continue
                    }

                    val playingRes = withTimeoutOrNull(attemptTimeoutMs) {
                        waitForPlaying(attemptTimeoutMs)
                    } ?: Result.failure(IllegalStateException("Timed out after ${attemptTimeoutMs / 1000}s"))

                    if (playingRes.isSuccess) {
                        _uiState.value = FallbackUiState(isRunning = false, allFailed = false)
                        return@launch
                    } else {
                        val reason = playingRes.exceptionOrNull()?.message ?: "Playback failed"
                        failures.add(FailedAttemptSummary(source, route, reason))
                        onSourceFailedInSession(source, reason)
                    }
                }

                _uiState.value = FallbackUiState(
                    isRunning = false,
                    allFailed = true,
                    failures = failures
                )
            } catch (_: CancellationException) {
                _uiState.value = FallbackUiState(isRunning = false)
            }
        }
    }

    fun cancel() {
        activeJob?.cancel()
        activeJob = null
        _uiState.value = _uiState.value.copy(isRunning = false)
    }

    fun dismissSummary() {
        _uiState.value = FallbackUiState()
    }

    private fun buildAttemptChain(
        initialSource: Source,
        initialRoute: CastRoute,
        rankedPlayable: List<Source>,
        dlnaForceProxy: Boolean
    ): List<Pair<Source, CastRoute>> {
        val list = mutableListOf<Pair<Source, CastRoute>>()

        fun addCandidate(source: Source, route: CastRoute) {
            if (source.isDrm) return
            val key = attemptKey(source, route)
            if (key in triedKeysThisPage) return
            if (list.none { attemptKey(it.first, it.second) == key }) {
                list.add(source to route)
            }
        }

        // 1. Chosen source in chosen mode
        addCandidate(initialSource, initialRoute)
        // 2. Same source in opposite mode (unless DLNA forces proxy)
        if (!dlnaForceProxy) {
            val opposite = if (initialRoute == CastRoute.DIRECT) CastRoute.VIA_PHONE else CastRoute.DIRECT
            addCandidate(initialSource, opposite)
        }
        // 3. Next best ranked non-ad sources
        for (alt in rankedPlayable) {
            if (alt.isLikelyAd) continue
            addCandidate(alt, initialRoute)
            if (!dlnaForceProxy) {
                val opposite = if (initialRoute == CastRoute.DIRECT) CastRoute.VIA_PHONE else CastRoute.DIRECT
                addCandidate(alt, opposite)
            }
        }

        return list.take(MAX_ATTEMPTS)
    }

    private fun attemptKey(source: Source, route: CastRoute): String {
        return "${UrlUtils.canonicalKeyForDedup(source.url)}|${route.name}"
    }

    companion object {
        const val MAX_ATTEMPTS = 6
        const val MIN_TAP_INTERVAL_MS = 2_000L
    }
}
