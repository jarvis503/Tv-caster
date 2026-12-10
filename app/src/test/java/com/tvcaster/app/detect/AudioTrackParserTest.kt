package com.tvcaster.app.detect

import com.tvcaster.app.proxy.HlsRewriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioTrackParserTest {

    @Test
    fun parsesHlsExtXMediaAudioTracks() {
        val masterUrl = "https://cdn.example.com/movie/master.m3u8"
        val playlist = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud_hi",NAME="Hindi",LANGUAGE="hi",DEFAULT=YES,AUTOSELECT=YES,CHANNELS="2",URI="audio/hi.m3u8"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud_en",NAME="English",LANGUAGE="en",DEFAULT=NO,AUTOSELECT=YES,CHANNELS="6",URI="audio/en.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=3500000,RESOLUTION=1920x1080,AUDIO="aud_hi"
            video/1080p.m3u8
        """.trimIndent()

        val result = HlsParser.parse(masterUrl, playlist)

        assertEquals(2, result.audioTracks.size)
        val hindi = result.audioTracks[0]
        assertEquals("Hindi", hindi.label)
        assertEquals("hi", hindi.language)
        assertEquals("aud_hi", hindi.groupId)
        assertTrue(hindi.isDefault)
        assertEquals(2, hindi.channels)
        assertEquals("https://cdn.example.com/movie/audio/hi.m3u8", hindi.uri)

        val english = result.audioTracks[1]
        assertEquals("English", english.label)
        assertEquals("en", english.language)
        assertEquals("aud_en", english.groupId)
        assertFalse(english.isDefault)
        assertEquals(6, english.channels)
    }

    @Test
    fun parsesDashAudioAdaptationSets() {
        val mpd = """
            <MPD mediaPresentationDuration="PT1H2M30S">
              <Period>
                <AdaptationSet contentType="video" mimeType="video/mp4" />
                <AdaptationSet id="a1" contentType="audio" lang="hi">
                  <Label>Hindi Stereo</Label>
                  <Role value="main" />
                  <AudioChannelConfiguration value="2" />
                </AdaptationSet>
                <AdaptationSet id="a2" mimeType="audio/mp4" lang="ta">
                  <Label>Tamil</Label>
                  <Role value="dub" />
                  <AudioChannelConfiguration value="6" />
                </AdaptationSet>
              </Period>
            </MPD>
        """.trimIndent()

        val parsed = DashParser.parse(mpd)

        assertTrue(parsed.isValid)
        assertEquals(3750_000L, parsed.durationMs)
        assertEquals(2, parsed.audioTracks.size)
        assertEquals("Hindi Stereo", parsed.audioTracks[0].label)
        assertEquals("hi", parsed.audioTracks[0].language)
        assertTrue(parsed.audioTracks[0].isDefault)
        assertEquals(2, parsed.audioTracks[0].channels)
        assertEquals("Tamil (dub)", parsed.audioTracks[1].label)
        assertEquals("ta", parsed.audioTracks[1].language)
        assertEquals(6, parsed.audioTracks[1].channels)
    }

    @Test
    fun rewritesHlsDefaultAudioGroupWhenSwitchingAudio() {
        val masterUrl = "https://cdn.example.com/movie/master.m3u8"
        val playlist = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud_hi",NAME="Hindi",LANGUAGE="hi",DEFAULT=YES,AUTOSELECT=YES,URI="audio/hi.m3u8"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud_en",NAME="English",LANGUAGE="en",DEFAULT=NO,AUTOSELECT=NO,URI="audio/en.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=3500000,RESOLUTION=1920x1080,AUDIO="aud_hi"
            video/1080p.m3u8
        """.trimIndent()

        val rewritten = HlsRewriter.rewrite(
            playlistUrl = masterUrl,
            playlistText = playlist,
            proxyBaseUrl = "http://192.168.1.5:8080",
            token = "tok_1234567890abcdef",
            preferredAudioGroupId = "aud_en",
            preferredAudioLanguage = "en",
            preferredAudioName = "English"
        ).rewrittenPlaylist

        val mediaLines = rewritten.lines().filter { it.startsWith("#EXT-X-MEDIA:") }
        assertEquals(2, mediaLines.size)
        assertTrue(mediaLines[0].contains("DEFAULT=NO"))
        assertTrue(mediaLines[0].contains("AUTOSELECT=NO"))
        assertTrue(mediaLines[1].contains("DEFAULT=YES"))
        assertTrue(mediaLines[1].contains("AUTOSELECT=YES"))
    }
}
