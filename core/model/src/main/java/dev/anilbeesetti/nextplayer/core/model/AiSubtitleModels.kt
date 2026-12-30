package dev.anilbeesetti.nextplayer.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class SubtitleBilingualMode {
    BILINGUAL_TOP_TRANSLATED,
    BILINGUAL_TOP_ORIGINAL,
    TRANSLATED_ONLY,
}

@Serializable
enum class AsrRateLimitTier {
    FREE,
    PAID,
}

@Serializable
data class AsrProviderProfile(
    val id: String,
    val name: String,
    val baseUrl: String,
    val apiKey: String = "",
    val model: String = "whisper-large-v3-turbo",
    val enabled: Boolean = true,
    val rateLimitTier: AsrRateLimitTier = AsrRateLimitTier.FREE,
) {
    companion object {
        const val GROQ_BASE_URL = "https://api.groq.com/openai/v1"
        const val GROQ_MODEL = "whisper-large-v3-turbo"
        const val SILICONFLOW_BASE_URL = "https://api.siliconflow.cn/v1"
        const val SILICONFLOW_MODEL = "FunAudioLLM/SenseVoiceSmall"
        const val OPENROUTER_BASE_URL = "https://openrouter.ai/api/v1"
        const val OPENROUTER_ASR_MODEL = "openai/whisper-large-v3-turbo"
        const val SPEACHES_DEFAULT_MODEL = "Systran/faster-whisper-small"
    }
}

@Serializable
enum class AiSubtitleKind {
    ASR,
    TRANSLATED,
}

@Serializable
data class AiSubtitleEntry(
    val id: String,
    val videoUri: String = "",
    val videoTitle: String = "",
    val fileName: String,
    val kind: AiSubtitleKind = AiSubtitleKind.TRANSLATED,
    val sizeBytes: Long = 0L,
    val createdAtMs: Long = 0L,
)

data class SubtitleCue(val index: Int, val startMs: Long, val endMs: Long, val text: String)

enum class AiSubtitleStage {
    IDLE,
    EXTRACTING_AUDIO,
    TRANSCRIBING,
    TRANSLATING,
    COMPLETED,
    ERROR,
}

data class AiSubtitleTaskState(
    val stage: AiSubtitleStage = AiSubtitleStage.IDLE,
    val currentStep: Int = 0,
    val totalSteps: Int = 0,
    val statusDetail: String = "",
    val outputSubtitleUri: String? = null,
    val errorMessage: String? = null,
) {
    val isRunning: Boolean
        get() = stage == AiSubtitleStage.EXTRACTING_AUDIO ||
            stage == AiSubtitleStage.TRANSCRIBING ||
            stage == AiSubtitleStage.TRANSLATING

    val progressFraction: Float?
        get() = if (totalSteps > 0) {
            (currentStep.toFloat() / totalSteps.toFloat()).coerceIn(
                0f,
                1f,
            )
        } else {
            null
        }
}
