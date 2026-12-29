package dev.anilbeesetti.nextplayer.core.data.metadata

import android.content.Context
import dev.anilbeesetti.nextplayer.core.common.di.DiQualifiers
import dev.anilbeesetti.nextplayer.core.data.repository.PreferencesRepository
import dev.anilbeesetti.nextplayer.core.model.MetadataProviderType
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.koin.core.annotation.Named
import org.koin.core.annotation.Single

data class ParsedMediaQuery(val title: String, val year: Int? = null)

/**
 * Generic multi-provider poster resolver for local and network video files.
 *
 * Opt-in via `metadataEnabled && metadataAutoCover`. Parses clean media titles and optional
 * release years (like Kodi / Infuse), skips camera and screen-recording filenames, queries
 * enabled providers (TMDB + user-configured custom REST servers) in order, and caches results
 * atomically on disk. Unmatched or offline files seamlessly fall back to local video frames.
 */
class MetadataCoverResolver internal constructor(
    cacheDir: File,
    private val metadataRepository: MetadataRepository,
    private val preferencesRepository: PreferencesRepository,
    private val ioDispatcher: CoroutineDispatcher,
) {
    constructor(
        context: Context,
        metadataRepository: MetadataRepository,
        preferencesRepository: PreferencesRepository,
        @Named(DiQualifiers.IO_DISPATCHER) ioDispatcher: CoroutineDispatcher,
    ) : this(
        cacheDir = context.filesDir,
        metadataRepository = metadataRepository,
        preferencesRepository = preferencesRepository,
        ioDispatcher = ioDispatcher,
    )

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val cacheFile = File(
        cacheDir,
        CACHE_FILE_NAME,
    )
    private val json = Json { ignoreUnknownKeys = true }
    private val memoryCache = ConcurrentHashMap<String, String>()
    private val inFlight = ConcurrentHashMap<String, Deferred<String?>>()
    private val concurrencySemaphore = Semaphore(permits = MAX_CONCURRENT_REQUESTS)
    private val diskMutex = Mutex()

    @Volatile
    private var cacheLoaded = false

    suspend fun resolveCoverUrl(fileName: String): String? {
        val prefs = preferencesRepository.applicationPreferences.value
        if (!prefs.metadataEnabled || !prefs.metadataAutoCover) return null

        val activeProviders = prefs.metadataProviders.filter {
            it.enabled && it.baseUrl.isNotBlank()
        }
        val hasLegacy = prefs.metadataServerUrl.isNotBlank()
        if (activeProviders.isEmpty() && !hasLegacy) return null

        val parsed = extractMediaQuery(fileName) ?: return null

        ensureCacheLoaded()

        val providerSignature = if (activeProviders.isNotEmpty()) {
            activeProviders.joinToString(",") { "${it.type}:${it.baseUrl}" }
        } else {
            prefs.metadataServerUrl
        }
        val cacheKey = "$providerSignature|${parsed.title.lowercase()}|${parsed.year ?: ""}"
        memoryCache[cacheKey]?.let { cached ->
            return cached.ifEmpty { null }
        }

        val deferred = inFlight.computeIfAbsent(cacheKey) {
            scope.async {
                try {
                    concurrencySemaphore.withPermit {
                        fetchAndCacheCoverUrl(
                            cacheKey = cacheKey,
                            parsed = parsed,
                        )
                    }
                } finally {
                    inFlight.remove(cacheKey)
                }
            }
        }
        return deferred.await()
    }

    suspend fun clearCache() {
        memoryCache.clear()
        inFlight.values.forEach { it.cancel() }
        inFlight.clear()
        diskMutex.withLock {
            withContext(ioDispatcher) {
                runCatching {
                    if (cacheFile.exists()) cacheFile.delete()
                }
            }
        }
    }

    private suspend fun fetchAndCacheCoverUrl(
        cacheKey: String,
        parsed: ParsedMediaQuery,
    ): String? {
        val result = metadataRepository.searchAcrossProviders(
            query = parsed.title,
            year = parsed.year,
        )
        val candidates = result.getOrNull() ?: return null
        val bestMatch = candidates.firstOrNull { candidate ->
            candidate.coverUrl.isNotBlank() || candidate.thumbUrl.isNotBlank()
        }

        val coverUrl = if (bestMatch != null) {
            val prefs = preferencesRepository.applicationPreferences.value
            val matchedConfig = prefs.metadataProviders.firstOrNull {
                it.id == bestMatch.sourceConfigId
            }
            if (matchedConfig?.type == MetadataProviderType.TMDB ||
                bestMatch.coverUrl.contains(
                    "image.tmdb.org",
                    ignoreCase = true,
                ) ||
                bestMatch.thumbUrl.contains(
                    "image.tmdb.org",
                    ignoreCase = true,
                )
            ) {
                bestMatch.coverUrl.ifBlank { bestMatch.thumbUrl }.ifBlank { null }
            } else {
                val source = bestMatch.coverUrl.ifBlank { bestMatch.thumbUrl }.ifBlank { null }
                metadataRepository.buildThumbImageUrl(
                    provider = bestMatch.provider,
                    id = bestMatch.id,
                    sourceUrl = source,
                    serverBaseUrl = matchedConfig?.baseUrl,
                ) ?: metadataRepository.buildPrimaryImageUrl(
                    provider = bestMatch.provider,
                    id = bestMatch.id,
                    sourceUrl = source,
                    serverBaseUrl = matchedConfig?.baseUrl,
                ) ?: source
            }
        } else {
            null
        }

        if (memoryCache.size >= MAX_CACHE_ENTRIES) {
            val toEvict = memoryCache.keys.take(memoryCache.size - MAX_CACHE_ENTRIES + 1)
            toEvict.forEach { memoryCache.remove(it) }
        }
        memoryCache[cacheKey] = coverUrl.orEmpty()
        persistCacheToDisk()
        return coverUrl
    }

    private suspend fun ensureCacheLoaded() {
        if (cacheLoaded) return
        diskMutex.withLock {
            if (cacheLoaded) return
            withContext(ioDispatcher) {
                runCatching {
                    if (cacheFile.exists()) {
                        val content = cacheFile.readText()
                        if (content.isNotBlank()) {
                            val entries = json.decodeFromString<Map<String, String>>(content)
                            memoryCache.putAll(entries)
                        }
                    }
                }
            }
            cacheLoaded = true
        }
    }

    private suspend fun persistCacheToDisk() {
        diskMutex.withLock {
            withContext(ioDispatcher) {
                runCatching {
                    val snapshot = HashMap(memoryCache)
                    val tempFile = File(
                        cacheFile.parentFile,
                        "$CACHE_FILE_NAME.tmp",
                    )
                    tempFile.writeText(json.encodeToString(snapshot))
                    if (!tempFile.renameTo(cacheFile)) {
                        cacheFile.writeText(json.encodeToString(snapshot))
                        tempFile.delete()
                    }
                }
            }
        }
    }

    companion object {
        private const val CACHE_FILE_NAME = "metadata_poster_cache.json"
        private const val MAX_CONCURRENT_REQUESTS = 3
        private const val MAX_CACHE_ENTRIES = 1000

        private val CAMERA_PREFIX_REGEX = Regex(
            pattern = "(?i)^(VID|IMG|DSC|MOV|REC|SCR|PXL|DCIM|WX|QQ|" +
                "SCREEN[_-]?RECORDING|CAMERA)[_-]?\\d+.*$",
        )
        private val YEAR_REGEX = Regex("""(?<!\d)(19\d{2}|20\d{2})(?!\d)""")
        private val EPISODE_REGEX = Regex("""(?i)\bS\d{1,2}E\d{1,3}\b.*$""")
        private val BRACKET_TAG_REGEX = Regex("""\[[^\]]*\]|\([^)]*\)|\{[^}]*\}""")
        private val MEDIA_NOISE_REGEX = Regex(
            pattern = "(?i)\\b(2160p|1080p|720p|480p|4k|8k|hdr10|hdr|dv|dolby|" +
                "bluray|bdrip|remux|web-dl|webdl|webrip|hdtv|x264|x265|h264|" +
                "h265|hevc|avc|aac|dts|ac3|atmos|10bit|8bit|proper|repack)\\b.*$",
        )

        fun createForTesting(
            cacheDir: File,
            metadataRepository: MetadataRepository,
            preferencesRepository: PreferencesRepository,
            ioDispatcher: CoroutineDispatcher,
        ): MetadataCoverResolver = MetadataCoverResolver(
            cacheDir = cacheDir,
            metadataRepository = metadataRepository,
            preferencesRepository = preferencesRepository,
            ioDispatcher = ioDispatcher,
        )

        /**
         * Parses a generic movie/TV filename into a clean `(title, year)` query, returning `null`
         * for camera recordings, screen captures, or overly short/numeric filenames.
         */
        fun extractMediaQuery(rawFileName: String): ParsedMediaQuery? {
            val baseName = rawFileName
                .substringAfterLast('/')
                .substringAfterLast('\\')
                .substringBeforeLast('.')
                .trim()
            if (baseName.length < 2 || CAMERA_PREFIX_REGEX.matches(baseName)) {
                return null
            }

            val yearMatch = YEAR_REGEX.find(baseName)
            val year = yearMatch?.groupValues?.get(1)?.toIntOrNull()

            var cleaned = baseName
                .replace(
                    EPISODE_REGEX,
                    " ",
                )
                .replace(
                    BRACKET_TAG_REGEX,
                    " ",
                )
                .replace(
                    MEDIA_NOISE_REGEX,
                    " ",
                )

            if (yearMatch != null) {
                cleaned = cleaned.replace(
                    YEAR_REGEX,
                    " ",
                )
            }

            cleaned = cleaned
                .replace(
                    Regex("""[._]+"""),
                    " ",
                )
                .replace(
                    Regex("""\s+"""),
                    " ",
                )
                .trim(
                    ' ',
                    '-',
                    '_',
                )

            if (cleaned.length < 2 || cleaned.all { it.isDigit() }) {
                return null
            }
            return ParsedMediaQuery(
                title = cleaned,
                year = year,
            )
        }
    }
}
