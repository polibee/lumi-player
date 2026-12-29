package dev.anilbeesetti.nextplayer.core.media.subtitle

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Base64
import dev.anilbeesetti.nextplayer.core.common.di.DiQualifiers
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.koin.core.annotation.Named
import org.koin.core.annotation.Single

data class ExtractedAudioChunk(val file: File, val offsetMs: Long)

/**
 * Extracts and decodes the primary audio track of a local video into 16kHz mono 16-bit PCM WAV
 * chunks (max 2 minutes / ~3.8 MB per chunk) using Android's native [MediaExtractor] and
 * [MediaCodec] — zero FFmpeg binary bloat. Chunks are kept short on purpose: slow mobile uplinks
 * and remote proxies (e.g. Cloudflare Tunnel's 100s request limit) make multi-megabyte uploads
 * fail far more often than short ones.
 */
@Single
class AudioChunkExtractor(
    private val context: Context,
    @Named(DiQualifiers.IO_DISPATCHER) private val ioDispatcher: CoroutineDispatcher,
) {
    suspend fun extractChunks(
        videoUri: Uri,
        chunkDurationMs: Long = DEFAULT_CHUNK_DURATION_MS,
        onChunkProgress: (completedChunks: Int, estimatedTotalChunks: Int) -> Unit = { _, _ -> },
    ): List<ExtractedAudioChunk> = withContext(ioDispatcher) {
        val tempDir = File(
            context.cacheDir,
            TEMP_DIR_NAME,
        ).apply { mkdirs() }
        val extractor = MediaExtractor()
        val createdChunks = mutableListOf<ExtractedAudioChunk>()
        var codec: MediaCodec? = null

        try {
            val scheme = videoUri.scheme.orEmpty()
            if (scheme.equals(
                    "http",
                    ignoreCase = true,
                ) ||
                scheme.equals(
                    "https",
                    ignoreCase = true,
                )
            ) {
                val userInfo = videoUri.userInfo
                val headers = buildMap {
                    if (!userInfo.isNullOrBlank()) {
                        val encoded = Base64.encodeToString(
                            userInfo.toByteArray(Charsets.UTF_8),
                            Base64.NO_WRAP,
                        )
                        put(
                            "Authorization",
                            "Basic $encoded",
                        )
                    }
                }
                val cleanUrl = if (!userInfo.isNullOrBlank()) {
                    val hostPort = if (videoUri.port != -1) {
                        "${videoUri.host}:${videoUri.port}"
                    } else {
                        videoUri.host.orEmpty()
                    }
                    videoUri.buildUpon().encodedAuthority(hostPort).build().toString()
                } else {
                    videoUri.toString()
                }
                extractor.setDataSource(
                    cleanUrl,
                    headers,
                )
            } else {
                extractor.setDataSource(
                    context,
                    videoUri,
                    null,
                )
            }
            val audioTrackIndex = findAudioTrackIndex(extractor)
                ?: throw IllegalStateException("No audio track found in video")
            extractor.selectTrack(audioTrackIndex)

            val inputFormat = extractor.getTrackFormat(audioTrackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalStateException("Audio track MIME type is missing")
            val totalDurationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                0L
            }
            val estimatedChunks = if (totalDurationUs > 0L) {
                ((totalDurationUs / 1000L) / chunkDurationMs + 1L).toInt().coerceAtLeast(1)
            } else {
                1
            }

            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(
                    inputFormat,
                    null,
                    null,
                    0,
                )
                start()
            }

            var sourceSampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var sourceChannels = inputFormat.getInteger(
                MediaFormat.KEY_CHANNEL_COUNT,
            ).coerceAtLeast(1)
            val maxSamplesPerChunk = (TARGET_SAMPLE_RATE * (chunkDurationMs / 1000L)).toInt()

            var chunkIndex = 0
            var samplesInCurrentChunk = 0
            var totalTargetSamplesWritten = 0L
            var currentFile: File? = null
            var currentOut: BufferedOutputStream? = null

            fun openNextChunk() {
                val offsetMs = (totalTargetSamplesWritten * 1000L) / TARGET_SAMPLE_RATE
                val wavFile = File(
                    tempDir,
                    "asr_${System.currentTimeMillis()}_${chunkIndex++}.wav",
                )
                val out = BufferedOutputStream(
                    FileOutputStream(wavFile),
                    64 * 1024,
                )
                out.write(ByteArray(WAV_HEADER_BYTES))
                currentFile = wavFile
                currentOut = out
                samplesInCurrentChunk = 0
                createdChunks.add(
                    ExtractedAudioChunk(
                        file = wavFile,
                        offsetMs = offsetMs,
                    ),
                )
            }

            fun finalizeCurrentChunk() {
                val out = currentOut ?: return
                val file = currentFile ?: return
                out.flush()
                out.close()
                writeWavHeader(
                    file = file,
                    pcmDataBytes = samplesInCurrentChunk.toLong() * 2L,
                    sampleRate = TARGET_SAMPLE_RATE,
                )
                currentOut = null
                currentFile = null
                onChunkProgress(
                    createdChunks.size,
                    estimatedChunks.coerceAtLeast(createdChunks.size),
                )
            }

            openNextChunk()

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var resamplePhase = 0.0

            while (!outputDone) {
                currentCoroutineContext().ensureActive()

                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(CODEC_TIMEOUT_US)
                    if (inIndex >= 0) {
                        val inBuffer = codec.getInputBuffer(inIndex)!!
                        val sampleSize = extractor.readSampleData(
                            inBuffer,
                            0,
                        )
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(
                                inIndex,
                                0,
                                0,
                                0L,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(
                                inIndex,
                                0,
                                sampleSize,
                                extractor.sampleTime,
                                0,
                            )
                            extractor.advance()
                        }
                    }
                }

                val outIndex = codec.dequeueOutputBuffer(
                    bufferInfo,
                    CODEC_TIMEOUT_US,
                )
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFormat = codec.outputFormat
                        if (outFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sourceSampleRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            sourceChannels = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                                .coerceAtLeast(1)
                        }
                    }

                    outIndex >= 0 -> {
                        val outBuffer = codec.getOutputBuffer(outIndex)
                        if (outBuffer != null && bufferInfo.size > 0) {
                            outBuffer.position(bufferInfo.offset)
                            outBuffer.limit(bufferInfo.offset + bufferInfo.size)
                            resamplePhase = writeDownsampledMono16k(
                                pcmBuffer = outBuffer,
                                sourceSampleRate = sourceSampleRate,
                                sourceChannels = sourceChannels,
                                startPhase = resamplePhase,
                                onSample = { sample ->
                                    if (samplesInCurrentChunk >= maxSamplesPerChunk) {
                                        finalizeCurrentChunk()
                                        openNextChunk()
                                    }
                                    val out = currentOut!!
                                    out.write(sample.toInt() and 0xFF)
                                    out.write((sample.toInt() shr 8) and 0xFF)
                                    samplesInCurrentChunk++
                                    totalTargetSamplesWritten++
                                },
                            )
                        }
                        codec.releaseOutputBuffer(
                            outIndex,
                            false,
                        )
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }

            finalizeCurrentChunk()
            createdChunks.filter { it.file.length() > WAV_HEADER_BYTES }
        } catch (t: Throwable) {
            createdChunks.forEach { runCatching { it.file.delete() } }
            throw t
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun findAudioTrackIndex(extractor: MediaExtractor): Int? {
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith("audio/")) return i
        }
        return null
    }

    private inline fun writeDownsampledMono16k(
        pcmBuffer: ByteBuffer,
        sourceSampleRate: Int,
        sourceChannels: Int,
        startPhase: Double,
        onSample: (Short) -> Unit,
    ): Double {
        val shortBuf = pcmBuffer.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val frameCount = shortBuf.remaining() / sourceChannels
        if (frameCount <= 0) return startPhase

        val step = sourceSampleRate.toDouble() / TARGET_SAMPLE_RATE.toDouble()
        var pos = startPhase
        while (pos < frameCount) {
            val frameIdx = pos.toInt().coerceIn(
                0,
                frameCount - 1,
            )
            var sum = 0
            val base = frameIdx * sourceChannels
            for (ch in 0 until sourceChannels) {
                sum += shortBuf.get(base + ch).toInt()
            }
            val mono = (sum / sourceChannels).coerceIn(
                Short.MIN_VALUE.toInt(),
                Short.MAX_VALUE.toInt(),
            )
            onSample(mono.toShort())
            pos += step
        }
        return pos - frameCount
    }

    companion object {
        private const val TEMP_DIR_NAME = "asr_tmp"
        private const val TARGET_SAMPLE_RATE = 16_000
        private const val DEFAULT_CHUNK_DURATION_MS = 120_000L
        private const val CODEC_TIMEOUT_US = 10_000L
        const val WAV_HEADER_BYTES = 44

        fun writeWavHeader(file: File, pcmDataBytes: Long, sampleRate: Int = TARGET_SAMPLE_RATE) {
            val byteRate = sampleRate * 2 // 16-bit mono
            val header = ByteBuffer.allocate(
                WAV_HEADER_BYTES,
            ).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray(Charsets.US_ASCII))
                putInt((36L + pcmDataBytes).toInt())
                put("WAVE".toByteArray(Charsets.US_ASCII))
                put("fmt ".toByteArray(Charsets.US_ASCII))
                putInt(16) // PCM chunk size
                putShort(1) // AudioFormat = PCM
                putShort(1) // NumChannels = 1 (mono)
                putInt(sampleRate)
                putInt(byteRate)
                putShort(2) // BlockAlign
                putShort(16) // BitsPerSample
                put("data".toByteArray(Charsets.US_ASCII))
                putInt(pcmDataBytes.toInt())
            }.array()

            RandomAccessFile(
                file,
                "rw",
            ).use { raf ->
                raf.seek(0L)
                raf.write(header)
            }
        }
    }
}
