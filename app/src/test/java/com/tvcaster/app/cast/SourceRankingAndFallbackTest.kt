package com.tvcaster.app.cast

import com.tvcaster.app.detect.ProbeState
import com.tvcaster.app.detect.Source
import com.tvcaster.app.detect.SourceRanker
import com.tvcaster.app.detect.SourceType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SourceRankingAndFallbackTest {

    @Test
    fun flagsAdsGroupsDuplicatesAndRanksVerifiedBestSourceFirst() {
        val ad = Source(
            id = "ad",
            url = "https://cdn.example.com/ad.mp4",
            type = SourceType.MP4,
            title = "Pre-roll",
            durationMs = 15_000L,
            probeState = ProbeState.VERIFIED,
            isLikelyAd = true
        )
        val adaptive = Source(
            id = "hls_master",
            url = "https://cdn.example.com/master.m3u8",
            type = SourceType.HLS,
            quality = "Adaptive",
            title = "Feature Movie",
            probeState = ProbeState.VERIFIED
        )
        val hdVerified = Source(
            id = "hd1",
            url = "https://cdn1.example.com/1080p.mp4?token=1",
            type = SourceType.MP4,
            quality = "1920×1080",
            title = "Feature Movie",
            durationMs = 5_400_000L,
            probeState = ProbeState.VERIFIED
        )
        val hdDuplicate = Source(
            id = "hd2",
            url = "https://cdn2.example.com/1080p.mp4?token=2",
            type = SourceType.MP4,
            quality = "1920×1080",
            title = "Feature Movie",
            durationMs = 5_400_500L,
            probeState = ProbeState.CHECKING
        )
        val dead = Source(
            id = "dead",
            url = "https://cdn.example.com/broken.mp4",
            type = SourceType.MP4,
            quality = "720p",
            title = "Mirror",
            probeState = ProbeState.FAILED,
            failureReason = "expired"
        )

        val ranked = SourceRanker.groupAndRank(listOf(ad, adaptive, hdDuplicate, hdVerified, dead))

        assertEquals(1, ranked.probablyAds.size)
        assertEquals("ad", ranked.probablyAds[0].id)

        assertEquals(1, ranked.failedOrOther.size)
        assertEquals("dead", ranked.failedOrOther[0].id)

        assertEquals(2, ranked.playable.size)
        assertEquals("hd1", ranked.bestSourceId)
        assertEquals(1, ranked.playable[0].alternativeSources.size)
        assertEquals("hls_master", ranked.playable[1].id)
    }

    @Test
    fun fallbackSucceedsOnSecondAttemptAndNeverLoops() = runTest {
        val s1 = Source(id = "1", url = "https://example.com/v1.mp4", type = SourceType.MP4, title = "V1")
        val s2 = Source(id = "2", url = "https://example.com/v2.mp4", type = SourceType.MP4, title = "V2")

        val attempts = mutableListOf<String>()
        val controller = CastFallbackController(
            scope = this,
            attemptTimeoutMs = 2_000L,
            loadAttempt = { src, route, _ ->
                attempts.add("${src.id}:${route.name}")
                if (src.id == "1" && route == CastRoute.DIRECT) {
                    Result.failure(IllegalStateException("403 forbidden"))
                } else {
                    Result.success(Unit)
                }
            },
            waitForPlaying = { Result.success(Unit) }
        )

        controller.startWithFallback(s1, CastRoute.DIRECT, listOf(s1, s2))
        advanceUntilIdle()

        assertEquals(listOf("1:DIRECT", "1:VIA_PHONE"), attempts)
        assertFalse(controller.uiState.value.isRunning)
        assertFalse(controller.uiState.value.allFailed)
    }

    @Test
    fun fallbackCapsAtAllFailedAndSupportsCancellation() = runTest {
        val s1 = Source(id = "1", url = "https://example.com/v1.mp4", type = SourceType.MP4, title = "V1")
        val s2 = Source(id = "2", url = "https://example.com/v2.mp4", type = SourceType.MP4, title = "V2")
        var attemptCount = 0

        val controller = CastFallbackController(
            scope = this,
            attemptTimeoutMs = 1_000L,
            loadAttempt = { _, _, _ ->
                attemptCount++
                Result.failure(IllegalStateException("Network error"))
            },
            waitForPlaying = { Result.success(Unit) }
        )

        controller.startWithFallback(s1, CastRoute.DIRECT, listOf(s1, s2))
        advanceUntilIdle()

        assertEquals(4, attemptCount)
        assertTrue(controller.uiState.value.allFailed)
        assertEquals(4, controller.uiState.value.failures.size)

        // Starting again without resetting page session refuses already-failed attempts instead of looping.
        controller.startWithFallback(s1, CastRoute.DIRECT, listOf(s1, s2))
        advanceUntilIdle()
        assertEquals(4, attemptCount)

        // Cancel stops active waiting cleanly.
        controller.resetPageSession()
        val gate = CompletableDeferred<Result<Unit>>()
        val cancelController = CastFallbackController(
            scope = this,
            loadAttempt = { _, _, _ -> Result.success(Unit) },
            waitForPlaying = { gate.await() }
        )
        cancelController.startWithFallback(s1, CastRoute.DIRECT, listOf(s1))
        cancelController.cancel()
        advanceUntilIdle()
        assertFalse(cancelController.uiState.value.isRunning)
    }
}
