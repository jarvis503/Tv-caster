package com.tvcaster.app.proxy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleConverterTest {

    @Test
    fun convertsSrtBomCrlfAndCommaTimestampsToWebVtt() {
        val srt = "\uFEFF1\r\n00:00:01,250 --> 00:00:04,500\r\nHello world!\r\n\r\n2\r\n00:01:05,000 --> 00:01:08,125\r\nSecond line\r\n"

        val vtt = SubtitleConverter.srtToVtt(srt)

        assertTrue(vtt.startsWith("WEBVTT\n\n"))
        assertTrue(vtt.contains("00:00:01.250 --> 00:00:04.500"))
        assertTrue(vtt.contains("00:01:05.000 --> 00:01:08.125"))
    }

    @Test
    fun keepsExistingWebVttHeaderIntact() {
        val vttInput = "WEBVTT\n\n00:00:02.000 --> 00:00:05.000\nAlready VTT"

        val out = SubtitleConverter.srtToVtt(vttInput)

        assertEquals("WEBVTT\n\n00:00:02.000 --> 00:00:05.000\nAlready VTT\n", out)
    }
}
