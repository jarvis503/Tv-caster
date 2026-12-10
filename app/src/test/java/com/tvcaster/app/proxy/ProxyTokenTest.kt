package com.tvcaster.app.proxy

import com.tvcaster.app.detect.Source
import com.tvcaster.app.detect.SourceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProxyTokenTest {

    @Test
    fun registersValidatesAndClearsTokens() {
        val store = ProxyTokenStore()
        val source = Source(url = "https://example.com/movie.mp4", type = SourceType.MP4)

        val token = store.register(ProxiedEntry.RemoteMedia(source))

        assertTrue(ProxyTokenStore.validateTokenFormat(token))
        val fetched = store.get(token) as? ProxiedEntry.RemoteMedia
        assertNotNull(fetched)
        assertEquals(source.url, fetched?.source?.url)

        assertNull(store.get("wrong-token"))
        assertNull(store.get("short"))
        assertFalse(ProxyTokenStore.validateTokenFormat("bad token!"))

        store.clear()
        assertNull(store.get(token))
    }
}
