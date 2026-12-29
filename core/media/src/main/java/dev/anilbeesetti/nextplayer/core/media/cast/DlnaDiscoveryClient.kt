package dev.anilbeesetti.nextplayer.core.media.cast

import android.content.Context
import android.net.wifi.WifiManager
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Discovers DLNA / UPnP MediaRenderer devices (`AVTransport:1`) on the local Wi-Fi network
 * via UDP SSDP multicast and parses their device description XML.
 */
class DlnaDiscoveryClient(
    private val context: Context? = null,
    private val okHttpClient: OkHttpClient = defaultOkHttpClient(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    suspend fun discover(timeoutMs: Long = DEFAULT_SCAN_TIMEOUT_MS): List<DlnaDevice> =
        withContext(ioDispatcher) {
            val multicastLock = acquireMulticastLock()
            try {
                val locations = sendSsdpSearch(timeoutMs)
                coroutineScope {
                    locations.map { location ->
                        async { fetchDeviceDescription(location) }
                    }.awaitAll()
                        .filterNotNull()
                        .distinctBy { it.udn.ifBlank { it.avTransportControlUrl } }
                        .sortedBy { it.friendlyName.lowercase() }
                }
            } finally {
                runCatching { multicastLock?.release() }
            }
        }

    private fun sendSsdpSearch(timeoutMs: Long): Set<String> {
        val locations = linkedSetOf<String>()
        val searchTargets = listOf(
            AV_TRANSPORT_SERVICE_TYPE,
            MEDIA_RENDERER_DEVICE_TYPE,
        )

        DatagramSocket().use { socket ->
            socket.soTimeout = 400
            val group = InetAddress.getByName(SSDP_MULTICAST_HOST)

            // Send M-SEARCH for both AVTransport:1 and MediaRenderer:1 to maximize compatibility
            // across domestic smart TVs (Xiaomi, Hisense, TCL, Dangbei, Lebo, Kodi, etc.).
            for (target in searchTargets) {
                val payload = buildString {
                    append("M-SEARCH * HTTP/1.1\r\n")
                    append("HOST: $SSDP_MULTICAST_HOST:$SSDP_PORT\r\n")
                    append("MAN: \"ssdp:discover\"\r\n")
                    append("MX: 2\r\n")
                    append("ST: $target\r\n")
                    append("\r\n")
                }.toByteArray(Charsets.US_ASCII)
                val packet = DatagramPacket(
                    payload,
                    payload.size,
                    group,
                    SSDP_PORT,
                )
                repeat(2) {
                    runCatching { socket.send(packet) }
                }
            }

            val deadline = System.currentTimeMillis() + timeoutMs
            val receiveBuffer = ByteArray(4096)
            while (System.currentTimeMillis() < deadline) {
                val responsePacket = DatagramPacket(
                    receiveBuffer,
                    receiveBuffer.size,
                )
                try {
                    socket.receive(responsePacket)
                    val text = String(
                        responsePacket.data,
                        0,
                        responsePacket.length,
                        Charsets.UTF_8,
                    )
                    extractLocationHeader(text)?.let { locations.add(it) }
                } catch (_: SocketTimeoutException) {
                    // Continue until deadline.
                } catch (_: Exception) {
                    break
                }
            }
        }
        return locations
    }

    private fun fetchDeviceDescription(locationUrl: String): DlnaDevice? {
        val xml = runCatching {
            val request = Request.Builder().url(locationUrl).get().build()
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                response.body?.string()
            }
        }.getOrNull() ?: return null

        return parseDeviceXml(
            locationUrl = locationUrl,
            xml = xml,
        )
    }

    private fun acquireMulticastLock(): WifiManager.MulticastLock? {
        val appContext = context?.applicationContext ?: return null
        return runCatching {
            val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            wifiManager?.createMulticastLock("NextPlayerDlnaScan")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()
    }

    companion object {
        private const val SSDP_MULTICAST_HOST = "239.255.255.250"
        private const val SSDP_PORT = 1900
        private const val DEFAULT_SCAN_TIMEOUT_MS = 2500L
        const val AV_TRANSPORT_SERVICE_TYPE = "urn:schemas-upnp-org:service:AVTransport:1"
        const val MEDIA_RENDERER_DEVICE_TYPE = "urn:schemas-upnp-org:device:MediaRenderer:1"
        const val RENDERING_CONTROL_SERVICE_TYPE = "urn:schemas-upnp-org:service:RenderingControl:1"

        private val LOCATION_REGEX = Regex("(?im)^LOCATION:\\s*(\\S+)")
        private val SERVICE_BLOCK_REGEX = Regex("(?is)<service\\b[^>]*>(.*?)</service>")

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(
                4,
                TimeUnit.SECONDS,
            )
            .readTimeout(
                6,
                TimeUnit.SECONDS,
            )
            .writeTimeout(
                4,
                TimeUnit.SECONDS,
            )
            .build()

        fun extractLocationHeader(ssdpResponse: String): String? =
            LOCATION_REGEX.find(ssdpResponse)?.groupValues?.getOrNull(1)?.trim()

        fun parseDeviceXml(locationUrl: String, xml: String): DlnaDevice? {
            val urlBase = extractTagValue(
                xml,
                "URLBase",
            )?.takeIf { it.isNotBlank() } ?: locationUrl
            var avTransportUrl: String? = null
            var renderingControlUrl: String? = null

            for (match in SERVICE_BLOCK_REGEX.findAll(xml)) {
                val block = match.groupValues[1]
                val serviceType = extractTagValue(
                    block,
                    "serviceType",
                ) ?: continue
                val controlUrl = extractTagValue(
                    block,
                    "controlURL",
                ) ?: continue
                val resolved = resolveUrl(
                    urlBase,
                    controlUrl,
                ) ?: continue

                if (serviceType.contains(
                        "AVTransport",
                        ignoreCase = true,
                    ) &&
                    avTransportUrl == null
                ) {
                    avTransportUrl = resolved
                } else if (
                    serviceType.contains(
                        "RenderingControl",
                        ignoreCase = true,
                    ) &&
                    renderingControlUrl == null
                ) {
                    renderingControlUrl = resolved
                }
            }

            val controlUrl = avTransportUrl ?: return null
            val friendlyName = extractTagValue(
                xml,
                "friendlyName",
            )
                ?.takeIf { it.isNotBlank() }
                ?: runCatching { URI(locationUrl).host }.getOrNull()
                ?: "DLNA TV"
            val manufacturer = extractTagValue(
                xml,
                "manufacturer",
            ).orEmpty()
            val udn = extractTagValue(
                xml,
                "UDN",
            ).orEmpty()

            return DlnaDevice(
                udn = udn,
                friendlyName = unescapeXml(friendlyName),
                manufacturer = unescapeXml(manufacturer),
                locationUrl = locationUrl,
                avTransportControlUrl = controlUrl,
                renderingControlUrl = renderingControlUrl,
            )
        }

        private fun extractTagValue(xml: String, tagName: String): String? {
            val regex =
                Regex("(?is)<(?:[a-z0-9_-]+:)?$tagName\\b[^>]*>(.*?)</(?:[a-z0-9_-]+:)?$tagName>")
            return regex.find(xml)?.groupValues?.getOrNull(1)?.trim()
        }

        private fun resolveUrl(baseUrl: String, relativeOrAbsolute: String): String? =
            runCatching { URI(baseUrl).resolve(relativeOrAbsolute.trim()).toString() }.getOrNull()

        private fun unescapeXml(input: String): String = input
            .replace(
                "&amp;",
                "&",
            )
            .replace(
                "&lt;",
                "<",
            )
            .replace(
                "&gt;",
                ">",
            )
            .replace(
                "&quot;",
                "\"",
            )
            .replace(
                "&apos;",
                "'",
            )
    }
}
