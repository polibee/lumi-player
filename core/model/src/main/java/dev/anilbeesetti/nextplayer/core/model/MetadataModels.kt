package dev.anilbeesetti.nextplayer.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class MetadataProviderType {
    TMDB,
    CUSTOM_REST,
}

@Serializable
data class MetadataProviderConfig(
    val id: String,
    val name: String,
    val type: MetadataProviderType = MetadataProviderType.TMDB,
    val baseUrl: String = DEFAULT_TMDB_BASE_URL,
    val apiKey: String = "",
    val language: String = "zh-CN",
    val enabled: Boolean = true,
) {
    companion object {
        const val DEFAULT_TMDB_BASE_URL = "https://api.themoviedb.org/3"
    }
}

@Serializable
data class MetadataMovieSummary(
    val id: String = "",
    val provider: String = "",
    val number: String = "",
    val title: String = "",
    val actors: List<String> = emptyList(),
    @SerialName("thumb_url")
    val thumbUrl: String = "",
    @SerialName("cover_url")
    val coverUrl: String = "",
    @SerialName("release_date")
    val releaseDate: String = "",
    val score: Double = 0.0,
    val sourceConfigId: String = "",
    val mediaType: String = "movie",
)

@Serializable
data class MetadataMovieDetail(
    val id: String = "",
    val provider: String = "",
    val number: String = "",
    val title: String = "",
    val summary: String = "",
    val actors: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val director: String = "",
    val maker: String = "",
    val label: String = "",
    val series: String = "",
    val runtime: Int = 0,
    @SerialName("release_date")
    val releaseDate: String = "",
    val score: Double = 0.0,
    @SerialName("thumb_url")
    val thumbUrl: String = "",
    @SerialName("cover_url")
    val coverUrl: String = "",
    @SerialName("big_thumb_url")
    val bigThumbUrl: String = "",
    @SerialName("big_cover_url")
    val bigCoverUrl: String = "",
    @SerialName("preview_images")
    val previewImages: List<String> = emptyList(),
)

class MetadataUnauthorizedException(
    message: String = "Unauthorized (401): invalid or missing API Key / Bearer Token",
) : Exception(message)

class MetadataApiException(
    val code: Int,
    override val message: String,
) : Exception(message)
