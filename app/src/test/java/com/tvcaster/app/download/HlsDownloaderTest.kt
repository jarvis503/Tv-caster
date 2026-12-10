package com.tvcaster.app.download

import com.tvcaster.app.detect.SourceHeaders
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class HlsDownloaderTest {

    @Test
    fun joinsClearAndAes128EncryptedSegmentsIntoSingleTsFile() {
        val aesKey = ByteArray(16) { (it + 1).toByte() }
        val iv = ByteArray(16) { 0 }
        iv[15] = 10 // Sequence 10

        val seg1Plain = "SEG_ONE_TS_DATA_".toByteArray()
        val seg2Plain = "SEG_TWO_TS_DATA!".toByteArray()

        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey, "AES"), IvParameterSpec(iv))
        val seg1Encrypted = cipher.doFinal(seg1Plain)

        val fakeClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                val (code, bytes) = when (url) {
                    "https://cdn.test/master.m3u8" -> 200 to """
                        #EXTM3U
                        #EXT-X-STREAM-INF:BANDWIDTH=1000000,RESOLUTION=1280x720
                        media.m3u8
                    """.trimIndent().toByteArray()

                    "https://cdn.test/media.m3u8" -> 200 to """
                        #EXTM3U
                        #EXT-X-MEDIA-SEQUENCE:10
                        #EXT-X-KEY:METHOD=AES-128,URI="key.bin"
                        #EXTINF:4.0,
                        seg1.ts
                        #EXT-X-KEY:METHOD=NONE
                        #EXTINF:4.0,
                        seg2.ts
                        #EXT-X-ENDLIST
                    """.trimIndent().toByteArray()

                    "https://cdn.test/key.bin" -> 200 to aesKey
                    "https://cdn.test/seg1.ts" -> 200 to seg1Encrypted
                    "https://cdn.test/seg2.ts" -> 200 to seg2Plain
                    else -> 404 to ByteArray(0)
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("OK")
                    .body(bytes.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            })
            .build()

        val tempOut = File.createTempFile("hls_join_test", ".ts")
        try {
            val downloader = HlsDownloader(fakeClient)
            val totalWritten = downloader.downloadAndJoin(
                playlistUrl = "https://cdn.test/master.m3u8",
                headers = SourceHeaders(),
                outputFile = tempOut,
                isCanceledOrPaused = { false }
            )

            val expected = seg1Plain + seg2Plain
            assertEquals(expected.size.toLong(), totalWritten)
            assertArrayEquals(expected, tempOut.readBytes())
        } finally {
            tempOut.delete()
        }
    }
}
