package com.tvcaster.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlUtilsTest {

    @Test
    fun normalizeAddressInputHandlesUrlsLocalHostsAndSearches() {
        assertEquals(
            "https://example.com/watch",
            UrlUtils.normalizeAddressInput("https://example.com/watch")
        )
        assertEquals(
            "https://example.com",
            UrlUtils.normalizeAddressInput("example.com")
        )
        assertEquals(
            "http://localhost:8080/test.mp4",
            UrlUtils.normalizeAddressInput("localhost:8080/test.mp4")
        )
        assertEquals(
            "http://192.168.1.42:8080",
            UrlUtils.normalizeAddressInput("192.168.1.42:8080")
        )
        assertEquals(
            "https://www.google.com/search?q=big+buck+bunny",
            UrlUtils.normalizeAddressInput("big buck bunny", SearchEngine.GOOGLE)
        )
        assertEquals(
            "https://duckduckgo.com/?q=open+movies",
            UrlUtils.normalizeAddressInput("open movies", SearchEngine.DUCKDUCKGO)
        )
        assertEquals(
            "https://www.bing.com/search?q=hls+test",
            UrlUtils.normalizeAddressInput("hls test", SearchEngine.BING)
        )
        assertEquals("", UrlUtils.normalizeAddressInput("   "))
    }

    @Test
    fun extractHostAndHttpsAndFileName() {
        assertEquals("cdn.example.com", UrlUtils.extractHost("https://CDN.Example.com:8443/v/1.mp4"))
        assertTrue(UrlUtils.isHttps("https://example.com"))
        assertFalse(UrlUtils.isHttps("http://example.com"))
        assertEquals("movie.mp4", UrlUtils.extractFileName("https://cdn.example.com/videos/movie.mp4?token=1"))
    }

    @Test
    fun canonicalKeyStripsVolatileTokensButKeepsMediaIds() {
        val urlA = "https://cdn.example.com/play/stream.m3u8?id=42&token=abc&expires=100"
        val urlB = "https://cdn.example.com/play/stream.m3u8?expires=999&id=42&token=xyz"
        val urlOther = "https://cdn.example.com/play/stream.m3u8?id=43&token=xyz"

        assertEquals(UrlUtils.canonicalKeyForDedup(urlA), UrlUtils.canonicalKeyForDedup(urlB))
        assertNotEquals(UrlUtils.canonicalKeyForDedup(urlA), UrlUtils.canonicalKeyForDedup(urlOther))
    }

    @Test
    fun subdomainMatchingRespectsLabelBoundaries() {
        assertTrue(UrlUtils.isSameOrSubdomain("ads.doubleclick.net", "doubleclick.net"))
        assertTrue(UrlUtils.isSameOrSubdomain("doubleclick.net", "doubleclick.net"))
        assertFalse(UrlUtils.isSameOrSubdomain("notdoubleclick.net", "doubleclick.net"))
    }
}
