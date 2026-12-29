package dev.anilbeesetti.nextplayer.core.media.cast

import android.content.Context
import android.net.Uri
import android.net.wifi.WifiManager
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import dev.anilbeesetti.nextplayer.core.common.Logger
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class CastMediaItem(val uri: Uri, val title: String, val mimeType: String? = null)

data class CastServerEndpoints(
    val host: String,
    val port: Int,
    val token: String,
    val watchUrl: String,
    val streamUrl: String,
    val mimeType: String,
)

/**
 * Lightweight HTTP/1.1 LAN media streaming server built on top of Media3's [DataSource.Factory].
 *
 * Reuses Next Player's [dev.anilbeesetti.nextplayer.core.media.network.datasource.NextDataSourceFactory]
 * so local storage (`content://` / `file://`), Vault files, and network shares (SMB/WebDAV/FTP/SFTP)
 * all stream with full HTTP 206 Partial Content (`Range`) seeking and per-session token protection.
 */
@UnstableApi
class LocalMediaHttpServer(
    private val dataSourceFactory: DataSource.Factory,
    private val context: Context? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val lanAddressProvider: () -> String? = {
        LanAddressResolver.findLocalIpv4Address(context)
    },
) {
    private var serverSocket: ServerSocket? = null
    private var serverScope: CoroutineScope? = null
    private var acceptJob: Job? = null
    private var wifiLock: WifiManager.WifiLock? = null

    @Volatile
    private var activeMedia: CastMediaItem? = null

    @Volatile
    private var activeToken: String = ""

    @Volatile
    private var activeEndpoints: CastServerEndpoints? = null

    fun currentEndpoints(): CastServerEndpoints? = activeEndpoints

    @Synchronized
    fun start(media: CastMediaItem): CastServerEndpoints {
        val host = lanAddressProvider()
            ?: throw IllegalStateException("No active LAN / Wi-Fi IPv4 address available")

        activeMedia = media

        val existingSocket = serverSocket
        val existingToken = activeToken
        if (existingSocket != null && !existingSocket.isClosed && existingToken.isNotBlank()) {
            val endpoints = buildEndpoints(
                host,
                existingSocket.localPort,
                existingToken,
                media,
            )
            activeEndpoints = endpoints
            return endpoints
        }

        stop()

        val token = generateSessionToken()
        val socket = openServerSocket()
        val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

        acquireWifiLock()
        serverSocket = socket
        serverScope = scope
        activeToken = token
        activeMedia = media

        val endpoints = buildEndpoints(
            host,
            socket.localPort,
            token,
            media,
        )
        activeEndpoints = endpoints

        acceptJob = scope.launch {
            while (isActive && !socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                launch {
                    handleClient(client)
                }
            }
        }
        return endpoints
    }

    @Synchronized
    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        serverScope?.cancel()
        serverScope = null
        activeMedia = null
        activeToken = ""
        activeEndpoints = null
        releaseWifiLock()
    }

    private fun openServerSocket(): ServerSocket {
        val bindAddr = InetAddress.getByName("0.0.0.0")
        return runCatching {
            ServerSocket().apply {
                reuseAddress = true
                bind(
                    java.net.InetSocketAddress(
                        bindAddr,
                        PREFERRED_PORT,
                    ),
                    16,
                )
            }
        }.getOrElse {
            ServerSocket().apply {
                reuseAddress = true
                bind(
                    java.net.InetSocketAddress(
                        bindAddr,
                        0,
                    ),
                    16,
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun acquireWifiLock() {
        val appContext = context?.applicationContext ?: return
        if (wifiLock?.isHeld == true) return
        runCatching {
            val wm = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            wifiLock = wm?.createWifiLock(
                WifiManager.WIFI_MODE_FULL_HIGH_PERF,
                "NextPlayerCastWifiLock",
            )?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }
    }

    private fun releaseWifiLock() {
        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
        wifiLock = null
    }

    private fun handleClient(socket: Socket) {
        socket.use { client ->
            client.soTimeout = CLIENT_SO_TIMEOUT_MS
            val input = BufferedInputStream(client.getInputStream())
            val output = BufferedOutputStream(client.getOutputStream())

            val requestLine = readLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) {
                writeSimpleResponse(
                    output,
                    400,
                    "Bad Request",
                    "Malformed HTTP request",
                )
                return
            }
            val method = parts[0].uppercase()
            val rawTarget = parts[1]

            val headers = mutableMapOf<String, String>()
            var headerCount = 0
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                if (++headerCount > MAX_HEADER_COUNT) {
                    writeSimpleResponse(
                        output,
                        431,
                        "Request Header Fields Too Large",
                        "Too many headers",
                    )
                    return
                }
                val colon = line.indexOf(':')
                if (colon > 0) {
                    val key = line.substring(
                        0,
                        colon,
                    ).trim().lowercase()
                    val value = line.substring(colon + 1).trim()
                    headers[key] = value
                }
            }

            if (method != "GET" && method != "HEAD") {
                writeSimpleResponse(
                    output,
                    405,
                    "Method Not Allowed",
                    "Only GET and HEAD are supported",
                )
                return
            }

            val path = rawTarget.substringBefore('?')
            val queryParams = parseQueryParams(
                rawTarget.substringAfter(
                    '?',
                    "",
                ),
            )
            val providedToken = queryParams["t"].orEmpty()
            val expectedToken = activeToken
            if (expectedToken.isBlank() ||
                !MessageDigest.isEqual(
                    expectedToken.toByteArray(Charsets.UTF_8),
                    providedToken.toByteArray(Charsets.UTF_8),
                )
            ) {
                writeSimpleResponse(
                    output,
                    403,
                    "Forbidden",
                    "Invalid or expired cast token",
                )
                return
            }

            val media = activeMedia
            val endpoints = activeEndpoints
            if (media == null || endpoints == null) {
                writeSimpleResponse(
                    output,
                    404,
                    "Not Found",
                    "No active cast media",
                )
                return
            }

            when {
                path == "/watch" -> {
                    val htmlBytes = WebCastPageRenderer.render(
                        title = media.title,
                        streamUrl = endpoints.streamUrl,
                    ).toByteArray(Charsets.UTF_8)
                    val headerBytes = buildString {
                        append("HTTP/1.1 200 OK\r\n")
                        append("Content-Type: text/html; charset=utf-8\r\n")
                        append("Content-Length: ${htmlBytes.size}\r\n")
                        append("Cache-Control: no-store\r\n")
                        append("Connection: close\r\n\r\n")
                    }.toByteArray(Charsets.US_ASCII)
                    output.write(headerBytes)
                    if (method != "HEAD") {
                        output.write(htmlBytes)
                    }
                    output.flush()
                }

                path.startsWith("/stream") -> {
                    serveMediaStream(
                        method = method,
                        media = media,
                        mimeType = endpoints.mimeType,
                        rangeHeader = headers["range"],
                        output = output,
                    )
                }

                else -> {
                    writeSimpleResponse(
                        output,
                        404,
                        "Not Found",
                        "Unknown cast route",
                    )
                }
            }
        }
    }

    private fun serveMediaStream(
        method: String,
        media: CastMediaItem,
        mimeType: String,
        rangeHeader: String?,
        output: OutputStream,
    ) {
        val initialSource = dataSourceFactory.createDataSource()
        var initialSourceOwned = true
        try {
            val totalLength = try {
                initialSource.open(DataSpec(media.uri))
            } catch (e: Exception) {
                Logger.logError(
                    TAG,
                    "Failed to open media for cast: ${e.message}",
                )
                writeSimpleResponse(
                    output,
                    500,
                    "Internal Server Error",
                    "Unable to open media source",
                )
                return
            }

            val hasKnownLength = totalLength != C.LENGTH_UNSET.toLong() && totalLength >= 0L
            val byteRange = if (hasKnownLength && !rangeHeader.isNullOrBlank()) {
                parseByteRange(
                    rangeHeader,
                    totalLength,
                )
            } else {
                null
            }

            if (!rangeHeader.isNullOrBlank() && hasKnownLength && byteRange == null) {
                val response = buildString {
                    append("HTTP/1.1 416 Range Not Satisfiable\r\n")
                    append("Content-Range: bytes */$totalLength\r\n")
                    append("Connection: close\r\n\r\n")
                }.toByteArray(Charsets.US_ASCII)
                output.write(response)
                output.flush()
                return
            }

            val startOffset = byteRange?.first ?: 0L
            val endOffset = byteRange?.last
                ?: if (hasKnownLength) (totalLength - 1L).coerceAtLeast(0L) else -1L
            val contentLength = if (hasKnownLength) {
                (endOffset - startOffset + 1L).coerceAtLeast(0L)
            } else {
                C.LENGTH_UNSET.toLong()
            }

            val responseHeader = buildString {
                if (byteRange != null) {
                    append("HTTP/1.1 206 Partial Content\r\n")
                    append("Content-Range: bytes $startOffset-$endOffset/$totalLength\r\n")
                } else {
                    append("HTTP/1.1 200 OK\r\n")
                }
                append("Content-Type: $mimeType\r\n")
                if (hasKnownLength) {
                    append("Accept-Ranges: bytes\r\n")
                    append("Content-Length: $contentLength\r\n")
                }
                append("transferMode.dlna.org: Streaming\r\n")
                append(
                    "contentFeatures.dlna.org: DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000\r\n",
                )
                append("Connection: close\r\n\r\n")
            }.toByteArray(Charsets.US_ASCII)

            output.write(responseHeader)
            output.flush()

            if (method == "HEAD") return

            // Reuse the already-opened DataSource when streaming from byte 0 (avoids double SMB/WebDAV open).
            val streamSource = if (startOffset == 0L) {
                initialSourceOwned = false
                initialSource
            } else {
                runCatching { initialSource.close() }
                initialSourceOwned = false
                dataSourceFactory.createDataSource().also { source ->
                    val specLength = if (contentLength >=
                        0L
                    ) {
                        contentLength
                    } else {
                        C.LENGTH_UNSET.toLong()
                    }
                    source.open(
                        DataSpec(
                            media.uri,
                            startOffset,
                            specLength,
                        ),
                    )
                }
            }

            try {
                val buffer = ByteArray(STREAM_BUFFER_SIZE)
                var remaining = if (contentLength >= 0L) contentLength else Long.MAX_VALUE
                while (remaining > 0L) {
                    val toRead = minOf(
                        buffer.size.toLong(),
                        remaining,
                    ).toInt()
                    val read = streamSource.read(
                        buffer,
                        0,
                        toRead,
                    )
                    if (read == C.RESULT_END_OF_INPUT || read <= 0) break
                    output.write(
                        buffer,
                        0,
                        read,
                    )
                    if (remaining != Long.MAX_VALUE) {
                        remaining -= read
                    }
                }
                output.flush()
            } catch (_: Exception) {
                // Client disconnected (common when TV/browser seeks and cancels prior HTTP range).
            } finally {
                runCatching { streamSource.close() }
            }
        } finally {
            if (initialSourceOwned) {
                runCatching { initialSource.close() }
            }
        }
    }

    private fun buildEndpoints(
        host: String,
        port: Int,
        token: String,
        media: CastMediaItem,
    ): CastServerEndpoints {
        val mimeType = media.mimeType?.takeIf { it.isNotBlank() }
            ?: inferMimeType(media.title.ifBlank { media.uri.lastPathSegment.orEmpty() })
        val extension = inferExtension(
            media.title.ifBlank { media.uri.lastPathSegment.orEmpty() },
            mimeType,
        )
        val encodedName = URLEncoder.encode(
            "video.$extension",
            "UTF-8",
        )
        return CastServerEndpoints(
            host = host,
            port = port,
            token = token,
            watchUrl = "http://$host:$port/watch?t=$token",
            streamUrl = "http://$host:$port/stream/$encodedName?t=$token",
            mimeType = mimeType,
        )
    }

    private fun writeSimpleResponse(
        output: OutputStream,
        code: Int,
        reason: String,
        body: String,
    ) {
        val bodyBytes = body.toByteArray(Charsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 $code $reason\r\n")
            append("Content-Type: text/plain; charset=utf-8\r\n")
            append("Content-Length: ${bodyBytes.size}\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(Charsets.US_ASCII)
        output.write(headers)
        output.write(bodyBytes)
        output.flush()
    }

    private fun readLine(input: BufferedInputStream): String? {
        val sb = StringBuilder()
        var prev = -1
        while (sb.length < MAX_HEADER_LINE_LENGTH) {
            val b = input.read()
            if (b == -1) {
                return if (sb.isEmpty()) null else sb.toString()
            }
            if (b == '\n'.code) {
                if (prev == '\r'.code && sb.isNotEmpty()) {
                    sb.setLength(sb.length - 1)
                }
                return sb.toString()
            }
            sb.append(b.toChar())
            prev = b
        }
        return sb.toString()
    }

    companion object {
        private const val TAG = "LocalMediaHttpServer"
        private const val PREFERRED_PORT = 8989
        private const val CLIENT_SO_TIMEOUT_MS = 15_000
        private const val STREAM_BUFFER_SIZE = 64 * 1024
        private const val MAX_HEADER_LINE_LENGTH = 8 * 1024
        private const val MAX_HEADER_COUNT = 64

        fun generateSessionToken(): String {
            val bytes = ByteArray(16)
            SecureRandom().nextBytes(bytes)
            return bytes.joinToString("") { "%02x".format(it) }
        }

        fun parseQueryParams(query: String): Map<String, String> {
            if (query.isBlank()) return emptyMap()
            return query.split('&')
                .mapNotNull { part ->
                    val idx = part.indexOf('=')
                    if (idx <= 0) return@mapNotNull null
                    val key = URLDecoder.decode(
                        part.substring(
                            0,
                            idx,
                        ),
                        "UTF-8",
                    )
                    val value = URLDecoder.decode(
                        part.substring(idx + 1),
                        "UTF-8",
                    )
                    key to value
                }
                .toMap()
        }

        /**
         * Parses a single HTTP `Range: bytes=start-end` header against [totalLength].
         * Returns `null` if malformed or out of bounds.
         */
        fun parseByteRange(rangeHeader: String, totalLength: Long): LongRange? {
            if (totalLength <= 0L) return null
            val trimmed = rangeHeader.trim()
            if (!trimmed.startsWith(
                    "bytes=",
                    ignoreCase = true,
                )
            ) {
                return null
            }
            val spec = trimmed.substring(6).substringBefore(',').trim()
            val dash = spec.indexOf('-')
            if (dash < 0) return null

            val startPart = spec.substring(
                0,
                dash,
            ).trim()
            val endPart = spec.substring(dash + 1).trim()

            return if (startPart.isEmpty()) {
                val suffixLength = endPart.toLongOrNull() ?: return null
                if (suffixLength <= 0L) return null
                val start = (totalLength - suffixLength).coerceAtLeast(0L)
                start..(totalLength - 1L)
            } else {
                val start = startPart.toLongOrNull() ?: return null
                if (start < 0L || start >= totalLength) return null
                val end = if (endPart.isEmpty()) {
                    totalLength - 1L
                } else {
                    (endPart.toLongOrNull() ?: return null).coerceAtMost(totalLength - 1L)
                }
                if (end < start) return null
                start..end
            }
        }

        fun inferMimeType(name: String): String = when (
            name.substringAfterLast(
                '.',
                "",
            ).lowercase()
        ) {
            "mp4", "m4v" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "mov" -> "video/quicktime"
            "avi" -> "video/x-msvideo"
            "ts", "m2ts" -> "video/mp2t"
            "flv" -> "video/x-flv"
            "wmv" -> "video/x-ms-wmv"
            "3gp" -> "video/3gpp"
            else -> "video/mp4"
        }

        private fun inferExtension(name: String, mimeType: String): String {
            val ext = name.substringAfterLast(
                '.',
                "",
            ).lowercase()
            if (ext.matches(Regex("[a-z0-9]{2,5}"))) return ext
            return when (mimeType) {
                "video/x-matroska" -> "mkv"
                "video/webm" -> "webm"
                "video/quicktime" -> "mov"
                else -> "mp4"
            }
        }
    }
}
