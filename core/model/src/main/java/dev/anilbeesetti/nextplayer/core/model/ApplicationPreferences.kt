package dev.anilbeesetti.nextplayer.core.model

import kotlinx.serialization.Serializable

@Serializable
data class ApplicationPreferences(
    val sortBy: Sort.By = Sort.By.TITLE,
    val sortOrder: Sort.Order = Sort.Order.ASCENDING,
    val themeConfig: ThemeConfig = ThemeConfig.OFF,
    val useHighContrastDarkTheme: Boolean = false,
    val useDynamicColors: Boolean = false,
    val markLastPlayedMedia: Boolean = true,
    val isHistoryPaused: Boolean = false,
    val isHistoryCollapsed: Boolean = true,
    val hideHistoryThumbnails: Boolean = false,
    val includeNetworkWatchHistory: Boolean = true,
    val excludeFolders: List<String> = emptyList(),
    val mediaViewMode: MediaViewMode = MediaViewMode.FOLDERS,
    val mediaLayoutMode: MediaLayoutMode = MediaLayoutMode.LIST,

    // Network browser
    val networkSortBy: Sort.By = Sort.By.TITLE,
    val networkSortOrder: Sort.Order = Sort.Order.ASCENDING,
    val networkMediaLayoutMode: MediaLayoutMode = MediaLayoutMode.LIST,

    // Fields
    val showDurationField: Boolean = true,
    val showFolderDurationField: Boolean = true,
    val showExtensionField: Boolean = false,
    val showPathField: Boolean = true,
    val showResolutionField: Boolean = false,
    val showSizeField: Boolean = false,
    val showThumbnailField: Boolean = true,
    val showPlayedProgress: Boolean = true,

    val newVideoThresholdDays: Int = 7,

    // Thumbnail generation
    val thumbnailGenerationStrategy: ThumbnailGenerationStrategy =
        ThumbnailGenerationStrategy.FRAME_AT_PERCENTAGE,
    val thumbnailFramePosition: Float = DEFAULT_THUMBNAIL_FRAME_POSITION,

    // Generic media metadata providers (TMDB + user-configured custom REST servers)
    val metadataEnabled: Boolean = false,
    val metadataAutoCover: Boolean = false,
    val metadataServerUrl: String = "",
    val metadataToken: String = "",
    val metadataProviders: List<MetadataProviderConfig> = emptyList(),

    // App-level biometric / fingerprint lock & privacy guard
    val appLockEnabled: Boolean = false,
    val privacyAutoPauseOnBackground: Boolean = false,
    val privacyDisguiseLockScreen: Boolean = false,

    // AI Subtitle Translation (OpenAI-compatible /v1/chat/completions)
    val aiTranslateBaseUrl: String = "",
    val aiTranslateApiKey: String = "",
    val aiTranslateModel: String = "deepseek-chat",
    val aiTranslateTargetLang: String = "Simplified Chinese",
    val aiTranslateBilingualMode: SubtitleBilingualMode =
        SubtitleBilingualMode.BILINGUAL_TOP_TRANSLATED,

    // AI Speech-to-Subtitle ASR (OpenAI-compatible /v1/audio/transcriptions + multi-node failover)
    val aiAsrBaseUrl: String = "",
    val aiAsrApiKey: String = "",
    val aiAsrModel: String = "whisper-large-v3-turbo",
    val aiAsrLanguage: String = "",
    val aiAsrAutoTranslate: Boolean = true,
    val aiAsrProfiles: List<AsrProviderProfile> = emptyList(),
) {

    companion object {
        const val DEFAULT_THUMBNAIL_FRAME_POSITION = 0.33f
    }
}
