package dev.anilbeesetti.nextplayer.settings.screens.metadata

import androidx.lifecycle.viewModelScope
import dev.anilbeesetti.nextplayer.core.data.metadata.MetadataCoverResolver
import dev.anilbeesetti.nextplayer.core.data.metadata.MetadataRepository
import dev.anilbeesetti.nextplayer.core.data.repository.PreferencesRepository
import dev.anilbeesetti.nextplayer.core.model.MetadataMovieDetail
import dev.anilbeesetti.nextplayer.core.model.MetadataMovieSummary
import dev.anilbeesetti.nextplayer.core.model.MetadataProviderConfig
import dev.anilbeesetti.nextplayer.core.model.MetadataProviderType
import dev.anilbeesetti.nextplayer.core.model.MetadataUnauthorizedException
import dev.anilbeesetti.nextplayer.core.ui.base.MviViewModel
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.core.annotation.InjectedParam
import org.koin.core.annotation.KoinViewModel

@KoinViewModel
class MetadataPreferencesViewModel(
    private val preferencesRepository: PreferencesRepository,
    private val metadataRepository: MetadataRepository,
    private val metadataCoverResolver: MetadataCoverResolver,
    @InjectedParam internal var output: Output,
) : MviViewModel<MetadataUiState, MetadataAction>() {

    private val stateInternal = MutableStateFlow(MetadataUiState())
    override val state: StateFlow<MetadataUiState> = stateInternal.asStateFlow()

    private var searchJob: Job? = null
    private var detailJob: Job? = null

    init {
        viewModelScope.launch {
            val prefs = preferencesRepository.applicationPreferences.first()
            val defaults = MetadataConfigDefaults.current
            val existingProviders = prefs.metadataProviders.ifEmpty {
                if (prefs.metadataServerUrl.isNotBlank()) {
                    listOf(
                        MetadataProviderConfig(
                            id = "custom-default",
                            name = "Custom Server",
                            type = MetadataProviderType.CUSTOM_REST,
                            baseUrl = prefs.metadataServerUrl,
                            apiKey = prefs.metadataToken,
                            enabled = true,
                        ),
                    )
                } else {
                    emptyList()
                }
            }

            val shouldPrefillDefaults = existingProviders.isEmpty() && defaults.isConfigured
            if (shouldPrefillDefaults) {
                val prefilled = MetadataProviderConfig(
                    id = "custom-default",
                    name = "Custom Server",
                    type = MetadataProviderType.CUSTOM_REST,
                    baseUrl = defaults.serverUrl,
                    apiKey = defaults.token,
                    enabled = true,
                )
                preferencesRepository.updateApplicationPreferences {
                    it.copy(
                        metadataEnabled = true,
                        metadataServerUrl = defaults.serverUrl,
                        metadataToken = defaults.token,
                        metadataProviders = listOf(prefilled),
                    )
                }
                stateInternal.update {
                    it.copy(
                        enabled = true,
                        autoCoverEnabled = prefs.metadataAutoCover,
                        providers = listOf(prefilled),
                        serverUrl = defaults.serverUrl,
                        token = defaults.token,
                        savedMessage = true,
                    )
                }
            } else {
                stateInternal.update {
                    it.copy(
                        enabled = prefs.metadataEnabled,
                        autoCoverEnabled = prefs.metadataAutoCover,
                        providers = existingProviders,
                        serverUrl = prefs.metadataServerUrl,
                        token = prefs.metadataToken,
                    )
                }
            }
        }
    }

    override fun onAction(action: MetadataAction) {
        when (action) {
            MetadataAction.NavigateUp -> output.navigateUp()

            is MetadataAction.UpdateEnabled -> {
                stateInternal.update { it.copy(enabled = action.enabled) }
                viewModelScope.launch {
                    preferencesRepository.updateApplicationPreferences {
                        it.copy(metadataEnabled = action.enabled)
                    }
                }
            }

            is MetadataAction.UpdateAutoCover -> {
                stateInternal.update {
                    it.copy(
                        autoCoverEnabled = action.enabled,
                        cacheCleared = false,
                    )
                }
                viewModelScope.launch {
                    preferencesRepository.updateApplicationPreferences {
                        it.copy(metadataAutoCover = action.enabled)
                    }
                }
            }

            MetadataAction.ClearCoverCache -> {
                viewModelScope.launch {
                    metadataCoverResolver.clearCache()
                    stateInternal.update { it.copy(cacheCleared = true) }
                }
            }

            is MetadataAction.OpenAddProvider -> {
                val draft = if (action.type == MetadataProviderType.TMDB) {
                    MetadataProviderConfig(
                        id = UUID.randomUUID().toString(),
                        name = "TMDB",
                        type = MetadataProviderType.TMDB,
                        baseUrl = MetadataProviderConfig.DEFAULT_TMDB_BASE_URL,
                        apiKey = "",
                        language = "zh-CN",
                        enabled = true,
                    )
                } else {
                    MetadataProviderConfig(
                        id = UUID.randomUUID().toString(),
                        name = "Custom Server",
                        type = MetadataProviderType.CUSTOM_REST,
                        baseUrl = "",
                        apiKey = "",
                        language = "",
                        enabled = true,
                    )
                }
                stateInternal.update {
                    it.copy(
                        editingProvider = draft,
                        isNewProvider = true,
                        connectionStatus = MetadataConnectionState.Idle,
                    )
                }
            }

            is MetadataAction.OpenEditProvider -> {
                stateInternal.update {
                    it.copy(
                        editingProvider = action.provider,
                        isNewProvider = false,
                        connectionStatus = MetadataConnectionState.Idle,
                    )
                }
            }

            MetadataAction.DismissProviderEditor -> {
                stateInternal.update {
                    it.copy(
                        editingProvider = null,
                        connectionStatus = MetadataConnectionState.Idle,
                    )
                }
            }

            is MetadataAction.UpdateDraft -> {
                stateInternal.update {
                    it.copy(
                        editingProvider = action.draft,
                        connectionStatus = MetadataConnectionState.Idle,
                    )
                }
            }

            MetadataAction.SaveDraftProvider -> saveDraftProvider()

            MetadataAction.TestDraftConnection -> testDraftConnection()

            is MetadataAction.ToggleProviderEnabled -> toggleProviderEnabled(
                providerId = action.providerId,
                enabled = action.enabled,
            )

            is MetadataAction.DeleteProvider -> deleteProvider(action.providerId)

            is MetadataAction.UpdateSearchQuery -> {
                stateInternal.update { it.copy(searchQuery = action.query) }
            }

            MetadataAction.SearchMovies -> searchMovies()

            is MetadataAction.OpenMovieDetail -> loadMovieDetail(action.summary)

            MetadataAction.DismissMovieDetail -> {
                stateInternal.update {
                    it.copy(
                        selectedDetail = null,
                        detailLoading = false,
                        detailError = null,
                    )
                }
            }
        }
    }

    fun buildPosterUrl(summary: MetadataMovieSummary): String? {
        if (summary.thumbUrl.contains(
                "image.tmdb.org",
                ignoreCase = true,
            ) ||
            summary.coverUrl.contains(
                "image.tmdb.org",
                ignoreCase = true,
            )
        ) {
            return summary.thumbUrl.ifBlank { summary.coverUrl }.ifBlank { null }
        }
        val serverBase = stateInternal.value.providers
            .firstOrNull { it.id == summary.sourceConfigId }
            ?.baseUrl
        return metadataRepository.buildPrimaryImageUrl(
            provider = summary.provider,
            id = summary.id,
            sourceUrl = summary.thumbUrl.ifBlank { summary.coverUrl }.ifBlank { null },
            serverBaseUrl = serverBase,
        ) ?: summary.thumbUrl.ifBlank { summary.coverUrl }.ifBlank { null }
    }

    fun buildBackdropUrl(detail: MetadataMovieDetail): String? {
        if (detail.bigCoverUrl.contains(
                "image.tmdb.org",
                ignoreCase = true,
            ) ||
            detail.coverUrl.contains(
                "image.tmdb.org",
                ignoreCase = true,
            )
        ) {
            return detail.bigCoverUrl.ifBlank { detail.coverUrl }.ifBlank { null }
        }
        return metadataRepository.buildBackdropImageUrl(
            provider = detail.provider,
            id = detail.id,
            sourceUrl = detail.bigCoverUrl
                .ifBlank { detail.coverUrl }
                .ifBlank { detail.thumbUrl }
                .ifBlank { null },
        ) ?: detail.bigCoverUrl.ifBlank { detail.coverUrl }.ifBlank { null }
    }

    private fun saveDraftProvider() {
        val draft = stateInternal.value.editingProvider ?: return
        val cleaned = draft.copy(
            name = draft.name.trim().ifBlank {
                if (draft.type == MetadataProviderType.TMDB) "TMDB" else "Custom Server"
            },
            baseUrl = draft.baseUrl.trim().trimEnd('/'),
            apiKey = draft.apiKey.trim(),
            language = draft.language.trim(),
        )
        if (cleaned.baseUrl.isBlank()) return

        val currentList = stateInternal.value.providers
        val updatedList = if (currentList.any { it.id == cleaned.id }) {
            currentList.map { if (it.id == cleaned.id) cleaned else it }
        } else {
            currentList + cleaned
        }

        persistProviders(
            updatedList,
            closeEditor = true,
            autoEnable = true,
        )
    }

    private fun toggleProviderEnabled(providerId: String, enabled: Boolean) {
        val updatedList = stateInternal.value.providers.map {
            if (it.id == providerId) it.copy(enabled = enabled) else it
        }
        persistProviders(
            updatedList,
            closeEditor = false,
            autoEnable = false,
        )
    }

    private fun deleteProvider(providerId: String) {
        val updatedList = stateInternal.value.providers.filterNot { it.id == providerId }
        persistProviders(
            updatedList,
            closeEditor = true,
            autoEnable = false,
        )
    }

    private fun persistProviders(
        updatedList: List<MetadataProviderConfig>,
        closeEditor: Boolean,
        autoEnable: Boolean,
    ) {
        val primaryCustom = updatedList.firstOrNull {
            it.enabled && it.type == MetadataProviderType.CUSTOM_REST
        }
        viewModelScope.launch {
            preferencesRepository.updateApplicationPreferences { prefs ->
                prefs.copy(
                    metadataEnabled = if (autoEnable) true else prefs.metadataEnabled,
                    metadataProviders = updatedList,
                    metadataServerUrl = primaryCustom?.baseUrl.orEmpty(),
                    metadataToken = primaryCustom?.apiKey.orEmpty(),
                )
            }
            metadataCoverResolver.clearCache()
            stateInternal.update {
                it.copy(
                    enabled = if (autoEnable) true else it.enabled,
                    providers = updatedList,
                    serverUrl = primaryCustom?.baseUrl.orEmpty(),
                    token = primaryCustom?.apiKey.orEmpty(),
                    editingProvider = if (closeEditor) null else it.editingProvider,
                    savedMessage = true,
                )
            }
        }
    }

    private fun testDraftConnection() {
        val draft = stateInternal.value.editingProvider ?: return
        viewModelScope.launch {
            stateInternal.update {
                it.copy(connectionStatus = MetadataConnectionState.Testing)
            }
            metadataRepository.testProviderConnection(draft).fold(
                onSuccess = { sources ->
                    stateInternal.update {
                        it.copy(connectionStatus = MetadataConnectionState.Connected(sources))
                    }
                },
                onFailure = { error ->
                    val status = if (error is MetadataUnauthorizedException) {
                        MetadataConnectionState.Unauthorized
                    } else {
                        MetadataConnectionState.Error(error.message ?: "Connection failed")
                    }
                    stateInternal.update { it.copy(connectionStatus = status) }
                },
            )
        }
    }

    private fun searchMovies() {
        val query = stateInternal.value.searchQuery.trim()
        if (query.isEmpty()) return
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            stateInternal.update {
                it.copy(
                    isSearching = true,
                    searchError = null,
                    hasSearched = true,
                )
            }
            metadataRepository.searchAcrossProviders(query = query).fold(
                onSuccess = { movies ->
                    stateInternal.update {
                        it.copy(
                            isSearching = false,
                            searchResults = movies,
                        )
                    }
                },
                onFailure = { error ->
                    stateInternal.update {
                        it.copy(
                            isSearching = false,
                            searchResults = emptyList(),
                            searchError = error.message ?: "Search failed",
                        )
                    }
                },
            )
        }
    }

    private fun loadMovieDetail(summary: MetadataMovieSummary) {
        detailJob?.cancel()
        detailJob = viewModelScope.launch {
            stateInternal.update {
                it.copy(
                    detailLoading = true,
                    detailError = null,
                    selectedDetail = MetadataMovieDetail(
                        id = summary.id,
                        provider = summary.provider,
                        number = summary.number,
                        title = summary.title,
                        actors = summary.actors,
                        releaseDate = summary.releaseDate,
                        score = summary.score,
                        thumbUrl = summary.thumbUrl,
                        coverUrl = summary.coverUrl,
                    ),
                )
            }
            metadataRepository.getDetailForSummary(summary).fold(
                onSuccess = { detail ->
                    stateInternal.update {
                        it.copy(
                            detailLoading = false,
                            selectedDetail = detail,
                        )
                    }
                },
                onFailure = { error ->
                    stateInternal.update {
                        it.copy(
                            detailLoading = false,
                            detailError = error.message,
                        )
                    }
                },
            )
        }
    }

    data class Output(val navigateUp: () -> Unit)
}

data class MetadataUiState(
    val enabled: Boolean = false,
    val autoCoverEnabled: Boolean = false,
    val cacheCleared: Boolean = false,
    val providers: List<MetadataProviderConfig> = emptyList(),
    val editingProvider: MetadataProviderConfig? = null,
    val isNewProvider: Boolean = true,
    val serverUrl: String = "",
    val token: String = "",
    val savedMessage: Boolean = false,
    val connectionStatus: MetadataConnectionState = MetadataConnectionState.Idle,
    val searchQuery: String = "",
    val isSearching: Boolean = false,
    val hasSearched: Boolean = false,
    val searchResults: List<MetadataMovieSummary> = emptyList(),
    val searchError: String? = null,
    val selectedDetail: MetadataMovieDetail? = null,
    val detailLoading: Boolean = false,
    val detailError: String? = null,
)

sealed interface MetadataConnectionState {
    data object Idle : MetadataConnectionState
    data object Testing : MetadataConnectionState
    data class Connected(val providers: List<String>) : MetadataConnectionState
    data object Unauthorized : MetadataConnectionState
    data class Error(val message: String) : MetadataConnectionState
}

sealed interface MetadataAction {
    data object NavigateUp : MetadataAction
    data class UpdateEnabled(val enabled: Boolean) : MetadataAction
    data class UpdateAutoCover(val enabled: Boolean) : MetadataAction
    data object ClearCoverCache : MetadataAction
    data class OpenAddProvider(val type: MetadataProviderType) : MetadataAction
    data class OpenEditProvider(val provider: MetadataProviderConfig) : MetadataAction
    data object DismissProviderEditor : MetadataAction
    data class UpdateDraft(val draft: MetadataProviderConfig) : MetadataAction
    data object SaveDraftProvider : MetadataAction
    data object TestDraftConnection : MetadataAction
    data class ToggleProviderEnabled(val providerId: String, val enabled: Boolean) : MetadataAction
    data class DeleteProvider(val providerId: String) : MetadataAction
    data class UpdateSearchQuery(val query: String) : MetadataAction
    data object SearchMovies : MetadataAction
    data class OpenMovieDetail(val summary: MetadataMovieSummary) : MetadataAction
    data object DismissMovieDetail : MetadataAction
}
