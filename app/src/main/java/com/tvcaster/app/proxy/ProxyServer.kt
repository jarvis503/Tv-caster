package com.tvcaster.app.proxy

import android.content.Context
import android.net.Uri
import com.tvcaster.app.detect.AudioTrack
import com.tvcaster.app.detect.Source
import com.tvcaster.app.detect.SourceHeaders
import com.tvcaster.app.detect.SourceType
import com.tvcaster.app.util.Logger
import com.tvcaster.app.util.UrlUtils
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.header
import io.ktor.server.request.httpMethod
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.head
import io.ktor.server.routing.routing
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.FileInputStream
import java.io.IOException
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

sealed interface ProxiedEntry {
    data class RemoteMedia(
        val source: Source,
        val selectedAudio: AudioTrack? = null
    ) : ProxiedEntry

    data class LocalFile(
        val uri: Uri,
        val mimeType: String,
        val convertSrtToVtt: Boolean = false
    ) : ProxiedEntry
}

class ProxyTokenStore {
    private val random = SecureRandom()
    private val tokens = ConcurrentHashMap<String, ProxiedEntry>()

    fun register(entry: ProxiedEntry): String {
        val token = generateToken()
        tokens[token] = entry
        return token
    }

    fun get(token: String): ProxiedEntry? {
        if (!validateTokenFormat(token)) return null
        return tokens[token]
    }

    fun clear() {
        tokens.clear()
    }

    private fun generateToken(): String {
        val bytes = ByteArray(18)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    companion object {
        fun validateTokenFormat(token: String): Boolean {
            return token.length >= 16 && token.all { it.isLetterOrDigit() || it == '-' || it == '_' }
        }
    }
}

class ProxyServer(
    private val context: Context,
    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {
    private val tokenStore = ProxyTokenStore()
    private val tsHlsMuxer = TsHlsMuxer(okHttpClient)
    private val serverMutex = Mutex()
    private val vttContentType = ContentType("text", "vtt")

    private var server: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
    @Volatile
    var baseUrl: String? = null
        private set

    fun registerSource(source: Source, selectedAudio: AudioTrack? = null): String {
        return tokenStore.register(ProxiedEntry.RemoteMedia(source, selectedAudio))
    }

    fun registerLocalFile(
        uri: Uri,
        mimeType: String = "video/mp4",
        convertSrtToVtt: Boolean = false
    ): String {
        return tokenStore.register(ProxiedEntry.LocalFile(uri, mimeType, convertSrtToVtt))
    }

    fun getEntry(token: String): ProxiedEntry? = tokenStore.get(token)

    fun clearTokens() {
        tokenStore.clear()
    }

    suspend fun ensureStarted(bindIp: String): String = serverMutex.withLock {
        val existingBase = baseUrl
        if (server != null && existingBase != null && existingBase.startsWith("http://$bindIp:")) {
            return existingBase
        }
        stopLocked()

        val created = embeddedServer(CIO, host = bindIp, port = 0) {
            configureServer()
        }
        try {
            created.startSuspend(wait = false)
            val port = created.engine.resolvedConnectors().first().port
            val url = "http://$bindIp:$port"
            server = created
            baseUrl = url
            Logger.d("ProxyServer", "Bound Ktor CIO proxy at $url")
            url
        } catch (t: Throwable) {
            withContext(NonCancellable) {
                runCatching { created.stopSuspend(gracePeriodMillis = 0L, timeoutMillis = 500L) }
            }
            throw t
        }
    }

    suspend fun stop() = serverMutex.withLock {
        stopLocked()
        clearTokens()
    }

    private suspend fun stopLocked() {
        val activeServer = server
        server = null
        baseUrl = null
        if (activeServer != null) {
            try {
                activeServer.stopSuspend(gracePeriodMillis = 200L, timeoutMillis = 1_000L)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
            }
        }
    }

    private fun Application.configureServer() {
        intercept(ApplicationCallPipeline.Plugins) {
            val activeCall = context
            applyCorsHeaders(activeCall)
            if (activeCall.request.httpMethod == HttpMethod.Options) {
                activeCall.respond(HttpStatusCode.NoContent)
                finish()
                return@intercept
            }
        }

        routing {
            head("/s/{token}") {
                handleRemoteMedia(call, isHead = true)
            }

            get("/s/{token}") {
                handleRemoteMedia(call, isHead = false)
            }

            head("/h/{token}/{name...}") {
                handleHlsOrSubPart(call, isHead = true)
            }

            get("/h/{token}/{name...}") {
                handleHlsOrSubPart(call, isHead = false)
            }

            head("/f/{token}") {
                handleLocalFile(call, isHead = true)
            }

            get("/f/{token}") {
                handleLocalFile(call, isHead = false)
            }

            head("/dlna-ts/{token}") {
                val token = call.parameters["token"].orEmpty()
                val entry = tokenStore.get(token) as? ProxiedEntry.RemoteMedia
                if (entry == null) {
                    call.respond(HttpStatusCode.Forbidden, "Invalid token")
                    return@head
                }
                call.response.header(HttpHeaders.CacheControl, "no-store")
                call.respond(HeadResponseContent(HttpStatusCode.OK, ContentType.parse("video/mp2t"), null))
            }

            get("/dlna-ts/{token}") {
                val token = call.parameters["token"].orEmpty()
                val entry = tokenStore.get(token) as? ProxiedEntry.RemoteMedia
                if (entry == null) {
                    call.respond(HttpStatusCode.Forbidden, "Invalid token")
                    return@get
                }
                call.response.header(HttpHeaders.CacheControl, "no-store")
                call.respondBytesWriter(
                    contentType = ContentType.parse("video/mp2t"),
                    status = HttpStatusCode.OK
                ) {
                    withContext(Dispatchers.IO) {
                        tsHlsMuxer.streamAsProgressiveTs(
                            playlistUrl = entry.source.url,
                            headers = entry.source.headers,
                            output = this@respondBytesWriter
                        )
                    }
                }
            }
        }
    }

    private suspend fun handleRemoteMedia(call: ApplicationCall, isHead: Boolean) {
        val token = call.parameters["token"].orEmpty()
        val entry = tokenStore.get(token) as? ProxiedEntry.RemoteMedia
        if (entry == null) {
            call.respond(HttpStatusCode.Forbidden, "Invalid token")
            return
        }

        val source = entry.source
        if (!isHead && source.type == SourceType.HLS) {
            serveRewrittenHls(call, source.url, source.headers, token, entry.selectedAudio)
            return
        }
        if (!isHead && source.type == SourceType.DASH) {
            serveDashManifest(call, source.url, source.headers, token)
            return
        }

        val rangeHeader = call.request.header(HttpHeaders.Range)
        proxyRawUpstream(
            call = call,
            targetUrl = source.url,
            headers = source.headers,
            rangeHeader = rangeHeader,
            isHead = isHead,
            fallbackContentType = contentTypeForSource(source.type)
        )
    }

    private suspend fun handleHlsOrSubPart(call: ApplicationCall, isHead: Boolean) {
        val token = call.parameters["token"].orEmpty()
        val entry = tokenStore.get(token) as? ProxiedEntry.RemoteMedia
        if (entry == null) {
            call.respond(HttpStatusCode.Forbidden, "Invalid token")
            return
        }

        val encodedUrl = call.request.queryParameters["u"].orEmpty()
        val targetUrl = HlsRewriter.decodeUrl(encodedUrl)
        if (targetUrl.isNullOrBlank()) {
            call.respond(HttpStatusCode.BadRequest, "Missing target URL")
            return
        }

        val pathTail = call.parameters.getAll("name")?.lastOrNull().orEmpty().lowercase(Locale.ROOT)
        if (!isHead && (pathTail.endsWith(".m3u8") || targetUrl.lowercase(Locale.ROOT).contains(".m3u8"))) {
            serveRewrittenHls(call, targetUrl, entry.source.headers, token, entry.selectedAudio)
            return
        }

        if (!isHead && (pathTail.endsWith(".vtt") || pathTail.endsWith(".srt") ||
                targetUrl.lowercase(Locale.ROOT).contains(".vtt") ||
                targetUrl.lowercase(Locale.ROOT).contains(".srt"))
        ) {
            serveConvertedSubtitle(call, targetUrl, entry.source.headers)
            return
        }

        proxyRawUpstream(
            call = call,
            targetUrl = targetUrl,
            headers = entry.source.headers,
            rangeHeader = call.request.header(HttpHeaders.Range),
            isHead = isHead,
            fallbackContentType = inferPartContentType(pathTail, targetUrl)
        )
    }

    private suspend fun serveRewrittenHls(
        call: ApplicationCall,
        playlistUrl: String,
        headers: SourceHeaders,
        token: String,
        selectedAudio: AudioTrack? = null
    ) {
        val currentBase = baseUrl ?: return call.respond(HttpStatusCode.ServiceUnavailable)
        val body = withContext(Dispatchers.IO) {
            executeWithSingleRetry {
                val req = buildUpstreamRequest(playlistUrl, headers, null, isHead = false)
                okHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw IOException("Upstream HTTP ${resp.code}")
                    }
                    resp.body.string()
                }
            }
        }
        val rewritten = HlsRewriter.rewrite(
            playlistUrl = playlistUrl,
            playlistText = body,
            proxyBaseUrl = currentBase,
            token = token,
            preferredAudioGroupId = selectedAudio?.groupId,
            preferredAudioLanguage = selectedAudio?.language,
            preferredAudioName = selectedAudio?.label
        )
        call.response.header(HttpHeaders.CacheControl, "no-store, no-cache, must-revalidate")
        call.respondText(
            text = rewritten.rewrittenPlaylist,
            contentType = ContentType.parse("application/vnd.apple.mpegurl"),
            status = HttpStatusCode.OK
        )
    }

    private suspend fun serveDashManifest(
        call: ApplicationCall,
        mpdUrl: String,
        headers: SourceHeaders,
        token: String
    ) {
        val currentBase = baseUrl ?: return call.respond(HttpStatusCode.ServiceUnavailable)
        val rawMpd = withContext(Dispatchers.IO) {
            executeWithSingleRetry {
                val req = buildUpstreamRequest(mpdUrl, headers, null, isHead = false)
                okHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("Upstream HTTP ${resp.code}")
                    resp.body.string()
                }
            }
        }
        // Best-effort BaseURL rewriting for simple single-base MPDs; complex SegmentTemplate MPDs pass through.
        val rewrittenMpd = Regex("<BaseURL>([^<]+)</BaseURL>", RegexOption.IGNORE_CASE)
            .replace(rawMpd) { match ->
                val resolved = UrlUtils.resolveUrl(mpdUrl, match.groupValues[1].trim())
                val proxied = HlsRewriter.buildProxyPartUrl(currentBase, token, resolved)
                "<BaseURL>$proxied</BaseURL>"
            }
        call.response.header(HttpHeaders.CacheControl, "no-store")
        call.respondText(
            text = rewrittenMpd,
            contentType = ContentType.parse("application/dash+xml"),
            status = HttpStatusCode.OK
        )
    }

    private suspend fun serveConvertedSubtitle(
        call: ApplicationCall,
        subtitleUrl: String,
        headers: SourceHeaders
    ) {
        val rawText = withContext(Dispatchers.IO) {
            executeWithSingleRetry {
                val req = buildUpstreamRequest(subtitleUrl, headers, null, isHead = false)
                okHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("Upstream HTTP ${resp.code}")
                    resp.body.string()
                }
            }
        }
        val vtt = SubtitleConverter.srtToVtt(rawText)
        call.respondText(
            text = vtt,
            contentType = vttContentType,
            status = HttpStatusCode.OK
        )
    }

    private suspend fun proxyRawUpstream(
        call: ApplicationCall,
        targetUrl: String,
        headers: SourceHeaders,
        rangeHeader: String?,
        isHead: Boolean,
        fallbackContentType: ContentType
    ) {
        val upstreamResponse: Response = withContext(Dispatchers.IO) {
            executeWithSingleRetry {
                val req = buildUpstreamRequest(targetUrl, headers, rangeHeader, isHead)
                val resp = okHttpClient.newCall(req).execute()
                if (isHead && resp.code == 405) {
                    resp.close()
                    val fallbackReq = buildUpstreamRequest(targetUrl, headers, "bytes=0-0", isHead = false)
                    okHttpClient.newCall(fallbackReq).execute()
                } else {
                    resp
                }
            }
        }

        try {
            val statusCode = HttpStatusCode.fromValue(upstreamResponse.code)
            val contentTypeHeader = upstreamResponse.header("Content-Type")
            val contentType = contentTypeHeader
                ?.let { runCatching { ContentType.parse(it) }.getOrNull() }
                ?: fallbackContentType

            val contentLength = upstreamResponse.header("Content-Length")?.toLongOrNull()
            val contentRange = upstreamResponse.header("Content-Range")
            if (!contentRange.isNullOrBlank()) {
                call.response.header(HttpHeaders.ContentRange, contentRange)
            }
            call.response.header(HttpHeaders.AcceptRanges, "bytes")

            if (isHead || statusCode == HttpStatusCode.NoContent || statusCode == HttpStatusCode.NotModified) {
                call.respond(HeadResponseContent(statusCode, contentType, contentLength))
                return
            }

            call.respondBytesWriter(
                contentType = contentType,
                status = statusCode,
                contentLength = contentLength
            ) {
                withContext(Dispatchers.IO) {
                    val buffer = ByteArray(64 * 1024)
                    upstreamResponse.body.byteStream().use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            if (read > 0) {
                                writeFully(buffer, 0, read)
                            }
                        }
                    }
                }
            }
        } finally {
            upstreamResponse.close()
        }
    }

    private suspend fun handleLocalFile(call: ApplicationCall, isHead: Boolean) {
        val token = call.parameters["token"].orEmpty()
        val entry = tokenStore.get(token) as? ProxiedEntry.LocalFile
        if (entry == null) {
            call.respond(HttpStatusCode.Forbidden, "Invalid token")
            return
        }

        if (entry.convertSrtToVtt) {
            val rawText = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(entry.uri)?.bufferedReader()?.use { it.readText() }
            }
            if (rawText == null) {
                call.respond(HttpStatusCode.NotFound, "Subtitle unavailable")
                return
            }
            val vtt = SubtitleConverter.srtToVtt(rawText)
            if (isHead) {
                call.respond(
                    HeadResponseContent(
                        status = HttpStatusCode.OK,
                        contentType = vttContentType,
                        rawContentLength = vtt.toByteArray(Charsets.UTF_8).size.toLong()
                    )
                )
            } else {
                call.respondText(
                    text = vtt,
                    contentType = vttContentType,
                    status = HttpStatusCode.OK
                )
            }
            return
        }

        val afd = withContext(Dispatchers.IO) {
            context.contentResolver.openAssetFileDescriptor(entry.uri, "r")
        }
        if (afd == null) {
            call.respond(HttpStatusCode.NotFound, "File unavailable")
            return
        }

        afd.use { descriptor ->
            val totalLength = descriptor.length
            val contentType = runCatching { ContentType.parse(entry.mimeType) }
                .getOrDefault(ContentType.Video.MP4)
            call.response.header(HttpHeaders.AcceptRanges, "bytes")

            val parsedRange = RangeParser.parse(call.request.header(HttpHeaders.Range), totalLength)
            when (parsedRange) {
                ParsedRange.Invalid -> {
                    call.response.header(
                        HttpHeaders.ContentRange,
                        RangeParser.buildUnsatisfiableContentRange(totalLength)
                    )
                    call.respond(HttpStatusCode.RequestedRangeNotSatisfiable)
                }

                is ParsedRange.Satisfiable -> {
                    call.response.header(
                        HttpHeaders.ContentRange,
                        RangeParser.buildContentRange(parsedRange.start, parsedRange.end, totalLength)
                    )
                    if (isHead) {
                        call.respond(HeadResponseContent(HttpStatusCode.PartialContent, contentType, parsedRange.length))
                        return
                    }
                    call.respondBytesWriter(
                        contentType = contentType,
                        status = HttpStatusCode.PartialContent,
                        contentLength = parsedRange.length
                    ) {
                        withContext(Dispatchers.IO) {
                            streamDescriptorSlice(descriptor.createInputStream(), parsedRange.start, parsedRange.length) { buf, len ->
                                writeFully(buf, 0, len)
                            }
                        }
                    }
                }

                ParsedRange.None -> {
                    val lengthOrNull = totalLength.takeIf { it >= 0L }
                    if (isHead) {
                        call.respond(HeadResponseContent(HttpStatusCode.OK, contentType, lengthOrNull))
                        return
                    }
                    call.respondBytesWriter(
                        contentType = contentType,
                        status = HttpStatusCode.OK,
                        contentLength = lengthOrNull
                    ) {
                        withContext(Dispatchers.IO) {
                            streamDescriptorSlice(
                                descriptor.createInputStream(),
                                0L,
                                lengthOrNull ?: Long.MAX_VALUE
                            ) { buf, len ->
                                writeFully(buf, 0, len)
                            }
                        }
                    }
                }
            }
        }
    }

    private suspend fun streamDescriptorSlice(
        stream: FileInputStream,
        startOffset: Long,
        bytesToSend: Long,
        writeChunk: suspend (ByteArray, Int) -> Unit
    ) {
        stream.use { input ->
            if (startOffset > 0L) {
                runCatching { input.channel.position(startOffset) }.onFailure {
                    var remainingSkip = startOffset
                    while (remainingSkip > 0L) {
                        val skipped = input.skip(remainingSkip)
                        if (skipped <= 0L) break
                        remainingSkip -= skipped
                    }
                }
            }
            val buffer = ByteArray(64 * 1024)
            var remaining = bytesToSend
            while (remaining > 0L) {
                val maxRead = minOf(buffer.size.toLong(), remaining).toInt()
                val read = input.read(buffer, 0, maxRead)
                if (read <= 0) break
                writeChunk(buffer, read)
                remaining -= read
            }
        }
    }

    private fun buildUpstreamRequest(
        url: String,
        headers: SourceHeaders,
        rangeHeader: String?,
        isHead: Boolean
    ): Request {
        return Request.Builder().url(url).apply {
            if (headers.userAgent.isNotBlank()) header("User-Agent", headers.userAgent)
            if (headers.referer.isNotBlank()) header("Referer", headers.referer)
            if (headers.origin.isNotBlank()) header("Origin", headers.origin)
            if (headers.cookie.isNotBlank()) header("Cookie", headers.cookie)
            if (!rangeHeader.isNullOrBlank()) header("Range", rangeHeader)
            if (isHead) head() else get()
        }.build()
    }

    private fun <T> executeWithSingleRetry(block: () -> T): T {
        return try {
            block()
        } catch (firstError: IOException) {
            Logger.d("ProxyServer", "Retrying upstream request after error: ${firstError.message}")
            block()
        }
    }

    private class HeadResponseContent(
        override val status: HttpStatusCode,
        override val contentType: ContentType?,
        rawContentLength: Long?
    ) : OutgoingContent.NoContent() {
        override val contentLength: Long? =
            if (status == HttpStatusCode.NoContent || status == HttpStatusCode.NotModified) {
                null
            } else {
                rawContentLength
            }
    }

    private fun applyCorsHeaders(call: ApplicationCall) {
        call.response.header(HttpHeaders.AccessControlAllowOrigin, "*")
        call.response.header(HttpHeaders.AccessControlAllowMethods, "GET, HEAD, OPTIONS")
        val requestedHeaders = call.request.header(HttpHeaders.AccessControlRequestHeaders)
            ?.takeIf { it.isNotBlank() }
        call.response.header(
            HttpHeaders.AccessControlAllowHeaders,
            requestedHeaders ?: "Range, Content-Type, Accept, Origin"
        )
        call.response.header(
            HttpHeaders.AccessControlExposeHeaders,
            "Content-Length, Content-Range, Accept-Ranges, Content-Type"
        )
        if (call.request.httpMethod == HttpMethod.Options) {
            call.response.header(HttpHeaders.AccessControlMaxAge, "86400")
        }
    }

    private fun contentTypeForSource(type: SourceType): ContentType = when (type) {
        SourceType.MP4 -> ContentType.Video.MP4
        SourceType.WEBM -> ContentType.parse("video/webm")
        SourceType.HLS -> ContentType.parse("application/vnd.apple.mpegurl")
        SourceType.DASH -> ContentType.parse("application/dash+xml")
    }

    private fun inferPartContentType(pathTail: String, targetUrl: String): ContentType {
        val lower = (pathTail + " " + targetUrl).lowercase(Locale.ROOT)
        return when {
            lower.contains(".ts") -> ContentType.parse("video/mp2t")
            lower.contains(".mp4") || lower.contains(".m4s") -> ContentType.Video.MP4
            lower.contains(".aac") -> ContentType.parse("audio/aac")
            lower.contains(".vtt") -> vttContentType
            else -> ContentType.Application.OctetStream
        }
    }
}
