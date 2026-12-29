package dev.anilbeesetti.nextplayer.core.media.cast

import java.util.Locale
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Standard UPnP / DLNA SOAP XML control client for `AVTransport:1` and `RenderingControl:1`.
 */
class DlnaController(
    private val okHttpClient: OkHttpClient = DlnaDiscoveryClient.defaultOkHttpClient(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    suspend fun setAvTransportUri(
        device: DlnaDevice,
        streamUrl: String,
        title: String,
        mimeType: String,
    ): Result<Unit> {
        val didl = buildDidlLiteMetadata(
            title = title,
            streamUrl = streamUrl,
            mimeType = mimeType,
        )
        val body = buildSoapEnvelope(
            serviceType = DlnaDiscoveryClient.AV_TRANSPORT_SERVICE_TYPE,
            action = "SetAVTransportURI",
            params = listOf(
                "InstanceID" to "0",
                "CurrentURI" to escapeXml(streamUrl),
                "CurrentURIMetaData" to escapeXml(didl),
            ),
        )
        return sendSoapAction(
            controlUrl = device.avTransportControlUrl,
            serviceType = DlnaDiscoveryClient.AV_TRANSPORT_SERVICE_TYPE,
            action = "SetAVTransportURI",
            soapBody = body,
        ).map { Unit }
    }

    suspend fun play(device: DlnaDevice): Result<Unit> = sendSoapAction(
        controlUrl = device.avTransportControlUrl,
        serviceType = DlnaDiscoveryClient.AV_TRANSPORT_SERVICE_TYPE,
        action = "Play",
        soapBody = buildSoapEnvelope(
            serviceType = DlnaDiscoveryClient.AV_TRANSPORT_SERVICE_TYPE,
            action = "Play",
            params = listOf(
                "InstanceID" to "0",
                "Speed" to "1",
            ),
        ),
    ).map { Unit }

    suspend fun pause(device: DlnaDevice): Result<Unit> = sendSoapAction(
        controlUrl = device.avTransportControlUrl,
        serviceType = DlnaDiscoveryClient.AV_TRANSPORT_SERVICE_TYPE,
        action = "Pause",
        soapBody = buildSoapEnvelope(
            serviceType = DlnaDiscoveryClient.AV_TRANSPORT_SERVICE_TYPE,
            action = "Pause",
            params = listOf("InstanceID" to "0"),
        ),
    ).map { Unit }

    suspend fun stop(device: DlnaDevice): Result<Unit> = sendSoapAction(
        controlUrl = device.avTransportControlUrl,
        serviceType = DlnaDiscoveryClient.AV_TRANSPORT_SERVICE_TYPE,
        action = "Stop",
        soapBody = buildSoapEnvelope(
            serviceType = DlnaDiscoveryClient.AV_TRANSPORT_SERVICE_TYPE,
            action = "Stop",
            params = listOf("InstanceID" to "0"),
        ),
    ).map { Unit }

    suspend fun seek(device: DlnaDevice, positionMs: Long): Result<Unit> = sendSoapAction(
        controlUrl = device.avTransportControlUrl,
        serviceType = DlnaDiscoveryClient.AV_TRANSPORT_SERVICE_TYPE,
        action = "Seek",
        soapBody = buildSoapEnvelope(
            serviceType = DlnaDiscoveryClient.AV_TRANSPORT_SERVICE_TYPE,
            action = "Seek",
            params = listOf(
                "InstanceID" to "0",
                "Unit" to "REL_TIME",
                "Target" to formatDlnaTime(positionMs),
            ),
        ),
    ).map { Unit }

    suspend fun getPositionInfo(device: DlnaDevice): Result<DlnaPositionInfo> = sendSoapAction(
        controlUrl = device.avTransportControlUrl,
        serviceType = DlnaDiscoveryClient.AV_TRANSPORT_SERVICE_TYPE,
        action = "GetPositionInfo",
        soapBody = buildSoapEnvelope(
            serviceType = DlnaDiscoveryClient.AV_TRANSPORT_SERVICE_TYPE,
            action = "GetPositionInfo",
            params = listOf("InstanceID" to "0"),
        ),
    ).map { xml -> parsePositionInfoXml(xml) }

    suspend fun getTransportState(device: DlnaDevice): Result<DlnaTransportState> = sendSoapAction(
        controlUrl = device.avTransportControlUrl,
        serviceType = DlnaDiscoveryClient.AV_TRANSPORT_SERVICE_TYPE,
        action = "GetTransportInfo",
        soapBody = buildSoapEnvelope(
            serviceType = DlnaDiscoveryClient.AV_TRANSPORT_SERVICE_TYPE,
            action = "GetTransportInfo",
            params = listOf("InstanceID" to "0"),
        ),
    ).map { xml -> parseTransportStateXml(xml) }

    suspend fun getVolume(device: DlnaDevice): Result<Int> {
        val controlUrl = device.renderingControlUrl
            ?: return Result.failure(
                IllegalStateException("Device has no RenderingControl service"),
            )
        return sendSoapAction(
            controlUrl = controlUrl,
            serviceType = DlnaDiscoveryClient.RENDERING_CONTROL_SERVICE_TYPE,
            action = "GetVolume",
            soapBody = buildSoapEnvelope(
                serviceType = DlnaDiscoveryClient.RENDERING_CONTROL_SERVICE_TYPE,
                action = "GetVolume",
                params = listOf(
                    "InstanceID" to "0",
                    "Channel" to "Master",
                ),
            ),
        ).map { xml ->
            extractTag(
                xml,
                "CurrentVolume",
            )?.toIntOrNull()?.coerceIn(
                0,
                100,
            ) ?: 50
        }
    }

    suspend fun setVolume(device: DlnaDevice, volume: Int): Result<Unit> {
        val controlUrl = device.renderingControlUrl
            ?: return Result.failure(
                IllegalStateException("Device has no RenderingControl service"),
            )
        val clamped = volume.coerceIn(
            0,
            100,
        )
        return sendSoapAction(
            controlUrl = controlUrl,
            serviceType = DlnaDiscoveryClient.RENDERING_CONTROL_SERVICE_TYPE,
            action = "SetVolume",
            soapBody = buildSoapEnvelope(
                serviceType = DlnaDiscoveryClient.RENDERING_CONTROL_SERVICE_TYPE,
                action = "SetVolume",
                params = listOf(
                    "InstanceID" to "0",
                    "Channel" to "Master",
                    "DesiredVolume" to clamped.toString(),
                ),
            ),
        ).map { Unit }
    }

    private suspend fun sendSoapAction(
        controlUrl: String,
        serviceType: String,
        action: String,
        soapBody: String,
    ): Result<String> = withContext(ioDispatcher) {
        runCatching {
            val request = Request.Builder()
                .url(controlUrl)
                .header(
                    "SOAPACTION",
                    "\"$serviceType#$action\"",
                )
                .post(soapBody.toRequestBody(SOAP_MEDIA_TYPE))
                .build()
            okHttpClient.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IllegalStateException("DLNA $action failed: HTTP ${response.code}")
                }
                text
            }
        }
    }

    companion object {
        private val SOAP_MEDIA_TYPE = "text/xml; charset=\"utf-8\"".toMediaType()

        fun buildSoapEnvelope(
            serviceType: String,
            action: String,
            params: List<Pair<String, String>>,
        ): String = buildString {
            append("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
            append("<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" ")
            append("s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">")
            append("<s:Body>")
            append("<u:$action xmlns:u=\"$serviceType\">")
            params.forEach { (key, value) ->
                append("<$key>$value</$key>")
            }
            append("</u:$action>")
            append("</s:Body>")
            append("</s:Envelope>")
        }

        fun buildDidlLiteMetadata(title: String, streamUrl: String, mimeType: String): String {
            val safeTitle = escapeXml(title.ifBlank { "Next Player Video" })
            val safeUrl = escapeXml(streamUrl)
            val safeMime = escapeXml(mimeType)
            return buildString {
                append("<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" ")
                append("xmlns:dc=\"http://purl.org/dc/elements/1.1/\" ")
                append("xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">")
                append("<item id=\"0\" parentID=\"-1\" restricted=\"1\">")
                append("<dc:title>$safeTitle</dc:title>")
                append("<upnp:class>object.item.videoItem</upnp:class>")
                append("<res protocolInfo=\"http-get:*:$safeMime:*\">$safeUrl</res>")
                append("</item>")
                append("</DIDL-Lite>")
            }
        }

        fun formatDlnaTime(millis: Long): String {
            val totalSeconds = (millis.coerceAtLeast(0L) / 1000L)
            val hours = totalSeconds / 3600L
            val minutes = (totalSeconds % 3600L) / 60L
            val seconds = totalSeconds % 60L
            return String.format(
                Locale.US,
                "%02d:%02d:%02d",
                hours,
                minutes,
                seconds,
            )
        }

        fun parseDlnaTime(raw: String?): Long {
            if (raw.isNullOrBlank() || raw.equals(
                    "NOT_IMPLEMENTED",
                    ignoreCase = true,
                )
            ) {
                return 0L
            }
            val parts = raw.substringBefore('.').split(':')
            if (parts.size != 3) return 0L
            val hours = parts[0].toLongOrNull() ?: return 0L
            val minutes = parts[1].toLongOrNull() ?: return 0L
            val seconds = parts[2].toLongOrNull() ?: return 0L
            return ((hours * 3600L) + (minutes * 60L) + seconds) * 1000L
        }

        fun parsePositionInfoXml(xml: String): DlnaPositionInfo = DlnaPositionInfo(
            positionMs = parseDlnaTime(
                extractTag(
                    xml,
                    "RelTime",
                ),
            ),
            durationMs = parseDlnaTime(
                extractTag(
                    xml,
                    "TrackDuration",
                ),
            ),
        )

        fun parseTransportStateXml(xml: String): DlnaTransportState = when (
            extractTag(
                xml,
                "CurrentTransportState",
            )?.uppercase(Locale.US)
        ) {
            "PLAYING" -> DlnaTransportState.PLAYING
            "PAUSED_PLAYBACK" -> DlnaTransportState.PAUSED
            "STOPPED" -> DlnaTransportState.STOPPED
            "TRANSITIONING" -> DlnaTransportState.TRANSITIONING
            else -> DlnaTransportState.UNKNOWN
        }

        fun escapeXml(input: String): String = input
            .replace(
                "&",
                "&amp;",
            )
            .replace(
                "<",
                "&lt;",
            )
            .replace(
                ">",
                "&gt;",
            )
            .replace(
                "\"",
                "&quot;",
            )
            .replace(
                "'",
                "&apos;",
            )

        private fun extractTag(xml: String, tagName: String): String? {
            val regex =
                Regex("(?is)<(?:[a-z0-9_-]+:)?$tagName\\b[^>]*>(.*?)</(?:[a-z0-9_-]+:)?$tagName>")
            return regex.find(xml)?.groupValues?.getOrNull(1)?.trim()
        }
    }
}
