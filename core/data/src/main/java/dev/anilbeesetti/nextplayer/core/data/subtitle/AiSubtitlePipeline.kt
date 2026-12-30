package dev.anilbeesetti.nextplayer.core.data.subtitle

import android.content.Context
import android.net.Uri
import dev.anilbeesetti.nextplayer.core.common.di.DiQualifiers
import dev.anilbeesetti.nextplayer.core.data.repository.PreferencesRepository
import dev.anilbeesetti.nextplayer.core.media.subtitle.AudioChunkExtractor
import dev.anilbeesetti.nextplayer.core.model.AiSubtitleKind
import dev.anilbeesetti.nextplayer.core.model.AiSubtitleStage
import dev.anilbeesetti.nextplayer.core.model.AiSubtitleTaskState
import dev.anilbeesetti.nextplayer.core.model.AsrProviderProfile
import dev.anilbeesetti.nextplayer.core.model.AsrRateLimitTier
import dev.anilbeesetti.nextplayer.core.model.SubtitleCue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.annotation.Named
import org.koin.core.annotation.Single

/**
 * Coordinates Phase 1 (AI Bilingual Subtitle Translation) and Phase 2 (Native Audio Extraction +
 * Whisper ASR + Optional Auto-Translation), persisting results in [AiSubtitleCache].
 */
@Single
class AiSubtitlePipeline(
    private val context: Context,
    private val preferencesRepository: PreferencesRepository,
    private val translator: AiSubtitleTranslator,
    private val asrClient: WhisperAsrClient,
    private val audioChunkExtractor: AudioChunkExtractor,
    private val subtitleCache: AiSubtitleCache,
    @Named(DiQualifiers.IO_DISPATCHER) private val ioDispatcher: CoroutineDispatcher,
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val stateInternal = MutableStateFlow(AiSubtitleTaskState())
    val state: StateFlow<AiSubtitleTaskState> = stateInternal.asStateFlow()

    private var activeJob: Job? = null

    fun translateExternalSubtitle(
        subtitleUri: Uri,
        videoUri: String = "",
        videoTitle: String = "",
        onCompleted: (Uri) -> Unit,
    ) {
        activeJob?.cancel()
        activeJob = scope.launch {
            try {
                val prefs = preferencesRepository.applicationPreferences.value
                if (prefs.aiTranslateBaseUrl.isBlank()) {
                    stateInternal.update {
                        AiSubtitleTaskState(
                            stage = AiSubtitleStage.ERROR,
                            errorMessage = "AI Translation API Base URL is not configured",
                        )
                    }
                    return@launch
                }

                val bytes = context.contentResolver.openInputStream(subtitleUri)?.use {
                    it.readBytes()
                } ?: throw IllegalStateException("Unable to read selected subtitle file")

                val decoded = SubtitleParser.decodeBytes(bytes)
                val cues = SubtitleParser.parse(decoded)
                if (cues.isEmpty()) {
                    throw IllegalStateException("No valid SRT/VTT subtitle cues found")
                }

                val cacheKey = buildString {
                    append("translate|")
                    append(subtitleUri)
                    append('|')
                    append(bytes.size)
                    append('|')
                    append(prefs.aiTranslateTargetLang)
                    append('|')
                    append(prefs.aiTranslateBilingualMode.name)
                }

                subtitleCache.get(cacheKey)?.let { cachedFile ->
                    finishWithFile(
                        Uri.fromFile(cachedFile),
                        onCompleted,
                    )
                    return@launch
                }

                stateInternal.update {
                    AiSubtitleTaskState(
                        stage = AiSubtitleStage.TRANSLATING,
                        currentStep = 0,
                        totalSteps = cues.size,
                    )
                }

                val translations = translator.translateCues(
                    cues = cues,
                    baseUrl = prefs.aiTranslateBaseUrl,
                    apiKey = prefs.aiTranslateApiKey,
                    model = prefs.aiTranslateModel,
                    targetLanguage = prefs.aiTranslateTargetLang,
                    onProgress = { done, total ->
                        stateInternal.update {
                            it.copy(
                                stage = AiSubtitleStage.TRANSLATING,
                                currentStep = done,
                                totalSteps = total,
                            )
                        }
                    },
                ).getOrThrow()

                val bilingualSrt = SubtitleParser.formatBilingualSrt(
                    cues = cues,
                    translations = translations,
                    mode = prefs.aiTranslateBilingualMode,
                    styled = true,
                )
                val savedFile = subtitleCache.put(
                    key = cacheKey,
                    srtContent = bilingualSrt,
                    videoUri = videoUri,
                    videoTitle = videoTitle,
                    kind = AiSubtitleKind.TRANSLATED,
                )
                finishWithFile(
                    Uri.fromFile(savedFile),
                    onCompleted,
                )
            } catch (e: CancellationException) {
                stateInternal.value = AiSubtitleTaskState()
                throw e
            } catch (e: Exception) {
                stateInternal.value = AiSubtitleTaskState(
                    stage = AiSubtitleStage.ERROR,
                    errorMessage = e.message ?: "AI subtitle translation failed",
                )
            }
        }
    }

    fun generateSubtitlesFromVideo(
        videoUri: Uri,
        videoTitle: String = "",
        onCompleted: (Uri) -> Unit,
    ) {
        activeJob?.cancel()
        activeJob = scope.launch {
            val extractedChunks =
                mutableListOf<dev.anilbeesetti.nextplayer.core.media.subtitle.ExtractedAudioChunk>()
            try {
                val scheme = videoUri.scheme.orEmpty()
                val supportedScheme = scheme.equals(
                    "content",
                    ignoreCase = true,
                ) ||
                    scheme.equals(
                        "file",
                        ignoreCase = true,
                    ) ||
                    scheme.equals(
                        "http",
                        ignoreCase = true,
                    ) ||
                    scheme.equals(
                        "https",
                        ignoreCase = true,
                    )
                if (!supportedScheme) {
                    stateInternal.value = AiSubtitleTaskState(
                        stage = AiSubtitleStage.ERROR,
                        errorMessage = "ASR speech-to-subtitle supports local files " +
                            "and HTTP/HTTPS/WebDAV streams",
                    )
                    return@launch
                }

                val prefs = preferencesRepository.applicationPreferences.value
                val activeProfiles = resolveActiveAsrProfiles(prefs)
                if (activeProfiles.isEmpty()) {
                    stateInternal.value = AiSubtitleTaskState(
                        stage = AiSubtitleStage.ERROR,
                        errorMessage = "No enabled ASR node configured",
                    )
                    return@launch
                }

                val shouldAutoTranslate = prefs.aiAsrAutoTranslate &&
                    prefs.aiTranslateBaseUrl.isNotBlank()
                val profileSignature = activeProfiles.joinToString(",") {
                    "${it.baseUrl}:${it.model}"
                }
                val cacheKey = buildString {
                    append("asr|")
                    append(videoUri)
                    append('|')
                    append(profileSignature)
                    append('|')
                    append(prefs.aiAsrLanguage)
                    append('|')
                    append(shouldAutoTranslate)
                    if (shouldAutoTranslate) {
                        append('|')
                        append(prefs.aiTranslateTargetLang)
                        append('|')
                        append(prefs.aiTranslateBilingualMode.name)
                    }
                }

                subtitleCache.get(cacheKey)?.let { cachedFile ->
                    finishWithFile(
                        Uri.fromFile(cachedFile),
                        onCompleted,
                    )
                    return@launch
                }

                stateInternal.value = AiSubtitleTaskState(
                    stage = AiSubtitleStage.EXTRACTING_AUDIO,
                    currentStep = 0,
                    totalSteps = 1,
                )

                val chunks = audioChunkExtractor.extractChunks(
                    videoUri = videoUri,
                    onChunkProgress = { done, total ->
                        stateInternal.update {
                            it.copy(
                                stage = AiSubtitleStage.EXTRACTING_AUDIO,
                                currentStep = done,
                                totalSteps = total,
                            )
                        }
                    },
                )
                extractedChunks.addAll(chunks)
                if (chunks.isEmpty()) {
                    throw IllegalStateException("No decodable audio found in video")
                }

                val chunkResults = mutableListOf<Pair<Long, List<SubtitleCue>>>()
                var lastTierUsed: AsrRateLimitTier? = null
                chunks.forEachIndexed { idx, chunk ->
                    if (idx > 0 && lastTierUsed == AsrRateLimitTier.FREE) {
                        delay(FREE_TIER_CHUNK_PACING_MS)
                    }
                    try {
                        val (cues, usedTier) = transcribeChunkWithFailover(
                            wavFile = chunk.file,
                            chunkIndex = idx,
                            totalChunks = chunks.size,
                            profiles = activeProfiles,
                            language = prefs.aiAsrLanguage,
                        )
                        lastTierUsed = usedTier
                        chunkResults.add(chunk.offsetMs to cues)
                    } finally {
                        runCatching { chunk.file.delete() }
                    }
                    stateInternal.update {
                        it.copy(currentStep = idx + 1)
                    }
                }

                val mergedCues = SubtitleParser.shiftAndMerge(chunkResults)
                if (mergedCues.isEmpty()) {
                    throw IllegalStateException("ASR returned empty subtitles")
                }

                val finalSrt = if (shouldAutoTranslate) {
                    stateInternal.value = AiSubtitleTaskState(
                        stage = AiSubtitleStage.TRANSLATING,
                        currentStep = 0,
                        totalSteps = mergedCues.size,
                    )
                    val translations = translator.translateCues(
                        cues = mergedCues,
                        baseUrl = prefs.aiTranslateBaseUrl,
                        apiKey = prefs.aiTranslateApiKey,
                        model = prefs.aiTranslateModel,
                        targetLanguage = prefs.aiTranslateTargetLang,
                        onProgress = { done, total ->
                            stateInternal.update {
                                it.copy(
                                    stage = AiSubtitleStage.TRANSLATING,
                                    currentStep = done,
                                    totalSteps = total,
                                )
                            }
                        },
                    ).getOrThrow()
                    SubtitleParser.formatBilingualSrt(
                        cues = mergedCues,
                        translations = translations,
                        mode = prefs.aiTranslateBilingualMode,
                        styled = true,
                    )
                } else {
                    SubtitleParser.formatSrt(mergedCues)
                }

                val savedFile = subtitleCache.put(
                    key = cacheKey,
                    srtContent = finalSrt,
                    videoUri = videoUri.toString(),
                    videoTitle = videoTitle,
                    kind = if (shouldAutoTranslate) {
                        AiSubtitleKind.TRANSLATED
                    } else {
                        AiSubtitleKind.ASR
                    },
                )
                finishWithFile(
                    Uri.fromFile(savedFile),
                    onCompleted,
                )
            } catch (e: CancellationException) {
                stateInternal.value = AiSubtitleTaskState()
                throw e
            } catch (e: Exception) {
                stateInternal.value = AiSubtitleTaskState(
                    stage = AiSubtitleStage.ERROR,
                    errorMessage = e.message ?: "AI subtitle generation failed",
                )
            } finally {
                extractedChunks.forEach { runCatching { it.file.delete() } }
            }
        }
    }

    fun cancel() {
        activeJob?.cancel()
        activeJob = null
        stateInternal.value = AiSubtitleTaskState()
    }

    fun resetState() {
        if (!stateInternal.value.isRunning) {
            stateInternal.value = AiSubtitleTaskState()
        }
    }

    private suspend fun transcribeChunkWithFailover(
        wavFile: java.io.File,
        chunkIndex: Int,
        totalChunks: Int,
        profiles: List<AsrProviderProfile>,
        language: String,
    ): Pair<List<SubtitleCue>, AsrRateLimitTier> {
        var lastError: Throwable? = null
        for (profile in profiles) {
            currentCoroutineContext().ensureActive()
            stateInternal.value = AiSubtitleTaskState(
                stage = AiSubtitleStage.TRANSCRIBING,
                currentStep = chunkIndex,
                totalSteps = totalChunks,
                statusDetail = profile.name,
            )
            val result = asrClient.transcribeWavToCues(
                wavFile = wavFile,
                baseUrl = profile.baseUrl,
                apiKey = profile.apiKey,
                model = profile.model,
                language = language,
                rateLimitTier = profile.rateLimitTier,
            )
            if (result.isSuccess) {
                return result.getOrThrow() to profile.rateLimitTier
            }
            val err = result.exceptionOrNull()
            if (err is CancellationException) throw err
            lastError = err
        }
        throw lastError ?: IllegalStateException("All ASR nodes failed")
    }

    private fun resolveActiveAsrProfiles(
        prefs: dev.anilbeesetti.nextplayer.core.model.ApplicationPreferences,
    ): List<AsrProviderProfile> {
        val configured = prefs.aiAsrProfiles.filter { it.enabled && it.baseUrl.isNotBlank() }
        if (configured.isNotEmpty()) return configured
        if (prefs.aiAsrBaseUrl.isNotBlank()) {
            return listOf(
                AsrProviderProfile(
                    id = "legacy-asr",
                    name = "Default ASR",
                    baseUrl = prefs.aiAsrBaseUrl,
                    apiKey = prefs.aiAsrApiKey,
                    model = prefs.aiAsrModel,
                    enabled = true,
                ),
            )
        }
        return emptyList()
    }

    private suspend fun finishWithFile(uri: Uri, onCompleted: (Uri) -> Unit) {
        stateInternal.value = AiSubtitleTaskState(
            stage = AiSubtitleStage.COMPLETED,
            outputSubtitleUri = uri.toString(),
        )
        withContext(Dispatchers.Main) {
            onCompleted(uri)
        }
    }

    companion object {
        // Respects Groq free tier 10 RPM limit (1 request every 6s) between sequential chunks.
        private const val FREE_TIER_CHUNK_PACING_MS = 6_200L
    }
}
