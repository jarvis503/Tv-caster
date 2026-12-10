package com.tvcaster.app.block

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HostBlockerTest {

    @Test
    fun parseHostsFileExtractsDomainsAndIgnoresComments() {
        val lines = sequenceOf(
            "# Comment line",
            "",
            "127.0.0.1 localhost",
            "0.0.0.0 doubleclick.net",
            "0.0.0.0 ads.example.com # inline comment",
            "tracker.example.org"
        )

        val parsed = HostBlocker.parseHostsFile(lines)

        assertEquals(setOf("doubleclick.net", "ads.example.com", "tracker.example.org"), parsed)
    }

    @Test
    fun blocksExactHostsAndSubdomainsWithoutSuffixCollisions() {
        val blocker = HostBlocker(
            initialAssetHosts = setOf("doubleclick.net", "popads.net")
        )

        assertTrue(blocker.isBlocked("https://doubleclick.net/ad.js"))
        assertTrue(blocker.isBlocked("https://cm.g.doubleclick.net/pixel"))
        assertTrue(blocker.isBlocked("https://c1.popads.net/pop.js"))

        assertFalse(blocker.isBlocked("https://notdoubleclick.net/video.mp4"))
        assertFalse(blocker.isBlocked("https://example.com/movie.mp4"))
    }

    @Test
    fun userHostsAndToggleWorkAsExpected() {
        val blocker = HostBlocker()
        assertFalse(blocker.isBlocked("https://banner.mysite.test/ad.png"))

        blocker.addUserHost("https://banner.mysite.test/path")
        assertTrue(blocker.isBlocked("https://sub.banner.mysite.test/x"))

        blocker.enabled = false
        assertFalse(blocker.isBlocked("https://sub.banner.mysite.test/x"))
    }
}
