package com.tvcaster.app.proxy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsRewriterTest {

    private val base = "http://192.168.1.25:48123"
    private val token = "tok_1234567890abcdef"

    @Test
    fun rewritesMasterPlaylistRelativeAndAbsoluteUrlsAndMediaAttributes() {
        val masterUrl = "https://cdn.example.com/movies/show/master.m3u8"
        val playlist = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="English",URI="subs/en.vtt"
            #EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=300000,URI="iframes/low.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=2400000,RESOLUTION=1280x720
            720p/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080
            https://edge.example.com/1080p/index.m3u8
        """.trimIndent()

        val result = HlsRewriter.rewrite(masterUrl, playlist, base, token)

        assertFalse(result.isLive)
        val lines = result.rewrittenPlaylist.lines()

        val subLine = lines.first { it.startsWith("#EXT-X-MEDIA:") }
        assertTrue(subLine.contains("""URI="$base/h/$token/sub.vtt?u=${HlsRewriter.encodeUrl("https://cdn.example.com/movies/show/subs/en.vtt")}""""))

        val iframeLine = lines.first { it.startsWith("#EXT-X-I-FRAME-STREAM-INF:") }
        assertTrue(iframeLine.contains("""URI="$base/h/$token/playlist.m3u8?u=${HlsRewriter.encodeUrl("https://cdn.example.com/movies/show/iframes/low.m3u8")}""""))

        assertTrue(lines.contains("$base/h/$token/playlist.m3u8?u=${HlsRewriter.encodeUrl("https://cdn.example.com/movies/show/720p/index.m3u8")}"))
        assertTrue(lines.contains("$base/h/$token/playlist.m3u8?u=${HlsRewriter.encodeUrl("https://edge.example.com/1080p/index.m3u8")}"))
    }

    @Test
    fun rewritesKeyMapAndSegmentsInVodMediaPlaylist() {
        val mediaUrl = "https://cdn.example.com/movies/720p/index.m3u8"
        val playlist = """
            #EXTM3U
            #EXT-X-VERSION:7
            #EXT-X-TARGETDURATION:6
            #EXT-X-KEY:METHOD=AES-128,URI="../keys/video.key",IV=0x0001
            #EXT-X-MAP:URI="init.mp4"
            #EXTINF:6.0,
            seg_000.m4s
            #EXTINF:6.0,
            https://mirror.example.com/seg_001.m4s
            #EXT-X-ENDLIST
        """.trimIndent()

        val result = HlsRewriter.rewrite(mediaUrl, playlist, base, token)

        assertFalse(result.isLive)
        val out = result.rewrittenPlaylist
        assertTrue(out.contains("""URI="$base/h/$token/key.bin?u=${HlsRewriter.encodeUrl("https://cdn.example.com/movies/keys/video.key")}""""))
        assertTrue(out.contains("""URI="$base/h/$token/part.mp4?u=${HlsRewriter.encodeUrl("https://cdn.example.com/movies/720p/init.mp4")}""""))
        assertTrue(out.contains("$base/h/$token/seg.m4s?u=${HlsRewriter.encodeUrl("https://cdn.example.com/movies/720p/seg_000.m4s")}"))
        assertTrue(out.contains("$base/h/$token/seg.m4s?u=${HlsRewriter.encodeUrl("https://mirror.example.com/seg_001.m4s")}"))
        assertEquals("https://cdn.example.com/movies/720p/seg_000.m4s", HlsRewriter.decodeUrl(HlsRewriter.encodeUrl("https://cdn.example.com/movies/720p/seg_000.m4s")))
    }

    @Test
    fun detectsLivePlaylistWhenEndListIsMissing() {
        val liveUrl = "https://live.example.com/channel/index.m3u8"
        val playlist = """
            #EXTM3U
            #EXT-X-MEDIA-SEQUENCE:4012
            #EXT-X-TARGETDURATION:4
            #EXTINF:4.0,
            chunk_4012.ts
            #EXTINF:4.0,
            chunk_4013.ts
        """.trimIndent()

        val result = HlsRewriter.rewrite(liveUrl, playlist, base, token)

        assertTrue(result.isLive)
        assertTrue(result.rewrittenPlaylist.contains("$base/h/$token/seg.ts?u="))
    }
}
