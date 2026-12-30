package dev.anilbeesetti.nextplayer.settings.screens.subtitle

import androidx.lifecycle.viewModelScope
import dev.anilbeesetti.nextplayer.core.data.repository.PreferencesRepository
import dev.anilbeesetti.nextplayer.core.data.subtitle.AiSubtitleCache
import dev.anilbeesetti.nextplayer.core.data.subtitle.AiSubtitleTranslator
import dev.anilbeesetti.nextplayer.core.data.subtitle.WhisperAsrClient
import dev.anilbeesetti.nextplayer.core.model.AiSubtitleEntry
import dev.anilbeesetti.nextplayer.core.model.AsrProviderProfile
import dev.anilbeesetti.nextplayer.core.model.AsrRateLimitTier
import dev.anilbeesetti.nextplayer.core.model.SubtitleBilingualMode
import dev.anilbeesetti.nextplayer.core.ui.base.MviViewModel
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.core.annotation.InjectedParam
import org.koin.core.annotation.KoinViewModel

@KoinViewModel
class AiSubtitlePreferencesViewModel(
    private val preferencesRepository: PreferencesRepository,
    private val translator: AiSubtitleTranslator,
    private val asrClient: WhisperAsrClient,
    private val subtitleCache: AiSubtitleCache,
    @InjectedParam internal var output: Output,
) : MviViewModel<AiSubtitleUiState, AiSubtitleAction>() {

    private val stateInternal = MutableStateFlow(AiSubtitleUiState())
    override val state: StateFlow<AiSubtitleUiState> = stateInternal.asStateFlow()

    init {
        viewModelScope.launch {
            val prefs = preferencesRepository.applicationPreferences.first()
            val cacheBytes = subtitleCache.totalSizeBytes()
            val savedEntries = subtitleCache.listEntries()
            val initialProfiles = prefs.aiAsrProfiles.ifEmpty {
                if (prefs.aiAsrBaseUrl.isNotBlank()) {
                    listOf(
                        AsrProviderProfile(
                            id = "asr-default",
                            name = "ASR Node",
                            baseUrl = prefs.aiAsrBaseUrl,
                            apiKey = prefs.aiAsrApiKey,
                            model = prefs.aiAsrModel.ifBlank { AsrProviderProfile.GROQ_MODEL },
                            enabled = true,
                        ),
                    )
                } else {
                    emptyList()
                }
            }
            stateInternal.update {
                it.copy(
                    translateBaseUrl = prefs.aiTranslateBaseUrl,
                    translateApiKey = prefs.aiTranslateApiKey,
                    translateModel = prefs.aiTranslateModel,
                    translateTargetLang = prefs.aiTranslateTargetLang,
                    bilingualMode = prefs.aiTranslateBilingualMode,
                    asrBaseUrl = prefs.aiAsrBaseUrl,
                    asrApiKey = prefs.aiAsrApiKey,
                    asrModel = prefs.aiAsrModel,
                    asrLanguage = prefs.aiAsrLanguage,
                    asrAutoTranslate = prefs.aiAsrAutoTranslate,
                    asrProfiles = initialProfiles,
                    savedSubtitles = savedEntries,
                    cacheSizeBytes = cacheBytes,
                )
            }
        }
    }

    override fun onAction(action: AiSubtitleAction) {
        when (action) {
            AiSubtitleAction.NavigateUp -> output.navigateUp()

            is AiSubtitleAction.UpdateTranslateBaseUrl -> stateInternal.update {
                it.copy(
                    translateBaseUrl = action.value,
                    saved = false,
                    translateTestStatus = AiTestStatus.Idle,
                )
            }

            is AiSubtitleAction.UpdateTranslateApiKey -> stateInternal.update {
                it.copy(
                    translateApiKey = action.value,
                    saved = false,
                    translateTestStatus = AiTestStatus.Idle,
                )
            }

            is AiSubtitleAction.UpdateTranslateModel -> stateInternal.update {
                it.copy(
                    translateModel = action.value,
                    saved = false,
                )
            }

            is AiSubtitleAction.UpdateTranslateTargetLang -> stateInternal.update {
                it.copy(
                    translateTargetLang = action.value,
                    saved = false,
                )
            }

            is AiSubtitleAction.UpdateBilingualMode -> stateInternal.update {
                it.copy(
                    bilingualMode = action.mode,
                    saved = false,
                )
            }

            is AiSubtitleAction.ApplyTranslatePreset -> stateInternal.update {
                it.copy(
                    translateBaseUrl = action.baseUrl,
                    translateModel = action.model,
                    saved = false,
                    translateTestStatus = AiTestStatus.Idle,
                )
            }

            is AiSubtitleAction.UpdateAsrBaseUrl -> stateInternal.update {
                it.copy(
                    asrBaseUrl = action.value,
                    saved = false,
                    asrTestStatus = AiTestStatus.Idle,
                )
            }

            is AiSubtitleAction.UpdateAsrApiKey -> stateInternal.update {
                it.copy(
                    asrApiKey = action.value,
                    saved = false,
                    asrTestStatus = AiTestStatus.Idle,
                )
            }

            is AiSubtitleAction.UpdateAsrModel -> stateInternal.update {
                it.copy(
                    asrModel = action.value,
                    saved = false,
                )
            }

            is AiSubtitleAction.UpdateAsrLanguage -> stateInternal.update {
                it.copy(
                    asrLanguage = action.value,
                    saved = false,
                )
            }

            is AiSubtitleAction.UpdateAsrAutoTranslate -> {
                stateInternal.update {
                    it.copy(
                        asrAutoTranslate = action.enabled,
                        saved = true,
                    )
                }
                viewModelScope.launch {
                    preferencesRepository.updateApplicationPreferences {
                        it.copy(aiAsrAutoTranslate = action.enabled)
                    }
                }
            }

            is AiSubtitleAction.ApplyAsrPreset -> stateInternal.update {
                it.copy(
                    asrBaseUrl = action.baseUrl,
                    asrModel = action.model,
                    saved = false,
                    asrTestStatus = AiTestStatus.Idle,
                )
            }

            AiSubtitleAction.Save -> saveConfig()

            AiSubtitleAction.TestTranslate -> testTranslate()

            AiSubtitleAction.TestAsr -> testAsr()

            AiSubtitleAction.ClearCache -> clearCache()

            is AiSubtitleAction.OpenAddAsrNode -> {
                val draft = when (action.preset) {
                    AsrPresetType.GROQ -> AsrProviderProfile(
                        id = UUID.randomUUID().toString(),
                        name = "Groq Whisper",
                        baseUrl = AsrProviderProfile.GROQ_BASE_URL,
                        apiKey = "",
                        model = AsrProviderProfile.GROQ_MODEL,
                        enabled = true,
                        rateLimitTier = AsrRateLimitTier.FREE,
                    )

                    AsrPresetType.SILICONFLOW -> AsrProviderProfile(
                        id = UUID.randomUUID().toString(),
                        name = "SiliconFlow SenseVoice",
                        baseUrl = AsrProviderProfile.SILICONFLOW_BASE_URL,
                        apiKey = "",
                        model = AsrProviderProfile.SILICONFLOW_MODEL,
                        enabled = true,
                        rateLimitTier = AsrRateLimitTier.FREE,
                    )

                    AsrPresetType.OPENROUTER -> AsrProviderProfile(
                        id = UUID.randomUUID().toString(),
                        name = "OpenRouter",
                        baseUrl = AsrProviderProfile.OPENROUTER_BASE_URL,
                        apiKey = "",
                        model = AsrProviderProfile.OPENROUTER_ASR_MODEL,
                        enabled = true,
                        rateLimitTier = AsrRateLimitTier.FREE,
                    )

                    AsrPresetType.SELF_HOSTED -> AsrProviderProfile(
                        id = UUID.randomUUID().toString(),
                        name = "Self-Hosted Speaches",
                        baseUrl = "",
                        apiKey = "",
                        model = AsrProviderProfile.SPEACHES_DEFAULT_MODEL,
                        enabled = true,
                        rateLimitTier = AsrRateLimitTier.PAID,
                    )
                }
                stateInternal.update {
                    it.copy(
                        editingAsrProfile = draft,
                        isNewAsrProfile = true,
                        asrTestStatus = AiTestStatus.Idle,
                    )
                }
            }

            is AiSubtitleAction.OpenEditAsrNode -> stateInternal.update {
                it.copy(
                    editingAsrProfile = action.profile,
                    isNewAsrProfile = false,
                    asrTestStatus = AiTestStatus.Idle,
                )
            }

            AiSubtitleAction.DismissAsrNodeEditor -> stateInternal.update {
                it.copy(
                    editingAsrProfile = null,
                    asrTestStatus = AiTestStatus.Idle,
                )
            }

            is AiSubtitleAction.UpdateAsrDraft -> stateInternal.update {
                it.copy(
                    editingAsrProfile = action.draft,
                    asrTestStatus = AiTestStatus.Idle,
                )
            }

            AiSubtitleAction.SaveAsrDraft -> saveAsrDraft()

            AiSubtitleAction.TestAsrDraft -> testAsrDraft()

            is AiSubtitleAction.ToggleAsrNodeEnabled -> {
                val updated = stateInternal.value.asrProfiles.map { node ->
                    if (node.id == action.id) node.copy(enabled = action.enabled) else node
                }
                persistAsrProfiles(updated)
            }

            is AiSubtitleAction.MoveAsrNode -> {
                val list = stateInternal.value.asrProfiles.toMutableList()
                val idx = list.indexOfFirst { it.id == action.id }
                val target = idx + action.delta
                if (idx in list.indices && target in list.indices) {
                    val item = list.removeAt(idx)
                    list.add(
                        target,
                        item,
                    )
                    persistAsrProfiles(list)
                }
            }

            is AiSubtitleAction.DeleteAsrNode -> {
                val updated = stateInternal.value.asrProfiles.filterNot { it.id == action.id }
                stateInternal.update { it.copy(editingAsrProfile = null) }
                persistAsrProfiles(updated)
            }

            is AiSubtitleAction.ToggleSubtitleSelection -> {
                stateInternal.update { st ->
                    val next = if (action.id in st.selectedSubtitleIds) {
                        st.selectedSubtitleIds - action.id
                    } else {
                        st.selectedSubtitleIds + action.id
                    }
                    st.copy(selectedSubtitleIds = next)
                }
            }

            is AiSubtitleAction.DeleteSavedSubtitles -> deleteSavedSubtitles(action.ids)

            AiSubtitleAction.RefreshSavedSubtitles -> viewModelScope.launch {
                val entries = subtitleCache.listEntries()
                val sizeBytes = subtitleCache.totalSizeBytes()
                stateInternal.update {
                    it.copy(
                        savedSubtitles = entries,
                        cacheSizeBytes = sizeBytes,
                    )
                }
            }
        }
    }

    suspend fun readSubtitleContent(id: String): String? = subtitleCache.readSubtitleContent(id)

    private fun deleteSavedSubtitles(ids: Set<String>) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            subtitleCache.deleteEntries(ids)
            val entries = subtitleCache.listEntries()
            val sizeBytes = subtitleCache.totalSizeBytes()
            stateInternal.update {
                it.copy(
                    savedSubtitles = entries,
                    selectedSubtitleIds = it.selectedSubtitleIds - ids,
                    cacheSizeBytes = sizeBytes,
                    cacheCleared = entries.isEmpty(),
                )
            }
        }
    }

    private fun saveAsrDraft() {
        val draft = stateInternal.value.editingAsrProfile ?: return
        val cleaned = draft.copy(
            name = draft.name.trim().ifBlank { "ASR Node" },
            baseUrl = draft.baseUrl.trim().trimEnd('/'),
            apiKey = draft.apiKey.trim(),
            model = draft.model.trim().ifBlank { AsrProviderProfile.GROQ_MODEL },
        )
        if (cleaned.baseUrl.isBlank()) return
        val existing = stateInternal.value.asrProfiles
        val updated = if (existing.any { it.id == cleaned.id }) {
            existing.map { if (it.id == cleaned.id) cleaned else it }
        } else {
            existing + cleaned
        }
        stateInternal.update { it.copy(editingAsrProfile = null) }
        persistAsrProfiles(updated)
    }

    private fun persistAsrProfiles(profiles: List<AsrProviderProfile>) {
        val primary = profiles.firstOrNull { it.enabled } ?: profiles.firstOrNull()
        stateInternal.update {
            it.copy(
                asrProfiles = profiles,
                asrBaseUrl = primary?.baseUrl.orEmpty(),
                asrApiKey = primary?.apiKey.orEmpty(),
                asrModel = primary?.model ?: AsrProviderProfile.GROQ_MODEL,
                saved = true,
            )
        }
        viewModelScope.launch {
            preferencesRepository.updateApplicationPreferences {
                it.copy(
                    aiAsrProfiles = profiles,
                    aiAsrBaseUrl = primary?.baseUrl.orEmpty(),
                    aiAsrApiKey = primary?.apiKey.orEmpty(),
                    aiAsrModel = primary?.model ?: AsrProviderProfile.GROQ_MODEL,
                )
            }
        }
    }

    private fun testAsrDraft() {
        val draft = stateInternal.value.editingAsrProfile ?: return
        viewModelScope.launch {
            stateInternal.update { it.copy(asrTestStatus = AiTestStatus.Testing) }
            asrClient.testConnection(
                baseUrl = draft.baseUrl,
                apiKey = draft.apiKey,
            ).fold(
                onSuccess = { msg ->
                    stateInternal.update { it.copy(asrTestStatus = AiTestStatus.Success(msg)) }
                },
                onFailure = { error ->
                    stateInternal.update {
                        it.copy(
                            asrTestStatus = AiTestStatus.Error(
                                error.message ?: "Connection failed",
                            ),
                        )
                    }
                },
            )
        }
    }

    private fun saveConfig() {
        val current = stateInternal.value
        viewModelScope.launch {
            preferencesRepository.updateApplicationPreferences {
                it.copy(
                    aiTranslateBaseUrl = current.translateBaseUrl.trim().trimEnd('/'),
                    aiTranslateApiKey = current.translateApiKey.trim(),
                    aiTranslateModel = current.translateModel.trim().ifBlank { "deepseek-chat" },
                    aiTranslateTargetLang = current.translateTargetLang.trim()
                        .ifBlank { "Simplified Chinese" },
                    aiTranslateBilingualMode = current.bilingualMode,
                    aiAsrBaseUrl = current.asrBaseUrl.trim().trimEnd('/'),
                    aiAsrApiKey = current.asrApiKey.trim(),
                    aiAsrModel = current.asrModel.trim().ifBlank { "whisper-large-v3-turbo" },
                    aiAsrLanguage = current.asrLanguage.trim(),
                    aiAsrAutoTranslate = current.asrAutoTranslate,
                    aiAsrProfiles = current.asrProfiles,
                )
            }
            stateInternal.update { it.copy(saved = true) }
        }
    }

    private fun testTranslate() {
        val current = stateInternal.value
        viewModelScope.launch {
            stateInternal.update { it.copy(translateTestStatus = AiTestStatus.Testing) }
            translator.testConnection(
                baseUrl = current.translateBaseUrl,
                apiKey = current.translateApiKey,
                model = current.translateModel,
            ).fold(
                onSuccess = { msg ->
                    saveConfig()
                    stateInternal.update {
                        it.copy(translateTestStatus = AiTestStatus.Success(msg))
                    }
                },
                onFailure = { error ->
                    stateInternal.update {
                        it.copy(
                            translateTestStatus = AiTestStatus.Error(
                                error.message ?: "Connection failed",
                            ),
                        )
                    }
                },
            )
        }
    }

    private fun testAsr() {
        val current = stateInternal.value
        viewModelScope.launch {
            stateInternal.update { it.copy(asrTestStatus = AiTestStatus.Testing) }
            asrClient.testConnection(
                baseUrl = current.asrBaseUrl,
                apiKey = current.asrApiKey,
            ).fold(
                onSuccess = { msg ->
                    saveConfig()
                    stateInternal.update { it.copy(asrTestStatus = AiTestStatus.Success(msg)) }
                },
                onFailure = { error ->
                    stateInternal.update {
                        it.copy(
                            asrTestStatus = AiTestStatus.Error(
                                error.message ?: "Connection failed",
                            ),
                        )
                    }
                },
            )
        }
    }

    private fun clearCache() {
        viewModelScope.launch {
            subtitleCache.clearAll()
            stateInternal.update {
                it.copy(
                    savedSubtitles = emptyList(),
                    selectedSubtitleIds = emptySet(),
                    cacheSizeBytes = 0L,
                    cacheCleared = true,
                )
            }
        }
    }

    data class Output(val navigateUp: () -> Unit)
}

data class AiSubtitleUiState(
    val translateBaseUrl: String = "",
    val translateApiKey: String = "",
    val translateModel: String = "deepseek-chat",
    val translateTargetLang: String = "Simplified Chinese",
    val bilingualMode: SubtitleBilingualMode = SubtitleBilingualMode.BILINGUAL_TOP_TRANSLATED,
    val asrBaseUrl: String = "",
    val asrApiKey: String = "",
    val asrModel: String = "whisper-large-v3-turbo",
    val asrLanguage: String = "",
    val asrAutoTranslate: Boolean = true,
    val asrProfiles: List<AsrProviderProfile> = emptyList(),
    val editingAsrProfile: AsrProviderProfile? = null,
    val isNewAsrProfile: Boolean = true,
    val saved: Boolean = false,
    val translateTestStatus: AiTestStatus = AiTestStatus.Idle,
    val asrTestStatus: AiTestStatus = AiTestStatus.Idle,
    val savedSubtitles: List<AiSubtitleEntry> = emptyList(),
    val selectedSubtitleIds: Set<String> = emptySet(),
    val cacheSizeBytes: Long = 0L,
    val cacheCleared: Boolean = false,
)

sealed interface AiTestStatus {
    data object Idle : AiTestStatus
    data object Testing : AiTestStatus
    data class Success(val message: String) : AiTestStatus
    data class Error(val message: String) : AiTestStatus
}

sealed interface AiSubtitleAction {
    data object NavigateUp : AiSubtitleAction
    data class UpdateTranslateBaseUrl(val value: String) : AiSubtitleAction
    data class UpdateTranslateApiKey(val value: String) : AiSubtitleAction
    data class UpdateTranslateModel(val value: String) : AiSubtitleAction
    data class UpdateTranslateTargetLang(val value: String) : AiSubtitleAction
    data class UpdateBilingualMode(val mode: SubtitleBilingualMode) : AiSubtitleAction
    data class ApplyTranslatePreset(val baseUrl: String, val model: String) : AiSubtitleAction
    data class UpdateAsrBaseUrl(val value: String) : AiSubtitleAction
    data class UpdateAsrApiKey(val value: String) : AiSubtitleAction
    data class UpdateAsrModel(val value: String) : AiSubtitleAction
    data class UpdateAsrLanguage(val value: String) : AiSubtitleAction
    data class UpdateAsrAutoTranslate(val enabled: Boolean) : AiSubtitleAction
    data class ApplyAsrPreset(val baseUrl: String, val model: String) : AiSubtitleAction
    data object Save : AiSubtitleAction
    data object TestTranslate : AiSubtitleAction
    data object TestAsr : AiSubtitleAction
    data object ClearCache : AiSubtitleAction
    data class OpenAddAsrNode(val preset: AsrPresetType) : AiSubtitleAction
    data class OpenEditAsrNode(val profile: AsrProviderProfile) : AiSubtitleAction
    data object DismissAsrNodeEditor : AiSubtitleAction
    data class UpdateAsrDraft(val draft: AsrProviderProfile) : AiSubtitleAction
    data object SaveAsrDraft : AiSubtitleAction
    data object TestAsrDraft : AiSubtitleAction
    data class ToggleAsrNodeEnabled(val id: String, val enabled: Boolean) : AiSubtitleAction
    data class MoveAsrNode(val id: String, val delta: Int) : AiSubtitleAction
    data class DeleteAsrNode(val id: String) : AiSubtitleAction
    data class ToggleSubtitleSelection(val id: String) : AiSubtitleAction
    data class DeleteSavedSubtitles(val ids: Set<String>) : AiSubtitleAction
    data object RefreshSavedSubtitles : AiSubtitleAction
}

enum class AsrPresetType {
    GROQ,
    SILICONFLOW,
    OPENROUTER,
    SELF_HOSTED,
}
