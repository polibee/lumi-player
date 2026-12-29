package dev.anilbeesetti.nextplayer.core.data.metadata

import dev.anilbeesetti.nextplayer.core.data.repository.PreferencesRepository
import dev.anilbeesetti.nextplayer.core.model.MetadataProviderType
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response

/**
 * OkHttp interceptor that attaches `Authorization: Bearer <token>` to requests targeting
 * any user-configured custom metadata server.
 *
 * Shared between REST calls and Coil's [coil3.network.okhttp.OkHttpNetworkFetcherFactory]
 * so cover/poster endpoints on configured private metadata servers pass Bearer authentication
 * without leaking credentials to unrelated hosts.
 */
class MetadataAuthInterceptor(private val endpointsProvider: () -> List<Pair<String, String>>) :
    Interceptor {

    constructor(
        serverUrlProvider: () -> String,
        tokenProvider: () -> String,
    ) : this(
        endpointsProvider = { listOf(serverUrlProvider() to tokenProvider()) },
    )

    constructor(preferencesRepository: PreferencesRepository) : this(
        endpointsProvider = {
            val prefs = preferencesRepository.applicationPreferences.value
            buildList {
                prefs.metadataProviders
                    .filter { it.enabled && it.type == MetadataProviderType.CUSTOM_REST }
                    .forEach { add(it.baseUrl to it.apiKey) }
                if (prefs.metadataServerUrl.isNotBlank() && prefs.metadataToken.isNotBlank()) {
                    add(prefs.metadataServerUrl to prefs.metadataToken)
                }
            }
        },
    )

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        // Respect explicit Authorization header (e.g. during unsaved connection test or TMDB call).
        if (request.header(HEADER_AUTHORIZATION) != null) {
            return chain.proceed(request)
        }

        val targetUrl = request.url
        for ((rawBaseUrl, rawToken) in endpointsProvider()) {
            val token = rawToken.trim()
            val configuredUrl = normalizeBaseUrl(rawBaseUrl)?.toHttpUrlOrNull()
            if (token.isEmpty() || configuredUrl == null) continue

            val matchesServer = targetUrl.scheme.equals(
                configuredUrl.scheme,
                ignoreCase = true,
            ) &&
                targetUrl.host.equals(
                    configuredUrl.host,
                    ignoreCase = true,
                ) &&
                targetUrl.port == configuredUrl.port

            if (matchesServer) {
                val authenticatedRequest = request.newBuilder()
                    .header(
                        HEADER_AUTHORIZATION,
                        "$BEARER_PREFIX$token",
                    )
                    .build()
                return chain.proceed(authenticatedRequest)
            }
        }

        return chain.proceed(request)
    }

    companion object {
        const val HEADER_AUTHORIZATION = "Authorization"
        const val BEARER_PREFIX = "Bearer "

        fun normalizeBaseUrl(rawUrl: String): String? {
            val trimmed = rawUrl.trim().trimEnd('/')
            if (trimmed.isEmpty()) return null
            val withScheme = if (
                trimmed.startsWith(
                    "http://",
                    ignoreCase = true,
                ) ||
                trimmed.startsWith(
                    "https://",
                    ignoreCase = true,
                )
            ) {
                trimmed
            } else {
                "https://$trimmed"
            }
            return withScheme.toHttpUrlOrNull()?.toString()?.trimEnd('/')
        }
    }
}
