package dev.anilbeesetti.nextplayer.core.data.metadata

import dev.anilbeesetti.nextplayer.core.model.MetadataMovieDetail
import dev.anilbeesetti.nextplayer.core.model.MetadataMovieSummary
import dev.anilbeesetti.nextplayer.core.model.MetadataProviderConfig

interface MetadataRepository {

    /**
     * Verifies connectivity and authentication against a configured metadata provider
     * (either TMDB or a user-configured custom REST metadata server).
     */
    suspend fun testProviderConnection(config: MetadataProviderConfig): Result<List<String>>

    /** Legacy single-server connection test helper. */
    suspend fun testConnection(
        serverUrl: String,
        token: String,
    ): Result<List<String>>

    /** Searches across all enabled metadata providers (TMDB + Custom REST servers). */
    suspend fun searchAcrossProviders(
        query: String,
        year: Int? = null,
    ): Result<List<MetadataMovieSummary>>

    /** Searches a specific custom REST metadata server. */
    suspend fun searchMovies(
        query: String,
        provider: String = "",
        fallback: Boolean = true,
    ): Result<List<MetadataMovieSummary>>

    /** Fetches full metadata details for a search summary from its originating provider. */
    suspend fun getDetailForSummary(summary: MetadataMovieSummary): Result<MetadataMovieDetail>

    /** Fetches full movie metadata from the default custom REST server. */
    suspend fun getMovieDetail(
        provider: String,
        id: String,
        lazy: Boolean = true,
    ): Result<MetadataMovieDetail>

    /** Builds a proxied primary poster URL on a custom REST server (or returns TMDB URL directly). */
    fun buildPrimaryImageUrl(
        provider: String,
        id: String,
        sourceUrl: String? = null,
        serverBaseUrl: String? = null,
    ): String?

    /** Builds a proxied thumbnail URL on a custom REST server. */
    fun buildThumbImageUrl(
        provider: String,
        id: String,
        sourceUrl: String? = null,
        serverBaseUrl: String? = null,
    ): String?

    /** Builds a proxied backdrop URL on a custom REST server. */
    fun buildBackdropImageUrl(
        provider: String,
        id: String,
        sourceUrl: String? = null,
        serverBaseUrl: String? = null,
    ): String?
}
