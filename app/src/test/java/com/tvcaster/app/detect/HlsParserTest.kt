package com.tvcaster.app.detect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsParserTest {

    @Test
    fun parsesMasterPlaylistWithAdaptiveAndSortedVariants() {
        val masterUrl = "https://cdn.example.com/movies/bigbuck/master.m3u8"
        val playlist = """
            #EXTM3U
            #EXT-X-VERSION:4
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360,CODECS="avc1.4d401e"
            low/prog.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=5200000,RESOLUTION=1920x1080,CODECS="avc1.640028"
            https://edge.example.com/1080p/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2400000,RESOLUTION=1280x720
            /movies/bigbuck/720p/index.m3u8
        """.trimIndent()

        val result = HlsParser.parse(masterUrl, playlist)

        assertTrue(result.isMasterPlaylist)
        assertFalse(result.isDrm)
        assertEquals(4, result.variants.size)

        assertEquals("Adaptive", result.variants[0].qualityLabel)
        assertTrue(result.variants[0].isAdaptiveMaster)
        assertEquals(masterUrl, result.variants[0].url)

        assertEquals("1920×1080", result.variants[1].qualityLabel)
        assertEquals(5_200_000L, result.variants[1].bandwidthBps)
        assertEquals("https://edge.example.com/1080p/index.m3u8", result.variants[1].url)

        assertEquals("1280×720", result.variants[2].qualityLabel)
        assertEquals("https://cdn.example.com/movies/bigbuck/720p/index.m3u8", result.variants[2].url)

        assertEquals("640×360", result.variants[3].qualityLabel)
        assertEquals("https://cdn.example.com/movies/bigbuck/low/prog.m3u8", result.variants[3].url)
    }

    @Test
    fun parsesMediaPlaylistWithoutVariants() {
        val mediaUrl = "https://cdn.example.com/video/index.m3u8"
        val playlist = """
            #EXTM3U
            #EXT-X-TARGETDURATION:10
            #EXTINF:10.0,
            seg_000.ts
            #EXTINF:10.0,
            seg_001.ts
            #EXT-X-ENDLIST
        """.trimIndent()

        val result = HlsParser.parse(mediaUrl, playlist)

        assertFalse(result.isMasterPlaylist)
        assertFalse(result.isDrm)
        assertEquals(1, result.variants.size)
        assertEquals(mediaUrl, result.variants[0].url)
        assertFalse(result.variants[0].isAdaptiveMaster)
    }

    @Test
    fun plainAes128EncryptionIsNotMarkedAsDrm() {
        val mediaUrl = "https://cdn.example.com/aes/stream.m3u8"
        val playlist = """
            #EXTM3U
            #EXT-X-TARGETDURATION:6
            #EXT-X-KEY:METHOD=AES-128,URI="https://cdn.example.com/keys/123.key",IV=0x00000001
            #EXTINF:6.0,
            seg1.ts
        """.trimIndent()

        val result = HlsParser.parse(mediaUrl, playlist)

        assertFalse(result.isDrm)
    }

    @Test
    fun widevineKeyFormatIsMarkedAsDrm() {
        val masterUrl = "https://drm.example.com/master.m3u8"
        val playlist = """
            #EXTM3U
            #EXT-X-SESSION-KEY:METHOD=SAMPLE-AES,URI="data:text/plain;base64,AAA",KEYFORMAT="urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed",KEYFORMATVERSIONS="1"
            #EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1920x1080
            video.m3u8
        """.trimIndent()

        val result = HlsParser.parse(masterUrl, playlist)

        assertTrue(result.isMasterPlaylist)
        assertTrue(result.isDrm)
    }

    @Test
    fun dashWidevineAndPlayReadyAreMarkedAsDrm() {
        val widevineMpd = """
            <MPD>
              <Period>
                <AdaptationSet>
                  <ContentProtection schemeIdUri="urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed" />
                </AdaptationSet>
              </Period>
            </MPD>
        """.trimIndent()

        val clearMpd = """
            <MPD><Period><AdaptationSet /></Period></MPD>
        """.trimIndent()

        assertTrue(DrmDetector.isDashManifestDrm(widevineMpd))
        assertFalse(DrmDetector.isDashManifestDrm(clearMpd))
    }
}
