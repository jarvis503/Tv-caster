package com.tvcaster.app.cast

import android.content.Context
import android.net.wifi.WifiManager
import com.tvcaster.app.detect.Source
import com.tvcaster.app.util.Logger
import com.tvcaster.app.util.UrlUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class DlnaTarget(
    private val context: Context,
    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
) : CastTarget {

    private data class DlnaEndpoint(
        val device: CastDevice,
        val locationUrl: String,
        val avTransportControlUrl: String,
        val renderingControlUrl: String?
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val endpointsById = ConcurrentHashMap<String, DlnaEndpoint>()

    private val _devices = MutableStateFlow<List<CastDevice>>(emptyList())
    override val devices: StateFlow<List<CastDevice>> = _devices.asStateFlow()

    private val _events = MutableSharedFlow<CastTargetEvent>(extraBufferCapacity = 32)
    override val events: SharedFlow<CastTargetEvent> = _events.asSharedFlow()

    private var discoveryJob: Job? = null
    private var pollingJob: Job? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    private var activeEndpoint: DlnaEndpoint? = null
    private var currentSource: Source? = null
    private var wasPlaying = false
    private var currentVolume = 1f

    override suspend fun startDiscovery() {
        if (discoveryJob?.isActive == true) return
        acquireMulticastLock()
        discoveryJob = scope.launch {
            val discoveredLocations = HashSet<String>()
            val wifiIp = com.tvcaster.app.util.NetworkUtils.findLocalWifiIp(context)
            val socket = runCatching {
                if (wifiIp != null) {
                    DatagramSocket(0, InetAddress.getByName(wifiIp))
                } else {
                    DatagramSocket()
                }
            }.getOrElse { runCatching { DatagramSocket() }.getOrNull() } ?: return@launch
            socket.soTimeout = 1000
            try {
                val mcastAddr = InetAddress.getByName("239.255.255.250")
                val searchTargets = listOf(
                    "urn:schemas-upnp-org:device:MediaRenderer:1",
                    "urn:schemas-upnp-org:service:AVTransport:1"
                )
                val receiveBuf = ByteArray(4096)
                while (isActive) {
                    searchTargets.forEach { st ->
                        val packetBytes = buildMSearch(st).toByteArray(StandardCharsets.UTF_8)
                        runCatching {
                            socket.send(DatagramPacket(packetBytes, packetBytes.size, mcastAddr, 1900))
                        }
                    }

                    val windowEnd = System.currentTimeMillis() + 2_500L
                    while (isActive && System.currentTimeMillis() < windowEnd) {
                        val packet = DatagramPacket(receiveBuf, receiveBuf.size)
                        try {
                            socket.receive(packet)
                            val response = String(packet.data, 0, packet.length, StandardCharsets.UTF_8)
                            val location = parseHeader(response, "LOCATION") ?: continue
                            if (discoveredLocations.add(location)) {
                                launch { inspectDeviceLocation(location) }
                            }
                        } catch (_: SocketTimeoutException) {
                            // Continue loop until discovery window ends or stopped.
                        }
                    }
                }
            } finally {
                runCatching { socket.close() }
            }
        }
    }

    override suspend fun stopDiscovery() {
        discoveryJob?.cancel()
        discoveryJob = null
        releaseMulticastLock()
    }

    override suspend fun connect(device: CastDevice) {
        val endpoint = endpointsById[device.id]
            ?: throw IllegalStateException("DLNA TV is no longer available")
        activeEndpoint = endpoint
        _events.tryEmit(CastTargetEvent.Connected(device))
    }

    override suspend fun loadSource(source: Source, routeViaPhone: Boolean) {
        loadPrepared(
            PreparedCastMedia(
                source = source,
                streamUrl = source.url,
                contentType = GoogleCastTarget.contentTypeFor(source.type),
                subtitles = source.subtitles,
                route = if (routeViaPhone) CastRoute.VIA_PHONE else CastRoute.DIRECT
            )
        )
    }

    override suspend fun loadPrepared(media: PreparedCastMedia) {
        val endpoint = activeEndpoint ?: throw IllegalStateException("No DLNA TV connected")
        currentSource = media.source
        wasPlaying = false

        val didl = buildDidlLite(
            title = media.source.title.ifBlank { "Video" },
            streamUrl = media.streamUrl,
            contentType = media.contentType
        )
        val setUriBody = """
            <u:SetAVTransportURI xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
              <InstanceID>0</InstanceID>
              <CurrentURI>${escapeXml(media.streamUrl)}</CurrentURI>
              <CurrentURIMetaData>${escapeXml(didl)}</CurrentURIMetaData>
            </u:SetAVTransportURI>
        """.trimIndent()

        withContext(Dispatchers.IO) {
            sendSoap(
                endpoint.avTransportControlUrl,
                "urn:schemas-upnp-org:service:AVTransport:1",
                "SetAVTransportURI",
                setUriBody
            )
            sendSoap(
                endpoint.avTransportControlUrl,
                "urn:schemas-upnp-org:service:AVTransport:1",
                "Play",
                """
                <u:Play xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
                  <InstanceID>0</InstanceID>
                  <Speed>1</Speed>
                </u:Play>
                """.trimIndent()
            )
        }
        startPolling(endpoint)
    }

    override suspend fun play() {
        val endpoint = activeEndpoint ?: return
        withContext(Dispatchers.IO) {
            sendSoap(
                endpoint.avTransportControlUrl,
                "urn:schemas-upnp-org:service:AVTransport:1",
                "Play",
                """
                <u:Play xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
                  <InstanceID>0</InstanceID>
                  <Speed>1</Speed>
                </u:Play>
                """.trimIndent()
            )
        }
    }

    override suspend fun pause() {
        val endpoint = activeEndpoint ?: return
        withContext(Dispatchers.IO) {
            sendSoap(
                endpoint.avTransportControlUrl,
                "urn:schemas-upnp-org:service:AVTransport:1",
                "Pause",
                """
                <u:Pause xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
                  <InstanceID>0</InstanceID>
                </u:Pause>
                """.trimIndent()
            )
        }
    }

    override suspend fun seek(positionMs: Long) {
        val endpoint = activeEndpoint ?: return
        val formatted = formatDlnaTime(positionMs.coerceAtLeast(0L))
        withContext(Dispatchers.IO) {
            sendSoap(
                endpoint.avTransportControlUrl,
                "urn:schemas-upnp-org:service:AVTransport:1",
                "Seek",
                """
                <u:Seek xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
                  <InstanceID>0</InstanceID>
                  <Unit>REL_TIME</Unit>
                  <Target>$formatted</Target>
                </u:Seek>
                """.trimIndent()
            )
        }
    }

    override suspend fun setVolume(volume: Float) {
        val endpoint = activeEndpoint ?: return
        val controlUrl = endpoint.renderingControlUrl ?: return
        val clamped = volume.coerceIn(0f, 1f)
        currentVolume = clamped
        val percent = (clamped * 100f).toInt().coerceIn(0, 100)
        withContext(Dispatchers.IO) {
            runCatching {
                sendSoap(
                    controlUrl,
                    "urn:schemas-upnp-org:service:RenderingControl:1",
                    "SetVolume",
                    """
                    <u:SetVolume xmlns:u="urn:schemas-upnp-org:service:RenderingControl:1">
                      <InstanceID>0</InstanceID>
                      <Channel>Master</Channel>
                      <DesiredVolume>$percent</DesiredVolume>
                    </u:SetVolume>
                    """.trimIndent()
                )
            }
        }
    }

    override suspend fun stop() {
        pollingJob?.cancel()
        pollingJob = null
        val endpoint = activeEndpoint
        if (endpoint != null) {
            withContext(Dispatchers.IO) {
                runCatching {
                    sendSoap(
                        endpoint.avTransportControlUrl,
                        "urn:schemas-upnp-org:service:AVTransport:1",
                        "Stop",
                        """
                        <u:Stop xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
                          <InstanceID>0</InstanceID>
                        </u:Stop>
                        """.trimIndent()
                    )
                }
            }
        }
        activeEndpoint = null
        currentSource = null
        wasPlaying = false
    }

    private fun startPolling(endpoint: DlnaEndpoint) {
        pollingJob?.cancel()
        pollingJob = scope.launch {
            while (isActive && activeEndpoint === endpoint) {
                runCatching {
                    val posXml = sendSoap(
                        endpoint.avTransportControlUrl,
                        "urn:schemas-upnp-org:service:AVTransport:1",
                        "GetPositionInfo",
                        """<u:GetPositionInfo xmlns:u="urn:schemas-upnp-org:service:AVTransport:1"><InstanceID>0</InstanceID></u:GetPositionInfo>"""
                    )
                    val transXml = sendSoap(
                        endpoint.avTransportControlUrl,
                        "urn:schemas-upnp-org:service:AVTransport:1",
                        "GetTransportInfo",
                        """<u:GetTransportInfo xmlns:u="urn:schemas-upnp-org:service:AVTransport:1"><InstanceID>0</InstanceID></u:GetTransportInfo>"""
                    )
                    endpoint.renderingControlUrl?.let { rcUrl ->
                        runCatching {
                            val volXml = sendSoap(
                                rcUrl,
                                "urn:schemas-upnp-org:service:RenderingControl:1",
                                "GetVolume",
                                """<u:GetVolume xmlns:u="urn:schemas-upnp-org:service:RenderingControl:1"><InstanceID>0</InstanceID><Channel>Master</Channel></u:GetVolume>"""
                            )
                            extractXmlTag(volXml, "CurrentVolume")?.toIntOrNull()?.let { vol ->
                                currentVolume = (vol / 100f).coerceIn(0f, 1f)
                            }
                        }
                    }

                    val relMs = parseDlnaTime(extractXmlTag(posXml, "RelTime"))
                    val durMs = parseDlnaTime(extractXmlTag(posXml, "TrackDuration"))
                    val transportState = extractXmlTag(transXml, "CurrentTransportState")?.uppercase(Locale.ROOT).orEmpty()

                    when (transportState) {
                        "PLAYING" -> {
                            wasPlaying = true
                            _events.tryEmit(
                                CastTargetEvent.PlaybackUpdated(
                                    source = currentSource,
                                    positionMs = relMs,
                                    durationMs = durMs,
                                    isPaused = false,
                                    isBuffering = false,
                                    volume = currentVolume
                                )
                            )
                        }
                        "PAUSED_PLAYBACK" -> {
                            wasPlaying = true
                            _events.tryEmit(
                                CastTargetEvent.PlaybackUpdated(
                                    source = currentSource,
                                    positionMs = relMs,
                                    durationMs = durMs,
                                    isPaused = true,
                                    isBuffering = false,
                                    volume = currentVolume
                                )
                            )
                        }
                        "TRANSITIONING" -> {
                            _events.tryEmit(
                                CastTargetEvent.PlaybackUpdated(
                                    source = currentSource,
                                    positionMs = relMs,
                                    durationMs = durMs,
                                    isPaused = false,
                                    isBuffering = true,
                                    volume = currentVolume
                                )
                            )
                        }
                        "STOPPED", "NO_MEDIA_PRESENT" -> {
                            if (wasPlaying) {
                                wasPlaying = false
                                _events.tryEmit(CastTargetEvent.PlaybackEnded(currentSource))
                                pollingJob?.cancel()
                            }
                        }
                    }
                }.onFailure { err ->
                    Logger.d("DlnaTarget", "Poll error: ${err.message}")
                }
                delay(1_000L)
            }
        }
    }

    private fun inspectDeviceLocation(locationUrl: String) {
        runCatching {
            val req = Request.Builder().url(locationUrl).get().build()
            val xml = okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return
                resp.body.string()
            }
            val parsed = parseDeviceDescription(locationUrl, xml) ?: return
            endpointsById[parsed.device.id] = parsed
            _devices.value = endpointsById.values.map { it.device }.sortedBy { it.name }
        }.onFailure {
            Logger.d("DlnaTarget", "Failed to parse DLNA XML at $locationUrl: ${it.message}")
        }
    }

    private fun parseDeviceDescription(locationUrl: String, xmlText: String): DlnaEndpoint? {
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
        val parser = factory.newPullParser()
        parser.setInput(StringReader(xmlText))

        var friendlyName: String? = null
        var udn: String? = null
        var urlBase: String? = null
        var currentServiceType: String? = null
        var currentControlUrl: String? = null
        var avTransportUrl: String? = null
        var renderingControlUrl: String? = null

        var inService = false
        var currentTag: String? = null

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    currentTag = parser.name
                    if (currentTag.equals("service", ignoreCase = true)) {
                        inService = true
                        currentServiceType = null
                        currentControlUrl = null
                    }
                }
                XmlPullParser.TEXT -> {
                    val value = parser.text?.trim().orEmpty()
                    if (value.isNotEmpty()) {
                        when (currentTag?.lowercase(Locale.ROOT)) {
                            "friendlyname" -> if (friendlyName == null) friendlyName = value
                            "udn" -> if (udn == null) udn = value
                            "urlbase" -> if (urlBase == null) urlBase = value
                            "servicetype" -> if (inService) currentServiceType = value
                            "controlurl" -> if (inService) currentControlUrl = value
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name.equals("service", ignoreCase = true)) {
                        val sType = currentServiceType.orEmpty()
                        val cUrl = currentControlUrl.orEmpty()
                        val base = urlBase ?: locationUrl
                        if (sType.contains("AVTransport", ignoreCase = true) && cUrl.isNotBlank()) {
                            avTransportUrl = UrlUtils.resolveUrl(base, cUrl)
                        } else if (sType.contains("RenderingControl", ignoreCase = true) && cUrl.isNotBlank()) {
                            renderingControlUrl = UrlUtils.resolveUrl(base, cUrl)
                        }
                        inService = false
                    }
                    currentTag = null
                }
            }
            event = parser.next()
        }

        val transportUrl = avTransportUrl ?: return null
        val id = (udn ?: locationUrl).trim()
        val name = friendlyName?.takeIf { it.isNotBlank() } ?: "DLNA TV"

        return DlnaEndpoint(
            device = CastDevice(id = id, name = name, protocol = CastProtocol.DLNA),
            locationUrl = locationUrl,
            avTransportControlUrl = transportUrl,
            renderingControlUrl = renderingControlUrl
        )
    }

    private fun sendSoap(
        controlUrl: String,
        serviceType: String,
        action: String,
        bodyContent: String
    ): String {
        val envelope = """
            <?xml version="1.0" encoding="utf-8"?>
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
              <s:Body>
                $bodyContent
              </s:Body>
            </s:Envelope>
        """.trimIndent()

        val req = Request.Builder()
            .url(controlUrl)
            .header("Content-Type", "text/xml; charset=\"utf-8\"")
            .header("SOAPACTION", "\"$serviceType#$action\"")
            .post(envelope.toRequestBody("text/xml; charset=utf-8".toMediaType()))
            .build()

        okHttpClient.newCall(req).execute().use { resp ->
            val text = resp.body.string()
            if (!resp.isSuccessful) {
                throw IllegalStateException("DLNA $action failed (${resp.code})")
            }
            return text
        }
    }

    private fun buildMSearch(st: String): String {
        return "M-SEARCH * HTTP/1.1\r\n" +
            "HOST: 239.255.255.250:1900\r\n" +
            "MAN: \"ssdp:discover\"\r\n" +
            "MX: 2\r\n" +
            "ST: $st\r\n\r\n"
    }

    private fun parseHeader(packet: String, headerName: String): String? {
        return packet.lineSequence()
            .firstOrNull { it.startsWith("$headerName:", ignoreCase = true) }
            ?.substringAfter(':')
            ?.trim()
    }

    private fun buildDidlLite(title: String, streamUrl: String, contentType: String): String {
        return """
            <DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">
              <item id="0" parentID="-1" restricted="1">
                <dc:title>${escapeXml(title)}</dc:title>
                <upnp:class>object.item.videoItem</upnp:class>
                <res protocolInfo="http-get:*:$contentType:DLNA.ORG_OP=01;DLNA.ORG_FLAGS=01700000000000000000000000000000">${escapeXml(streamUrl)}</res>
              </item>
            </DIDL-Lite>
        """.trimIndent()
    }

    private fun extractXmlTag(xml: String, tagName: String): String? {
        val regex = Regex("""<$tagName\b[^>]*>([^<]*)</$tagName>""", RegexOption.IGNORE_CASE)
        return regex.find(xml)?.groupValues?.getOrNull(1)?.trim()
    }

    private fun escapeXml(raw: String): String {
        return raw
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }

    private fun formatDlnaTime(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
    }

    private fun parseDlnaTime(timeStr: String?): Long {
        if (timeStr.isNullOrBlank()) return 0L
        val parts = timeStr.substringBefore('.').split(':')
        if (parts.size != 3) return 0L
        val h = parts[0].toLongOrNull() ?: return 0L
        val m = parts[1].toLongOrNull() ?: return 0L
        val s = parts[2].toLongOrNull() ?: return 0L
        return ((h * 3600L) + (m * 60L) + s) * 1000L
    }

    private fun acquireMulticastLock() {
        if (multicastLock?.isHeld == true) return
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        multicastLock = wifi?.createMulticastLock("TVCasterSsdp")?.apply {
            setReferenceCounted(false)
            runCatching { acquire() }
        }
    }

    private fun releaseMulticastLock() {
        runCatching {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        }
        multicastLock = null
    }
}
