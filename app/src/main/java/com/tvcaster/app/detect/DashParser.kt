package com.tvcaster.app.detect

import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

data class DashParseResult(
    val isValid: Boolean,
    val isDrm: Boolean,
    val audioTracks: List<AudioTrack>,
    val durationMs: Long?
)

object DashParser {

    fun parse(mpdXml: String): DashParseResult {
        if (mpdXml.isBlank() || !mpdXml.contains("<MPD", ignoreCase = true)) {
            return DashParseResult(
                isValid = false,
                isDrm = false,
                audioTracks = emptyList(),
                durationMs = null
            )
        }

        val isDrm = DrmDetector.isDashManifestDrm(mpdXml)

        return runCatching {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
            }
            val doc = factory.newDocumentBuilder()
                .parse(ByteArrayInputStream(mpdXml.toByteArray(StandardCharsets.UTF_8)))
            val mpdElement = doc.documentElement
            val durationMs = parseIso8601Duration(mpdElement.getAttribute("mediaPresentationDuration"))

            val audioTracks = mutableListOf<AudioTrack>()
            val adaptations = doc.getElementsByTagName("AdaptationSet")
            for (i in 0 until adaptations.length) {
                val node = adaptations.item(i) as? Element ?: continue
                val contentType = node.getAttribute("contentType")
                val mimeType = node.getAttribute("mimeType")
                val childRepMime = firstChildAttr(node, "Representation", "mimeType")
                val isAudio = contentType.equals("audio", ignoreCase = true) ||
                    mimeType.startsWith("audio/", ignoreCase = true) ||
                    childRepMime.startsWith("audio/", ignoreCase = true)

                if (!isAudio) continue

                val lang = node.getAttribute("lang").trim()
                val rawId = node.getAttribute("id").trim().ifBlank { "dash_audio_${audioTracks.size}" }
                val labelText = firstChildText(node, "Label").orEmpty()
                val roleVal = firstChildAttr(node, "Role", "value")
                val channels = firstChildAttr(node, "AudioChannelConfiguration", "value").toIntOrNull()

                val displayLabel = buildString {
                    append(labelText.ifBlank { lang.uppercase(Locale.ROOT) }.ifBlank { "Audio ${audioTracks.size + 1}" })
                    if (roleVal.isNotBlank() && !roleVal.equals("main", ignoreCase = true)) {
                        append(" ($roleVal)")
                    }
                }
                audioTracks.add(
                    AudioTrack(
                        id = rawId,
                        label = displayLabel,
                        language = lang,
                        groupId = rawId,
                        isDefault = roleVal.equals("main", ignoreCase = true) || audioTracks.isEmpty(),
                        channels = channels
                    )
                )
            }

            DashParseResult(
                isValid = true,
                isDrm = isDrm,
                audioTracks = audioTracks,
                durationMs = durationMs
            )
        }.getOrElse {
            DashParseResult(
                isValid = false,
                isDrm = isDrm,
                audioTracks = emptyList(),
                durationMs = null
            )
        }
    }

    private fun firstChildText(parent: Element, tagName: String): String? {
        val list = parent.getElementsByTagName(tagName)
        if (list.length == 0) return null
        return list.item(0)?.textContent?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun firstChildAttr(parent: Element, tagName: String, attr: String): String {
        val list = parent.getElementsByTagName(tagName)
        if (list.length == 0) return ""
        val el = list.item(0) as? Element ?: return ""
        return el.getAttribute(attr).trim()
    }

    fun parseIso8601Duration(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val match = Regex(
            """PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+(?:\.\d+)?)S)?""",
            RegexOption.IGNORE_CASE
        ).find(raw.trim()) ?: return null
        val hours = match.groupValues[1].toLongOrNull() ?: 0L
        val minutes = match.groupValues[2].toLongOrNull() ?: 0L
        val seconds = match.groupValues[3].toDoubleOrNull() ?: 0.0
        val totalMs = ((hours * 3600L + minutes * 60L) * 1000L) + (seconds * 1000.0).toLong()
        return totalMs.takeIf { it > 0L }
    }
}
