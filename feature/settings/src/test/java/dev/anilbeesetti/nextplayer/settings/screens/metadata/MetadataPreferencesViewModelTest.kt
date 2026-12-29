package dev.anilbeesetti.nextplayer.settings.screens.metadata

import dev.anilbeesetti.nextplayer.core.data.metadata.MetadataCoverResolver
import dev.anilbeesetti.nextplayer.core.data.metadata.MetadataRepository
import dev.anilbeesetti.nextplayer.core.data.repository.fake.FakePreferencesRepository
import dev.anilbeesetti.nextplayer.core.model.MetadataMovieDetail
import dev.anilbeesetti.nextplayer.core.model.MetadataMovieSummary
import dev.anilbeesetti.nextplayer.core.model.MetadataProviderConfig
import dev.anilbeesetti.nextplayer.core.model.MetadataProviderType
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MetadataPreferencesViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val preferences = FakePreferencesRepository()
    private val metadataRepository = FakeMetadataRepository()
    private val tempCacheDir = Files.createTempDirectory("metadata_vm_test").toFile()
    private val coverResolver = MetadataCoverResolver.createForTesting(
        cacheDir = tempCacheDir,
        metadataRepository = metadataRepository,
        preferencesRepository = preferences,
        ioDispatcher = dispatcher,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher = dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        MetadataConfigDefaults.current = MetadataDefaultConfig(
            serverUrl = "",
            token = "",
        )
        tempCacheDir.deleteRecursively()
    }

    @Test
    fun firstOpenPrefillsAndPersistsConfiguredDefaults() = runTest(context = dispatcher) {
        MetadataConfigDefaults.current = MetadataDefaultConfig(
            serverUrl = "https://metadata.example.com",
            token = "prefilled-token",
        )

        val viewModel = createViewModel()
        advanceUntilIdle()

        val state = viewModel.state.value
        assertTrue(state.enabled)
        assertEquals(
            "https://metadata.example.com",
            state.serverUrl,
        )
        assertEquals(
            "prefilled-token",
            state.token,
        )
        assertEquals(
            1,
            state.providers.size,
        )
        assertTrue(state.savedMessage)

        val stored = preferences.applicationPreferences.value
        assertTrue(stored.metadataEnabled)
        assertEquals(
            "https://metadata.example.com",
            stored.metadataServerUrl,
        )
        assertEquals(
            "prefilled-token",
            stored.metadataToken,
        )
        assertEquals(
            1,
            stored.metadataProviders.size,
        )
    }

    @Test
    fun existingConfigurationIsNotOverwrittenByDefaults() = runTest(context = dispatcher) {
        preferences.updateApplicationPreferences {
            it.copy(
                metadataEnabled = false,
                metadataServerUrl = "https://old.example.com",
                metadataToken = "old-token",
            )
        }
        MetadataConfigDefaults.current = MetadataDefaultConfig(
            serverUrl = "https://metadata.example.com",
            token = "prefilled-token",
        )

        val viewModel = createViewModel()
        advanceUntilIdle()

        val state = viewModel.state.value
        assertFalse(state.enabled)
        assertEquals(
            "https://old.example.com",
            state.serverUrl,
        )
        assertEquals(
            "old-token",
            state.token,
        )

        val stored = preferences.applicationPreferences.value
        assertEquals(
            "https://old.example.com",
            stored.metadataServerUrl,
        )
        assertEquals(
            "old-token",
            stored.metadataToken,
        )
    }

    @Test
    fun withoutDefaultsFormStaysEmptyAndDisabled() = runTest(context = dispatcher) {
        MetadataConfigDefaults.current = MetadataDefaultConfig(
            serverUrl = "",
            token = "",
        )

        val viewModel = createViewModel()
        advanceUntilIdle()

        val state = viewModel.state.value
        assertFalse(state.enabled)
        assertEquals(
            "",
            state.serverUrl,
        )
        assertEquals(
            "",
            state.token,
        )
        assertTrue(state.providers.isEmpty())
        assertFalse(state.savedMessage)
    }

    @Test
    fun addToggleAndDeleteMultipleMetadataProviders() = runTest(context = dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        // Add TMDB provider
        viewModel.onAction(MetadataAction.OpenAddProvider(MetadataProviderType.TMDB))
        val draft = viewModel.state.value.editingProvider
        assertNotNull(draft)
        viewModel.onAction(
            MetadataAction.UpdateDraft(
                draft!!.copy(
                    name = "TMDB Official",
                    apiKey = "test-tmdb-api-key",
                ),
            ),
        )
        viewModel.onAction(MetadataAction.SaveDraftProvider)
        advanceUntilIdle()

        assertEquals(
            1,
            viewModel.state.value.providers.size,
        )
        val saved = viewModel.state.value.providers.first()
        assertEquals(
            MetadataProviderType.TMDB,
            saved.type,
        )
        assertEquals(
            "TMDB Official",
            saved.name,
        )
        assertTrue(saved.enabled)

        // Toggle provider off
        viewModel.onAction(
            MetadataAction.ToggleProviderEnabled(
                saved.id,
                false,
            ),
        )
        advanceUntilIdle()
        assertFalse(viewModel.state.value.providers.first().enabled)

        // Delete provider
        viewModel.onAction(MetadataAction.DeleteProvider(saved.id))
        advanceUntilIdle()
        assertTrue(viewModel.state.value.providers.isEmpty())
    }

    @Test
    fun updateAutoCoverAndClearCacheUpdatesStateAndPreferences() = runTest(context = dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onAction(MetadataAction.UpdateAutoCover(true))
        advanceUntilIdle()
        assertTrue(viewModel.state.value.autoCoverEnabled)
        assertTrue(preferences.applicationPreferences.value.metadataAutoCover)

        viewModel.onAction(MetadataAction.ClearCoverCache)
        advanceUntilIdle()
        assertTrue(viewModel.state.value.cacheCleared)
    }

    private fun createViewModel() = MetadataPreferencesViewModel(
        preferencesRepository = preferences,
        metadataRepository = metadataRepository,
        metadataCoverResolver = coverResolver,
        output = MetadataPreferencesViewModel.Output(navigateUp = {}),
    )

    private class FakeMetadataRepository : MetadataRepository {
        override suspend fun testProviderConnection(
            config: MetadataProviderConfig,
        ): Result<List<String>> = Result.success(listOf(config.name))

        override suspend fun testConnection(
            serverUrl: String,
            token: String,
        ): Result<List<String>> = Result.success(emptyList())

        override suspend fun searchAcrossProviders(
            query: String,
            year: Int?,
        ): Result<List<MetadataMovieSummary>> = Result.success(emptyList())

        override suspend fun searchMovies(
            query: String,
            provider: String,
            fallback: Boolean,
        ): Result<List<MetadataMovieSummary>> = Result.success(emptyList())

        override suspend fun getDetailForSummary(
            summary: MetadataMovieSummary,
        ): Result<MetadataMovieDetail> = Result.failure(UnsupportedOperationException())

        override suspend fun getMovieDetail(
            provider: String,
            id: String,
            lazy: Boolean,
        ): Result<MetadataMovieDetail> = Result.failure(UnsupportedOperationException())

        override fun buildPrimaryImageUrl(
            provider: String,
            id: String,
            sourceUrl: String?,
            serverBaseUrl: String?,
        ): String? = null

        override fun buildThumbImageUrl(
            provider: String,
            id: String,
            sourceUrl: String?,
            serverBaseUrl: String?,
        ): String? = null

        override fun buildBackdropImageUrl(
            provider: String,
            id: String,
            sourceUrl: String?,
            serverBaseUrl: String?,
        ): String? = null
    }
}
