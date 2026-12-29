package dev.anilbeesetti.nextplayer.core.data.metadata

import dev.anilbeesetti.nextplayer.core.common.di.DiQualifiers
import dev.anilbeesetti.nextplayer.core.model.MetadataApiException
import dev.anilbeesetti.nextplayer.core.model.MetadataMovieDetail
import dev.anilbeesetti.nextplayer.core.model.MetadataMovieSummary
import dev.anilbeesetti.nextplayer.core.model.MetadataProviderConfig
import dev.anilbeesetti.nextplayer.core.model.MetadataUnauthorizedException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.koin.core.annotation.Named
import org.koin.core.annotation.Single

/**
 * Official TMDB v3 REST API client supporting both v4 Read Access Token (`Authorization: Bearer`)
 * and v3 API Key (`?api_key=`). Defaults to `include_adult=false`.
 */
@Single
class TmdbMetadataClient(
    private val okHttpClient: OkHttpClient,
    @Named(DiQualifiers.IO_DISPATCHER) private val ioDispatcher: CoroutineDispatcher,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun testConnection(config: MetadataProviderConfig): Result<List<String>> =
        withContext(ioDispatcher) {
            runCatching {
                val base = normalizeTmdbBase(config.baseUrl)
                val request = buildTmdbRequest(
                    url = "$base/configuration",
                    apiKey = config.apiKey,
                )
                executeJson(request)
                listOf(
                    "TMDB Movies",
                    "TMDB TV",
                )
            }
        }

    suspend fun searchMedia(
        config: MetadataProviderConfig,
        query: String,
        year: Int? = null,
    ): Result<List<MetadataMovieSummary>> = withContext(ioDispatcher) {
        runCatching {
            val base = normalizeTmdbBase(config.baseUrl)
            val lang = config.language.trim().ifBlank { "zh-CN" }
            val endpoint = if (year != null) "$base/search/movie" else "$base/search/multi"
            val urlBuilder = endpoint.toHttpUrl().newBuilder()
                .addQueryParameter(
                    "query",
                    query.trim(),
                )
                .addQueryParameter(
                    "language",
                    lang,
                )
                .addQueryParameter(
                    "include_adult",
                    "false",
                )
            if (year != null) {
                urlBuilder.addQueryParameter(
                    "year",
                    year.toString(),
                )
            }

            val request = buildTmdbRequest(
                url = urlBuilder.build().toString(),
                apiKey = config.apiKey,
            )
            val root = executeJson(request)
            val results = root["results"]?.jsonArray ?: JsonArray(emptyList())
            results.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val mediaType = obj["media_type"]?.jsonPrimitive?.contentOrNull
                    ?: if (year != null) "movie" else "movie"
                if (mediaType != "movie" && mediaType != "tv") return@mapNotNull null

                val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val title = obj["title"]?.jsonPrimitive?.contentOrNull
                    ?: obj["name"]?.jsonPrimitive?.contentOrNull
                    ?: obj["original_title"]?.jsonPrimitive?.contentOrNull
                    ?: obj["original_name"]?.jsonPrimitive?.contentOrNull
                    ?: return@mapNotNull null
                val posterPath = obj["poster_path"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val backdropPath = obj["backdrop_path"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val releaseDate = obj["release_date"]?.jsonPrimitive?.contentOrNull
                    ?: obj["first_air_date"]?.jsonPrimitive?.contentOrNull
                    ?: ""
                val score = obj["vote_average"]?.jsonPrimitive?.doubleOrNull ?: 0.0

                MetadataMovieSummary(
                    id = id,
                    provider = config.name.ifBlank { "TMDB" },
                    number = releaseDate.take(4),
                    title = title,
                    thumbUrl = buildImageUrl(
                        posterPath,
                        size = "w500",
                    ),
                    coverUrl = buildImageUrl(
                        backdropPath.ifBlank { posterPath },
                        size = "w780",
                    ),
                    releaseDate = releaseDate,
                    score = score,
                    sourceConfigId = config.id,
                    mediaType = mediaType,
                )
            }
        }
    }

    suspend fun getMediaDetail(
        config: MetadataProviderConfig,
        mediaType: String,
        id: String,
    ): Result<MetadataMovieDetail> = withContext(ioDispatcher) {
        runCatching {
            val base = normalizeTmdbBase(config.baseUrl)
            val lang = config.language.trim().ifBlank { "zh-CN" }
            val safeType = if (mediaType == "tv") "tv" else "movie"
            val url = "$base/$safeType/$id".toHttpUrl().newBuilder()
                .addQueryParameter(
                    "language",
                    lang,
                )
                .addQueryParameter(
                    "append_to_response",
                    "credits",
                )
                .build()
                .toString()

            val root = executeJson(
                buildTmdbRequest(
                    url = url,
                    apiKey = config.apiKey,
                ),
            )
            val title = root["title"]?.jsonPrimitive?.contentOrNull
                ?: root["name"]?.jsonPrimitive?.contentOrNull
                ?: ""
            val overview = root["overview"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val releaseDate = root["release_date"]?.jsonPrimitive?.contentOrNull
                ?: root["first_air_date"]?.jsonPrimitive?.contentOrNull
                ?: ""
            val runtime = root["runtime"]?.jsonPrimitive?.intOrNull
                ?: root["episode_run_time"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.intOrNull
                ?: 0
            val score = root["vote_average"]?.jsonPrimitive?.doubleOrNull ?: 0.0
            val posterPath = root["poster_path"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val backdropPath = root["backdrop_path"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val genres = root["genres"]?.jsonArray?.mapNotNull {
                (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull
            }.orEmpty()
            val cast = root["credits"]?.jsonObject?.get("cast")?.jsonArray
                ?.take(10)
                ?.mapNotNull {
                    (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull
                }.orEmpty()

            MetadataMovieDetail(
                id = id,
                provider = config.name.ifBlank { "TMDB" },
                number = releaseDate.take(4),
                title = title,
                summary = overview,
                actors = cast,
                genres = genres,
                runtime = runtime,
                releaseDate = releaseDate,
                score = score,
                thumbUrl = buildImageUrl(
                    posterPath,
                    size = "w500",
                ),
                coverUrl = buildImageUrl(
                    backdropPath.ifBlank { posterPath },
                    size = "w780",
                ),
                bigCoverUrl = buildImageUrl(
                    backdropPath.ifBlank { posterPath },
                    size = "w1280",
                ),
            )
        }
    }

    private fun buildTmdbRequest(url: String, apiKey: String): Request {
        val trimmedKey = apiKey.trim()
        require(trimmedKey.isNotEmpty()) { "TMDB API Key / Read Access Token is required" }

        // TMDB v4 Read Access Tokens are JWTs (start with "eyJ" or length > 40); v3 keys are 32-char hex.
        val isBearerToken = trimmedKey.contains('.') || trimmedKey.length > 40
        return if (isBearerToken) {
            Request.Builder()
                .url(url)
                .header(
                    "Authorization",
                    "Bearer $trimmedKey",
                )
                .header(
                    "Accept",
                    "application/json",
                )
                .get()
                .build()
        } else {
            val urlWithKey = url.toHttpUrl().newBuilder()
                .addQueryParameter(
                    "api_key",
                    trimmedKey,
                )
                .build()
            Request.Builder()
                .url(urlWithKey)
                .header(
                    "Accept",
                    "application/json",
                )
                .get()
                .build()
        }
    }

    private fun executeJson(request: Request): JsonObject {
        okHttpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (response.code == 401) {
                throw MetadataUnauthorizedException()
            }
            if (!response.isSuccessful) {
                throw MetadataApiException(
                    response.code,
                    "TMDB HTTP ${response.code}: ${response.message}",
                )
            }
            return json.parseToJsonElement(body).jsonObject
        }
    }

    companion object {
        private const val TMDB_IMAGE_BASE = "https://image.tmdb.org/t/p"

        fun normalizeTmdbBase(rawUrl: String): String {
            val candidate = rawUrl.trim().trimEnd('/').ifBlank {
                MetadataProviderConfig.DEFAULT_TMDB_BASE_URL
            }
            return MetadataAuthInterceptor.normalizeBaseUrl(candidate)
                ?: MetadataProviderConfig.DEFAULT_TMDB_BASE_URL
        }

        fun buildImageUrl(path: String, size: String = "w500"): String {
            val cleaned = path.trim()
            if (cleaned.isBlank()) return ""
            return if (cleaned.startsWith("http://") || cleaned.startsWith("https://")) {
                cleaned
            } else {
                "$TMDB_IMAGE_BASE/$size/${cleaned.trimStart('/')}"
            }
        }
    }
}
