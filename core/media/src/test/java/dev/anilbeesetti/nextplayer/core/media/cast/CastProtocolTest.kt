package dev.anilbeesetti.nextplayer.core.media.cast

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@UnstableApi
@RunWith(RobolectricTestRunner::class)
class CastProtocolTest {

    @Test
    fun parseByteRangeHandlesStandardSuffixAndInvalidRanges() {
        assertEquals(
            0L..99L,
            LocalMediaHttpServer.parseByteRange(
                "bytes=0-99",
                1000L,
            ),
        )
        assertEquals(
            500L..999L,
            LocalMediaHttpServer.parseByteRange(
                "bytes=500-",
                1000L,
            ),
        )
        assertEquals(
            900L..999L,
            LocalMediaHttpServer.parseByteRange(
                "bytes=-100",
                1000L,
            ),
        )
        assertEquals(
            0L..999L,
            LocalMediaHttpServer.parseByteRange(
                "bytes=0-5000",
                1000L,
            ),
        )
        assertNull(
            LocalMediaHttpServer.parseByteRange(
                "bytes=1000-1050",
                1000L,
            ),
        )
        assertNull(
            LocalMediaHttpServer.parseByteRange(
                "bytes=200-100",
                1000L,
            ),
        )
        assertNull(
            LocalMediaHttpServer.parseByteRange(
                "items=0-10",
                1000L,
            ),
        )
    }

    @Test
    fun localMediaHttpServerEnforcesTokenAndServes206ByteRanges() {
        val payload = "0123456789ABCDEF".toByteArray(Charsets.UTF_8)
        val server = LocalMediaHttpServer(
            dataSourceFactory = DataSource.Factory { ByteArrayDataSource(payload) },
            lanAddressProvider = { "127.0.0.1" },
        )
        val client = OkHttpClient()

        try {
            val endpoints = server.start(
                CastMediaItem(
                    uri = Uri.parse("content://media/video/1"),
                    title = "Sample Clip.mp4",
                    mimeType = "video/mp4",
                ),
            )

            // Wrong token must return 403 Forbidden
            client.newCall(
                Request.Builder().url(
                    "http://127.0.0.1:${endpoints.port}/stream/video.mp4?t=wrong",
                ).build(),
            ).execute().use { resp ->
                assertEquals(
                    403,
                    resp.code,
                )
            }

            // Watch page returns HTML with desktop player links
            client.newCall(
                Request.Builder().url(endpoints.watchUrl).build(),
            ).execute().use { resp ->
                assertEquals(
                    200,
                    resp.code,
                )
                val html = resp.body?.string().orEmpty()
                assertTrue(html.contains("Sample Clip.mp4"))
                assertTrue(html.contains("potplayer://"))
                assertTrue(html.contains("vlc://"))
            }

            // Range request returns 206 Partial Content with exact slice
            client.newCall(
                Request.Builder()
                    .url(endpoints.streamUrl)
                    .header(
                        "Range",
                        "bytes=2-5",
                    )
                    .build(),
            ).execute().use { resp ->
                assertEquals(
                    206,
                    resp.code,
                )
                assertEquals(
                    "bytes 2-5/16",
                    resp.header("Content-Range"),
                )
                assertArrayEquals(
                    "2345".toByteArray(Charsets.UTF_8),
                    resp.body?.bytes(),
                )
            }

            // HEAD request returns headers with empty body
            client.newCall(
                Request.Builder().url(endpoints.streamUrl).head().build(),
            ).execute().use { resp ->
                assertEquals(
                    200,
                    resp.code,
                )
                assertEquals(
                    "16",
                    resp.header("Content-Length"),
                )
                assertEquals(
                    "bytes",
                    resp.header("Accept-Ranges"),
                )
            }
        } finally {
            server.stop()
        }
    }

    @Test
    fun dlnaDiscoveryParsesLocationAndDeviceXml() {
        val ssdp = """
            HTTP/1.1 200 OK
            CACHE-CONTROL: max-age=1800
            LOCATION: http://192.168.1.55:49152/description.xml
            ST: urn:schemas-upnp-org:service:AVTransport:1
        """.trimIndent()
        assertEquals(
            "http://192.168.1.55:49152/description.xml",
            DlnaDiscoveryClient.extractLocationHeader(ssdp),
        )

        val xml = """
            <root xmlns="urn:schemas-upnp-org:device-1-0">
              <device>
                <friendlyName>Living Room TV</friendlyName>
                <manufacturer>Sony</manufacturer>
                <UDN>uuid:tv-1234</UDN>
                <serviceList>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
                    <controlURL>/upnp/control/AVTransport</controlURL>
                  </service>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
                    <controlURL>/upnp/control/RenderingControl</controlURL>
                  </service>
                </serviceList>
              </device>
            </root>
        """.trimIndent()

        val device = DlnaDiscoveryClient.parseDeviceXml(
            locationUrl = "http://192.168.1.55:49152/description.xml",
            xml = xml,
        )
        assertNotNull(device)
        assertEquals(
            "Living Room TV",
            device!!.friendlyName,
        )
        assertEquals(
            "Sony",
            device.manufacturer,
        )
        assertEquals(
            "http://192.168.1.55:49152/upnp/control/AVTransport",
            device.avTransportControlUrl,
        )
        assertEquals(
            "http://192.168.1.55:49152/upnp/control/RenderingControl",
            device.renderingControlUrl,
        )
    }

    @Test
    fun dlnaControllerFormatsAndParsesTimeAndResponses() {
        assertEquals(
            "01:02:03",
            DlnaController.formatDlnaTime(3_723_000L),
        )
        assertEquals(
            3_723_000L,
            DlnaController.parseDlnaTime("01:02:03"),
        )

        val didl = DlnaController.buildDidlLiteMetadata(
            title = "A & B <Demo>",
            streamUrl = "http://192.168.1.10:8989/stream/v.mp4?t=abc",
            mimeType = "video/mp4",
        )
        assertTrue(didl.contains("A &amp; B &lt;Demo&gt;"))

        val posXml = """
            <u:GetPositionInfoResponse>
              <TrackDuration>00:45:10</TrackDuration>
              <RelTime>00:12:30</RelTime>
            </u:GetPositionInfoResponse>
        """.trimIndent()
        val pos = DlnaController.parsePositionInfoXml(posXml)
        assertEquals(
            750_000L,
            pos.positionMs,
        )
        assertEquals(
            2_710_000L,
            pos.durationMs,
        )

        val stateXml = "<CurrentTransportState>PAUSED_PLAYBACK</CurrentTransportState>"
        assertEquals(
            DlnaTransportState.PAUSED,
            DlnaController.parseTransportStateXml(stateXml),
        )
    }

    private class ByteArrayDataSource(private val data: ByteArray) : BaseDataSource(false) {
        private var readPosition = 0
        private var bytesRemaining = 0

        override fun open(dataSpec: DataSpec): Long {
            readPosition = dataSpec.position.toInt()
            bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                minOf(
                    dataSpec.length.toInt(),
                    data.size - readPosition,
                )
            } else {
                data.size - readPosition
            }
            return bytesRemaining.toLong()
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (bytesRemaining <= 0) return C.RESULT_END_OF_INPUT
            val toCopy = minOf(
                length,
                bytesRemaining,
            )
            System.arraycopy(
                data,
                readPosition,
                buffer,
                offset,
                toCopy,
            )
            readPosition += toCopy
            bytesRemaining -= toCopy
            return toCopy
        }

        override fun getUri(): Uri? = null

        override fun close() = Unit
    }
}
