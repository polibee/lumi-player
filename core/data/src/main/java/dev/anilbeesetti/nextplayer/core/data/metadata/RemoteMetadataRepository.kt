package dev.anilbeesetti.nextplayer.core.data.metadata

import dev.anilbeesetti.nextplayer.core.common.di.DiQualifiers
import dev.anilbeesetti.nextplayer.core.data.repository.PreferencesRepository
import dev.anilbeesetti.nextplayer.core.model.MetadataApiException
import dev.anilbeesetti.nextplayer.core.model.MetadataMovieDetail
import dev.anilbeesetti.nextplayer.core.model.MetadataMovieSummary
import dev.anilbeesetti.nextplayer.core.model.MetadataProviderConfig
import dev.anilbeesetti.nextplayer.core.model.MetadataProviderType
import dev.anilbeesetti.nextplayer.core.model.MetadataUnauthorizedException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.koin.core.annotation.Named
import org.koin.core.annotation.Single

@Single(binds = [MetadataRepository::class])
class RemoteMetadataRepository(
    private val okHttpClient: OkHttpClient,
    private val preferencesRepository: PreferencesRepository,
    private val tmdbClient: TmdbMetadataClient,
    @Named(DiQualifiers.IO_DISPATCHER) private val ioDispatcher: CoroutineDispatcher,
) : MetadataRepository {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
    }

    override suspend fun testProviderConnection(
        config: MetadataProviderConfig,
    ): Result<List<String>> = when (config.type) {
        MetadataProviderType.TMDB -> tmdbClient.testConnection(config)

        MetadataProviderType.CUSTOM_REST -> testConnection(
            serverUrl = config.baseUrl,
            token = config.apiKey,
        )
    }

    override suspend fun testConnection(serverUrl: String, token: String): Result<List<String>> =
        withContext(ioDispatcher) {
            runCatching {
                val baseUrl = MetadataAuthInterceptor.normalizeBaseUrl(serverUrl)
                    ?: throw IllegalArgumentException("Invalid metadata server URL")
                val url = "$baseUrl/v1/providers".toHttpUrl()
                val requestBuilder = Request.Builder().url(url).get()
                val trimmedToken = token.trim()
                if (trimmedToken.isNotEmpty()) {
                    requestBuilder.header(
                        MetadataAuthInterceptor.HEADER_AUTHORIZATION,
                        "${MetadataAuthInterceptor.BEARER_PREFIX}$trimmedToken",
                    )
                }

                val dataElement = executeAndExtractData(requestBuilder.build())
                parseProviders(dataElement)
            }
        }

    override suspend fun searchAcrossProviders(
        query: String,
        year: Int?,
    ): Result<List<MetadataMovieSummary>> = withContext(ioDispatcher) {
        runCatching {
            val activeProviders = resolveActiveProviders()
            if (activeProviders.isEmpty()) {
                throw IllegalStateException("No enabled metadata providers configured")
            }
            val aggregated = mutableListOf<MetadataMovieSummary>()
            var lastError: Throwable? = null

            for (config in activeProviders) {
                currentCoroutineContext().ensureActive()
                val res = when (config.type) {
                    MetadataProviderType.TMDB -> tmdbClient.searchMedia(
                        config = config,
                        query = query,
                        year = year,
                    )

                    MetadataProviderType.CUSTOM_REST -> searchCustomServer(
                        config = config,
                        query = query,
                    )
                }
                res.fold(
                    onSuccess = { aggregated.addAll(it) },
                    onFailure = {
                        if (it is CancellationException) throw it
                        lastError = it
                    },
                )
            }

            if (aggregated.isEmpty() && lastError != null) {
                throw lastError
            }
            aggregated
        }
    }

    override suspend fun searchMovies(
        query: String,
        provider: String,
        fallback: Boolean,
    ): Result<List<MetadataMovieSummary>> = withContext(ioDispatcher) {
        runCatching {
            val baseUrl = requireConfiguredBaseUrl()
            val url = "$baseUrl/v1/movies/search".toHttpUrl().newBuilder()
                .addQueryParameter(
                    "q",
                    query.trim(),
                )
                .addQueryParameter(
                    "provider",
                    provider.trim(),
                )
                .addQueryParameter(
                    "fallback",
                    fallback.toString(),
                )
                .build()
            val request = Request.Builder().url(url).get().build()
            val dataElement = executeAndExtractData(request)
            if (dataElement == null) {
                emptyList()
            } else {
                json.decodeFromJsonElement<List<MetadataMovieSummary>>(dataElement)
            }
        }
    }

    override suspend fun getDetailForSummary(
        summary: MetadataMovieSummary,
    ): Result<MetadataMovieDetail> = withContext(ioDispatcher) {
        val config = resolveActiveProviders().firstOrNull { it.id == summary.sourceConfigId }
        if (config != null && config.type == MetadataProviderType.TMDB) {
            return@withContext tmdbClient.getMediaDetail(
                config = config,
                mediaType = summary.mediaType,
                id = summary.id,
            )
        }
        if (config != null && config.type == MetadataProviderType.CUSTOM_REST) {
            return@withContext getCustomMovieDetail(
                config = config,
                provider = summary.provider,
                id = summary.id,
            )
        }
        getMovieDetail(
            provider = summary.provider,
            id = summary.id,
        )
    }

    override suspend fun getMovieDetail(
        provider: String,
        id: String,
        lazy: Boolean,
    ): Result<MetadataMovieDetail> = withContext(ioDispatcher) {
        runCatching {
            val baseUrl = requireConfiguredBaseUrl()
            val url = "$baseUrl/v1/movies".toHttpUrl().newBuilder()
                .addPathSegment(provider)
                .addPathSegment(id)
                .addQueryParameter(
                    "lazy",
                    lazy.toString(),
                )
                .build()
            val request = Request.Builder().url(url).get().build()
            val dataElement = executeAndExtractData(request)
                ?: throw MetadataApiException(
                    404,
                    "Metadata not found",
                )
            json.decodeFromJsonElement<MetadataMovieDetail>(dataElement)
        }
    }

    override fun buildPrimaryImageUrl(
        provider: String,
        id: String,
        sourceUrl: String?,
        serverBaseUrl: String?,
    ): String? = buildImageUrl(
        type = "primary",
        provider = provider,
        id = id,
        sourceUrl = sourceUrl,
        autoCrop = true,
        serverBaseUrl = serverBaseUrl,
    )

    override fun buildThumbImageUrl(
        provider: String,
        id: String,
        sourceUrl: String?,
        serverBaseUrl: String?,
    ): String? = buildImageUrl(
        type = "thumb",
        provider = provider,
        id = id,
        sourceUrl = sourceUrl,
        autoCrop = false,
        serverBaseUrl = serverBaseUrl,
    )

    override fun buildBackdropImageUrl(
        provider: String,
        id: String,
        sourceUrl: String?,
        serverBaseUrl: String?,
    ): String? = buildImageUrl(
        type = "backdrop",
        provider = provider,
        id = id,
        sourceUrl = sourceUrl,
        autoCrop = false,
        serverBaseUrl = serverBaseUrl,
    )

    private fun searchCustomServer(
        config: MetadataProviderConfig,
        query: String,
    ): Result<List<MetadataMovieSummary>> = runCatching {
        val baseUrl = MetadataAuthInterceptor.normalizeBaseUrl(config.baseUrl)
            ?: throw IllegalArgumentException("Invalid metadata server URL")
        val url = "$baseUrl/v1/movies/search".toHttpUrl().newBuilder()
            .addQueryParameter(
                "q",
                query.trim(),
            )
            .addQueryParameter(
                "fallback",
                "true",
            )
            .build()
        val builder = Request.Builder().url(url).get()
        if (config.apiKey.isNotBlank()) {
            builder.header(
                MetadataAuthInterceptor.HEADER_AUTHORIZATION,
                "${MetadataAuthInterceptor.BEARER_PREFIX}${config.apiKey.trim()}",
            )
        }
        val dataElement = executeAndExtractData(builder.build()) ?: return@runCatching emptyList()
        json.decodeFromJsonElement<List<MetadataMovieSummary>>(dataElement).map { item ->
            item.copy(sourceConfigId = config.id)
        }
    }

    private fun getCustomMovieDetail(
        config: MetadataProviderConfig,
        provider: String,
        id: String,
    ): Result<MetadataMovieDetail> = runCatching {
        val baseUrl = MetadataAuthInterceptor.normalizeBaseUrl(config.baseUrl)
            ?: throw IllegalArgumentException("Invalid metadata server URL")
        val url = "$baseUrl/v1/movies".toHttpUrl().newBuilder()
            .addPathSegment(provider)
            .addPathSegment(id)
            .addQueryParameter(
                "lazy",
                "true",
            )
            .build()
        val builder = Request.Builder().url(url).get()
        if (config.apiKey.isNotBlank()) {
            builder.header(
                MetadataAuthInterceptor.HEADER_AUTHORIZATION,
                "${MetadataAuthInterceptor.BEARER_PREFIX}${config.apiKey.trim()}",
            )
        }
        val dataElement = executeAndExtractData(builder.build())
            ?: throw MetadataApiException(
                404,
                "Metadata not found",
            )
        json.decodeFromJsonElement<MetadataMovieDetail>(dataElement)
    }

    private fun resolveActiveProviders(): List<MetadataProviderConfig> {
        val prefs = preferencesRepository.applicationPreferences.value
        val configured = prefs.metadataProviders.filter { it.enabled && it.baseUrl.isNotBlank() }
        if (configured.isNotEmpty()) return configured
        if (prefs.metadataServerUrl.isNotBlank()) {
            return listOf(
                MetadataProviderConfig(
                    id = "legacy-custom",
                    name = "Custom Server",
                    type = MetadataProviderType.CUSTOM_REST,
                    baseUrl = prefs.metadataServerUrl,
                    apiKey = prefs.metadataToken,
                    enabled = true,
                ),
            )
        }
        return emptyList()
    }

    private fun buildImageUrl(
        type: String,
        provider: String,
        id: String,
        sourceUrl: String?,
        autoCrop: Boolean,
        serverBaseUrl: String?,
    ): String? {
        // Direct TMDB or external image URLs don't need custom server proxying.
        if (!sourceUrl.isNullOrBlank() && sourceUrl.contains(
                "image.tmdb.org",
                ignoreCase = true,
            )
        ) {
            return sourceUrl
        }
        val rawBase = serverBaseUrl
            ?: preferencesRepository.applicationPreferences.value.metadataProviders
                .firstOrNull { it.enabled && it.type == MetadataProviderType.CUSTOM_REST }
                ?.baseUrl
            ?: preferencesRepository.applicationPreferences.value.metadataServerUrl
        val baseUrl = MetadataAuthInterceptor.normalizeBaseUrl(rawBase) ?: return sourceUrl
        if (provider.isBlank() || id.isBlank()) return sourceUrl

        val builder = "$baseUrl/v1/images".toHttpUrl().newBuilder()
            .addPathSegment(type)
            .addPathSegment(provider)
            .addPathSegment(id)
        if (!sourceUrl.isNullOrBlank()) {
            builder.addQueryParameter(
                "url",
                sourceUrl,
            )
        }
        if (autoCrop) {
            builder.addQueryParameter(
                "auto",
                "true",
            )
            builder.addQueryParameter(
                "quality",
                "90",
            )
        }
        return builder.build().toString()
    }

    private fun requireConfiguredBaseUrl(): String {
        val prefs = preferencesRepository.applicationPreferences.value
        val raw = prefs.metadataProviders
            .firstOrNull { it.enabled && it.type == MetadataProviderType.CUSTOM_REST }
            ?.baseUrl
            ?: prefs.metadataServerUrl
        return MetadataAuthInterceptor.normalizeBaseUrl(raw)
            ?: throw IllegalStateException("Metadata server URL is not configured")
    }

    private fun executeAndExtractData(request: Request): JsonElement? {
        okHttpClient.newCall(request).execute().use { response ->
            val bodyString = response.body?.string().orEmpty()
            if (response.code == 401) {
                throw MetadataUnauthorizedException()
            }
            if (!response.isSuccessful) {
                val errorMessage = extractErrorMessage(bodyString)
                    ?: "HTTP ${response.code}: ${response.message}"
                throw MetadataApiException(
                    response.code,
                    errorMessage,
                )
            }
            if (bodyString.isBlank()) return null

            val root = json.parseToJsonElement(bodyString)
            if (root is JsonObject) {
                val errorField = root["error"]
                if (errorField is JsonObject) {
                    val msg = errorField["message"]?.jsonPrimitive?.contentOrNull
                    if (!msg.isNullOrBlank()) {
                        throw MetadataApiException(
                            response.code,
                            msg,
                        )
                    }
                } else if (errorField is JsonPrimitive && errorField !is JsonNull &&
                    !errorField.contentOrNull.isNullOrBlank()
                ) {
                    throw MetadataApiException(
                        response.code,
                        errorField.content,
                    )
                }
                if (root.containsKey("data")) {
                    val data = root["data"]
                    return if (data is JsonNull) null else data
                }
            }
            return root
        }
    }

    private fun extractErrorMessage(body: String): String? {
        if (body.isBlank()) return null
        return runCatching {
            val obj = json.parseToJsonElement(body).jsonObject
            val err = obj["error"]
            when (err) {
                is JsonObject -> err["message"]?.jsonPrimitive?.contentOrNull
                is JsonPrimitive -> err.contentOrNull
                else -> obj["message"]?.jsonPrimitive?.contentOrNull
            }
        }.getOrNull()
    }

    private fun parseProviders(element: JsonElement?): List<String> {
        if (element == null) return emptyList()
        return when (element) {
            is JsonObject -> {
                // Handles categorized provider maps or flat maps of provider names.
                val providers = element.values.flatMap { value ->
                    when (value) {
                        is JsonObject -> value.keys.toList()
                        is JsonArray -> value.mapNotNull { it.jsonPrimitive.contentOrNull }
                        else -> emptyList()
                    }
                }
                providers.distinct().ifEmpty { element.keys.toList() }
            }

            is JsonArray -> element.mapNotNull { it.jsonPrimitive.contentOrNull }

            else -> emptyList()
        }
    }
}
