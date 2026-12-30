package dev.anilbeesetti.nextplayer.core.data.subtitle

import dev.anilbeesetti.nextplayer.core.common.di.DiQualifiers
import dev.anilbeesetti.nextplayer.core.model.AsrRateLimitTier
import dev.anilbeesetti.nextplayer.core.model.SubtitleCue
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.koin.core.annotation.Named
import org.koin.core.annotation.Single

/**
 * OpenAI-compatible Whisper ASR client (`POST /v1/audio/transcriptions` with
 * `response_format=verbose_json` and automatic fallback to `json`).
 *
 * Compatible with Groq Whisper (`whisper-large-v3-turbo`), SiliconFlow (`SenseVoiceSmall`),
 * self-hosted Faster-Whisper / Speaches (with Bearer Token), and OpenAI Whisper API.
 */
@Single
class WhisperAsrClient(
    okHttpClient: OkHttpClient,
    @Named(DiQualifiers.IO_DISPATCHER) private val ioDispatcher: CoroutineDispatcher,
) {
    private val client = okHttpClient.newBuilder()
        .connectTimeout(
            20,
            TimeUnit.SECONDS,
        )
        .readTimeout(
            180,
            TimeUnit.SECONDS,
        )
        .writeTimeout(
            120,
            TimeUnit.SECONDS,
        )
        .build()

    suspend fun testConnection(baseUrl: String, apiKey: String): Result<String> =
        withContext(ioDispatcher) {
            runCatching {
                val modelsUrl = resolveModelsUrl(baseUrl)
                val builder = Request.Builder().url(modelsUrl).get()
                if (apiKey.isNotBlank()) {
                    builder.header(
                        "Authorization",
                        "Bearer ${apiKey.trim()}",
                    )
                }
                client.newCall(builder.build()).execute().use { response ->
                    if (response.code == 401) {
                        throw IllegalStateException(
                            "Unauthorized (401) — check API Key / Bearer Token",
                        )
                    }
                    if (!response.isSuccessful) {
                        throw IllegalStateException(
                            "ASR server HTTP ${response.code}: ${response.message}",
                        )
                    }
                    "HTTP ${response.code} OK"
                }
            }
        }

    suspend fun transcribeWavToCues(
        wavFile: File,
        baseUrl: String,
        apiKey: String,
        model: String,
        language: String = "",
        rateLimitTier: AsrRateLimitTier = AsrRateLimitTier.FREE,
    ): Result<List<SubtitleCue>> = withContext(ioDispatcher) {
        runCatching {
            val endpoint = resolveTranscriptionsUrl(baseUrl)
            val resolvedModel = model.trim().ifBlank { "whisper-large-v3-turbo" }

            try {
                executeWithRetry(
                    endpoint = endpoint,
                    wavFile = wavFile,
                    apiKey = apiKey,
                    model = resolvedModel,
                    language = language,
                    responseFormat = FORMAT_VERBOSE_JSON,
                    rateLimitTier = rateLimitTier,
                )
            } catch (e: AsrHttpException) {
                if (e.statusCode == 400 || e.statusCode == 422) {
                    executeWithRetry(
                        endpoint = endpoint,
                        wavFile = wavFile,
                        apiKey = apiKey,
                        model = resolvedModel,
                        language = language,
                        responseFormat = FORMAT_JSON,
                        rateLimitTier = rateLimitTier,
                    )
                } else {
                    throw e
                }
            }
        }.onFailure { if (it is CancellationException) throw it }
    }

    private suspend fun executeWithRetry(
        endpoint: String,
        wavFile: File,
        apiKey: String,
        model: String,
        language: String,
        responseFormat: String,
        rateLimitTier: AsrRateLimitTier,
    ): List<SubtitleCue> {
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                name = "file",
                filename = wavFile.name,
                body = wavFile.asRequestBody(WAV_MEDIA_TYPE),
            )
            .addFormDataPart(
                "model",
                model,
            )
            .addFormDataPart(
                "response_format",
                responseFormat,
            )
            .apply {
                if (language.isNotBlank()) {
                    addFormDataPart(
                        "language",
                        language.trim(),
                    )
                }
            }
            .build()

        val requestBuilder = Request.Builder()
            .url(endpoint)
            .post(multipart)
        if (apiKey.isNotBlank()) {
            requestBuilder.header(
                "Authorization",
                "Bearer ${apiKey.trim()}",
            )
        }
        if (endpoint.contains(
                "openrouter.ai",
                ignoreCase = true,
            )
        ) {
            requestBuilder.header(
                "X-Title",
                "Lumi Player",
            )
        }

        var attempt = 0
        var lastError: Throwable? = null
        while (attempt < MAX_ATTEMPTS) {
            attempt++
            try {
                return executeTranscription(
                    requestBuilder,
                    wavFile,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                if (!isRetryable(e) || attempt >= MAX_ATTEMPTS) throw e
                val waitMs = computeRetryDelayMs(
                    error = e,
                    attempt = attempt,
                    rateLimitTier = rateLimitTier,
                )
                delay(waitMs)
            }
        }
        throw lastError ?: IllegalStateException("ASR request failed")
    }

    private fun executeTranscription(
        requestBuilder: Request.Builder,
        wavFile: File,
    ): List<SubtitleCue> = client.newCall(requestBuilder.build()).execute().use { response ->
        val body = response.body?.string().orEmpty()
        if (response.code == 401) {
            throw IllegalStateException(
                "Unauthorized (401) — check ASR API Key / Bearer Token",
            )
        }
        if (!response.isSuccessful) {
            val retryAfterSec = response.header("Retry-After")
                ?.trim()
                ?.toDoubleOrNull()
                ?.toLong()
            throw AsrHttpException(
                statusCode = response.code,
                retryAfterSeconds = retryAfterSec,
                message = "ASR HTTP ${response.code}: ${body.take(240)}",
            )
        }
        val estimatedDurationMs = estimateWavDurationMs(wavFile)
        parseTranscriptionResponse(
            body = body,
            fallbackDurationMs = estimatedDurationMs,
        )
    }

    private class AsrHttpException(
        val statusCode: Int,
        val retryAfterSeconds: Long? = null,
        message: String,
    ) : IllegalStateException(message)

    private fun isRetryable(error: Throwable): Boolean = when (error) {
        // Connection resets ("stream was reset: PROTOCOL_ERROR"), socket timeouts, etc.
        is IOException -> true

        is AsrHttpException -> when {
            error.statusCode == 429 &&
                error.retryAfterSeconds != null &&
                error.retryAfterSeconds > MAX_RETRY_AFTER_WAIT_SECONDS -> false

            error.statusCode == 408 ||
                error.statusCode == 429 ||
                error.statusCode >= 500 -> true

            else -> false
        }

        else -> false
    }

    private fun computeRetryDelayMs(
        error: Throwable,
        attempt: Int,
        rateLimitTier: AsrRateLimitTier,
    ): Long {
        if (error is AsrHttpException && error.statusCode == 429) {
            error.retryAfterSeconds?.let { sec ->
                return (sec.coerceAtLeast(1L) + 1L) * 1_000L
            }
            return if (rateLimitTier == AsrRateLimitTier.FREE) {
                FREE_TIER_429_DELAY_MS * attempt
            } else {
                RETRY_DELAY_MS * attempt
            }
        }
        return RETRY_DELAY_MS * attempt
    }

    companion object {
        private const val FORMAT_VERBOSE_JSON = "verbose_json"
        private const val FORMAT_JSON = "json"
        private val WAV_MEDIA_TYPE = "audio/wav".toMediaType()
        private const val MAX_ATTEMPTS = 3
        private const val RETRY_DELAY_MS = 1_500L
        private const val FREE_TIER_429_DELAY_MS = 6_500L
        private const val MAX_RETRY_AFTER_WAIT_SECONDS = 65L
        private val lenientJson = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }
        private val SENTENCE_SPLIT_REGEX = Regex("""(?<=[。！？!?.\n])\s*""")
        private const val WAV_HEADER_BYTES = 44L
        private const val BYTES_PER_SECOND_16K_MONO_16BIT = 32_000L

        internal fun estimateWavDurationMs(wavFile: File): Long {
            val pcmBytes = (wavFile.length() - WAV_HEADER_BYTES).coerceAtLeast(
                BYTES_PER_SECOND_16K_MONO_16BIT,
            )
            return (pcmBytes * 1000L) / BYTES_PER_SECOND_16K_MONO_16BIT
        }

        /**
         * Parses SRT/VTT responses from Whisper-compatible servers (Groq, Speaches, OpenAI),
         * and gracefully falls back to JSON `{"text": "..."}` or plain text responses (such as
         * SiliconFlow SenseVoiceSmall) by splitting into sentences and distributing timestamps
         * proportionally over the chunk duration.
         */
        fun parseTranscriptionResponse(
            body: String,
            fallbackDurationMs: Long = 10_000L,
        ): List<SubtitleCue> {
            val trimmed = body.trim()
            if (trimmed.isEmpty()) return emptyList()

            val srtCues = SubtitleParser.parse(trimmed)
            if (srtCues.isNotEmpty()) return srtCues

            val jsonObj = if (trimmed.startsWith("{")) {
                runCatching {
                    lenientJson.parseToJsonElement(trimmed) as? JsonObject
                }.getOrNull()
            } else {
                null
            }

            val segmentCues = parseVerboseJsonSegments(jsonObj)
            if (segmentCues.isNotEmpty()) return segmentCues

            val plainText = if (jsonObj != null) {
                jsonObj["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            } else {
                trimmed
            }

            if (plainText.isBlank()) return emptyList()
            val totalDuration = fallbackDurationMs.coerceAtLeast(2_000L)
            val rawParts = plainText.split(SENTENCE_SPLIT_REGEX)
                .map { it.trim() }
                .filter { it.isNotEmpty() }

            if (rawParts.size <= 1) {
                return listOf(
                    SubtitleCue(
                        index = 1,
                        startMs = 0L,
                        endMs = totalDuration,
                        text = plainText,
                    ),
                )
            }

            val totalChars = rawParts.sumOf { it.length }.coerceAtLeast(1)
            val cues = mutableListOf<SubtitleCue>()
            var cursorMs = 0L
            rawParts.forEachIndexed { idx, part ->
                val sliceMs = if (idx == rawParts.lastIndex) {
                    (totalDuration - cursorMs).coerceAtLeast(500L)
                } else {
                    ((totalDuration * part.length) / totalChars).coerceAtLeast(800L)
                }
                val endMs = (cursorMs + sliceMs).coerceAtMost(totalDuration)
                cues.add(
                    SubtitleCue(
                        index = idx + 1,
                        startMs = cursorMs,
                        endMs = if (endMs > cursorMs) endMs else cursorMs + 500L,
                        text = part,
                    ),
                )
                cursorMs = endMs
            }
            return cues
        }

        private fun parseVerboseJsonSegments(jsonObj: JsonObject?): List<SubtitleCue> {
            val segments = jsonObj?.get("segments") as? JsonArray ?: return emptyList()
            val cues = mutableListOf<SubtitleCue>()
            segments.forEach { element ->
                val seg = element as? JsonObject ?: return@forEach
                val text = seg["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (text.isBlank()) return@forEach
                val startSec = seg["start"]?.jsonPrimitive?.doubleOrNull ?: return@forEach
                val endSec = seg["end"]?.jsonPrimitive?.doubleOrNull ?: (startSec + 1.0)
                val startMs = (startSec * 1000.0).toLong().coerceAtLeast(0L)
                val endMs = (endSec * 1000.0).toLong().coerceAtLeast(startMs + 200L)
                cues.add(
                    SubtitleCue(
                        index = cues.size + 1,
                        startMs = startMs,
                        endMs = endMs,
                        text = text,
                    ),
                )
            }
            return cues
        }

        fun resolveTranscriptionsUrl(rawBaseUrl: String): String {
            val normalized = normalizeBase(rawBaseUrl)
            return when {
                normalized.endsWith(
                    "/audio/transcriptions",
                    ignoreCase = true,
                ) -> normalized

                normalized.endsWith(
                    "/v1",
                    ignoreCase = true,
                ) -> "$normalized/audio/transcriptions"

                else -> "$normalized/v1/audio/transcriptions"
            }
        }

        fun resolveModelsUrl(rawBaseUrl: String): String {
            val normalized = normalizeBase(rawBaseUrl)
            return when {
                normalized.endsWith(
                    "/audio/transcriptions",
                    ignoreCase = true,
                ) ->
                    normalized.removeSuffix("/audio/transcriptions") + "/models"

                normalized.endsWith(
                    "/v1",
                    ignoreCase = true,
                ) -> "$normalized/models"

                else -> "$normalized/v1/models"
            }
        }

        private fun normalizeBase(rawBaseUrl: String): String {
            val trimmed = rawBaseUrl.trim().trimEnd('/')
            require(trimmed.isNotBlank()) { "ASR Base URL is not configured" }
            return if (
                trimmed.startsWith(
                    "http://",
                    ignoreCase = true,
                ) ||
                trimmed.startsWith(
                    "https://",
                    ignoreCase = true,
                )
            ) {
                trimmed
            } else {
                "https://$trimmed"
            }
        }
    }
}
