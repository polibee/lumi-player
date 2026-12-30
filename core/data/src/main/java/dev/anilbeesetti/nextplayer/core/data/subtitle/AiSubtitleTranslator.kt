package dev.anilbeesetti.nextplayer.core.data.subtitle

import dev.anilbeesetti.nextplayer.core.common.di.DiQualifiers
import dev.anilbeesetti.nextplayer.core.model.SubtitleCue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.koin.core.annotation.Named
import org.koin.core.annotation.Single

/**
 * Translates [SubtitleCue] lists via any OpenAI-compatible `/chat/completions` API
 * (DeepSeek, OpenAI, Gemini OpenAI-compat, SiliconFlow, Ollama, etc.).
 *
 * Uses strict JSON index mapping (`{"1": "...", "2": "..."}`) with a sliding 2-cue context window
 * so cues never drift out of sync with timestamps.
 */
@Single
class AiSubtitleTranslator(
    okHttpClient: OkHttpClient,
    @Named(DiQualifiers.IO_DISPATCHER) private val ioDispatcher: CoroutineDispatcher,
) {
    private val client = okHttpClient.newBuilder()
        .connectTimeout(
            20,
            TimeUnit.SECONDS,
        )
        .readTimeout(
            90,
            TimeUnit.SECONDS,
        )
        .writeTimeout(
            30,
            TimeUnit.SECONDS,
        )
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun testConnection(baseUrl: String, apiKey: String, model: String): Result<String> =
        withContext(ioDispatcher) {
            runCatching {
                val endpoint = resolveChatCompletionsUrl(baseUrl)
                val bodyJson = buildJsonObject {
                    put(
                        "model",
                        model.trim().ifBlank { "gpt-4o-mini" },
                    )
                    put(
                        "temperature",
                        0.0,
                    )
                    put(
                        "max_tokens",
                        32,
                    )
                    put(
                        "messages",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put(
                                        "role",
                                        "user",
                                    )
                                    put(
                                        "content",
                                        "Reply with OK",
                                    )
                                },
                            )
                        },
                    )
                }
                val reply = executeChatCompletion(
                    endpoint,
                    apiKey.trim(),
                    bodyJson.toString(),
                )
                reply.trim().ifBlank { "OK" }
            }
        }

    suspend fun translateCues(
        cues: List<SubtitleCue>,
        baseUrl: String,
        apiKey: String,
        model: String,
        targetLanguage: String,
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> },
    ): Result<Map<Int, String>> = withContext(ioDispatcher) {
        runCatching {
            if (cues.isEmpty()) return@runCatching emptyMap()
            val endpoint = resolveChatCompletionsUrl(baseUrl)
            val trimmedKey = apiKey.trim()
            val resolvedModel = model.trim().ifBlank { "deepseek-chat" }
            val resolvedLang = targetLanguage.trim().ifBlank { "Simplified Chinese" }

            val result = LinkedHashMap<Int, String>(cues.size)
            val batches = cues.chunked(BATCH_SIZE)
            var previousContext = emptyList<String>()
            var completed = 0
            onProgress(
                0,
                cues.size,
            )

            for (batch in batches) {
                currentCoroutineContext().ensureActive()
                val batchMap = translateBatchWithRetry(
                    endpoint = endpoint,
                    apiKey = trimmedKey,
                    model = resolvedModel,
                    targetLanguage = resolvedLang,
                    batch = batch,
                    previousContext = previousContext,
                )
                for (cue in batch) {
                    val translated = batchMap[cue.index]?.trim()
                    if (!translated.isNullOrBlank()) {
                        result[cue.index] = translated
                    }
                }
                previousContext = batch.takeLast(2).map { cue ->
                    result[cue.index] ?: cue.text
                }
                completed += batch.size
                onProgress(
                    completed,
                    cues.size,
                )
            }
            result
        }.onFailure { if (it is CancellationException) throw it }
    }

    private suspend fun translateBatchWithRetry(
        endpoint: String,
        apiKey: String,
        model: String,
        targetLanguage: String,
        batch: List<SubtitleCue>,
        previousContext: List<String>,
    ): Map<Int, String> {
        var lastError: Throwable? = null
        repeat(2) {
            currentCoroutineContext().ensureActive()
            val attempt = runCatching {
                val inputObj = buildJsonObject {
                    batch.forEach { cue ->
                        put(
                            cue.index.toString(),
                            cue.text,
                        )
                    }
                }
                val contextHint = if (previousContext.isNotEmpty()) {
                    "\nPrevious context (do not translate, reference only):\n" +
                        previousContext.joinToString("\n")
                } else {
                    ""
                }
                val systemPrompt = buildString {
                    append("You are a professional subtitle translator. ")
                    append(
                        "Translate every subtitle entry in the JSON object into $targetLanguage. ",
                    )
                    append("Preserve natural spoken tone and keep every numeric key identical. ")
                    append(
                        "Return ONLY a valid JSON object mapping the exact same string keys to translated strings. ",
                    )
                    append("Do not add markdown, explanations, or extra keys.")
                }
                val userPrompt = "Subtitles JSON:\n$inputObj$contextHint"

                val payload = buildJsonObject {
                    put(
                        "model",
                        model,
                    )
                    put(
                        "temperature",
                        0.2,
                    )
                    put(
                        "messages",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put(
                                        "role",
                                        "system",
                                    )
                                    put(
                                        "content",
                                        systemPrompt,
                                    )
                                },
                            )
                            add(
                                buildJsonObject {
                                    put(
                                        "role",
                                        "user",
                                    )
                                    put(
                                        "content",
                                        userPrompt,
                                    )
                                },
                            )
                        },
                    )
                }

                val content = executeChatCompletion(
                    endpoint,
                    apiKey,
                    payload.toString(),
                )
                parseTranslationJson(content)
            }
            if (attempt.isSuccess) return attempt.getOrThrow()
            lastError = attempt.exceptionOrNull()
            if (lastError is CancellationException) throw lastError
        }
        throw lastError ?: IllegalStateException("AI translation failed")
    }

    private fun executeChatCompletion(
        endpoint: String,
        apiKey: String,
        requestJson: String,
    ): String {
        val builder = Request.Builder()
            .url(endpoint)
            .post(requestJson.toRequestBody(JSON_MEDIA_TYPE))
        if (apiKey.isNotEmpty()) {
            builder.header(
                "Authorization",
                "Bearer $apiKey",
            )
        }
        if (endpoint.contains(
                "openrouter.ai",
                ignoreCase = true,
            )
        ) {
            builder.header(
                "X-Title",
                "Lumi Player",
            )
        }
        client.newCall(builder.build()).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException(
                    "Translation API HTTP ${response.code}: ${body.take(240)}",
                )
            }
            val root = json.parseToJsonElement(body).jsonObject
            val choices = root["choices"]?.jsonArray
            val firstContent = choices
                ?.firstOrNull()
                ?.jsonObject
                ?.get("message")
                ?.jsonObject
                ?.get("content")
                ?.jsonPrimitive
                ?.contentOrNull
            return firstContent ?: throw IllegalStateException("Empty translation response")
        }
    }

    companion object {
        private const val BATCH_SIZE = 18
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun resolveChatCompletionsUrl(rawBaseUrl: String): String {
            val trimmed = rawBaseUrl.trim().trimEnd('/')
            require(trimmed.isNotBlank()) { "AI Translation Base URL is not configured" }
            val withScheme = if (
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
            return when {
                withScheme.endsWith(
                    "/chat/completions",
                    ignoreCase = true,
                ) -> withScheme

                withScheme.endsWith(
                    "/v1",
                    ignoreCase = true,
                ) -> "$withScheme/chat/completions"

                else -> "$withScheme/v1/chat/completions"
            }
        }

        /** Parses a JSON object (even if wrapped in markdown code fences) into index -> translation. */
        fun parseTranslationJson(rawContent: String): Map<Int, String> {
            val cleaned = rawContent
                .trim()
                .removePrefix("```json")
                .removePrefix("```JSON")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
            val start = cleaned.indexOf('{')
            val end = cleaned.lastIndexOf('}')
            if (start < 0 || end <= start) return emptyMap()
            val jsonSlice = cleaned.substring(
                start,
                end + 1,
            )
            val parser = Json {
                ignoreUnknownKeys = true
                isLenient = true
            }
            val obj =
                runCatching { parser.parseToJsonElement(jsonSlice) as? JsonObject }.getOrNull()
                    ?: return emptyMap()
            val out = LinkedHashMap<Int, String>(obj.size)
            for ((key, value) in obj) {
                val idx = key.trim().toIntOrNull() ?: continue
                val text = (value as? JsonPrimitive)?.contentOrNull ?: continue
                out[idx] = text
            }
            return out
        }
    }
}
