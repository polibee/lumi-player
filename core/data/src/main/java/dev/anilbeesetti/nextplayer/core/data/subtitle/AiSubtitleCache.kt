package dev.anilbeesetti.nextplayer.core.data.subtitle

import android.content.Context
import dev.anilbeesetti.nextplayer.core.common.di.DiQualifiers
import dev.anilbeesetti.nextplayer.core.model.AiSubtitleEntry
import dev.anilbeesetti.nextplayer.core.model.AiSubtitleKind
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.koin.core.annotation.Named
import org.koin.core.annotation.Single

/**
 * Persistent disk cache and index for AI-generated and AI-translated `.srt` subtitles
 * (`filesDir/ai_subtitles/`).
 *
 * Supports:
 * - Instant cache hits by content/config key (avoids redundant ASR/translation API calls)
 * - Automatic lookup by `videoUri` on next playback (`findLatestForVideo`)
 * - Listing and deleting individual or multiple saved subtitle files (`listEntries`, `deleteEntries`)
 */
class AiSubtitleCache internal constructor(
    private val cacheDir: File,
    private val ioDispatcher: CoroutineDispatcher,
) {
    constructor(
        context: Context,
        @Named(DiQualifiers.IO_DISPATCHER) ioDispatcher: CoroutineDispatcher,
    ) : this(
        cacheDir = File(
            context.filesDir,
            CACHE_DIR_NAME,
        ),
        ioDispatcher = ioDispatcher,
    )

    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val indexFile: File
        get() = File(
            cacheDir,
            INDEX_FILE_NAME,
        )

    suspend fun get(key: String): File? = withContext(ioDispatcher) {
        val file = fileForKey(key)
        file.takeIf { it.exists() && it.length() > 0L }
    }

    suspend fun put(
        key: String,
        srtContent: String,
        videoUri: String = "",
        videoTitle: String = "",
        kind: AiSubtitleKind = AiSubtitleKind.TRANSLATED,
    ): File = mutex.withLock {
        withContext(ioDispatcher) {
            if (!cacheDir.exists()) cacheDir.mkdirs()
            val id = keyHash(key)
            val target = File(
                cacheDir,
                "$id.srt",
            )
            val temp = File(
                cacheDir,
                "${target.name}.tmp",
            )
            temp.writeText(
                srtContent,
                Charsets.UTF_8,
            )
            if (!temp.renameTo(target)) {
                target.writeText(
                    srtContent,
                    Charsets.UTF_8,
                )
                temp.delete()
            }

            val entries = readIndexLocked().filterNot { it.id == id }.toMutableList()
            entries.add(
                0,
                AiSubtitleEntry(
                    id = id,
                    videoUri = videoUri,
                    videoTitle = videoTitle.ifBlank {
                        videoUri.substringAfterLast('/').substringBefore('?').ifBlank { "$id.srt" }
                    },
                    fileName = target.name,
                    kind = kind,
                    sizeBytes = target.length(),
                    createdAtMs = System.currentTimeMillis(),
                ),
            )
            writeIndexLocked(entries)
            target
        }
    }

    /**
     * Finds the most recently saved AI subtitle `.srt` file associated with [videoUri],
     * enabling automatic subtitle loading when the user replays the video.
     */
    suspend fun findLatestForVideo(videoUri: String): File? = mutex.withLock {
        withContext(ioDispatcher) {
            if (videoUri.isBlank() || !cacheDir.exists()) return@withContext null
            val entry = readIndexLocked()
                .filter { it.videoUri == videoUri }
                .maxByOrNull { it.createdAtMs }
                ?: return@withContext null
            val file = File(
                cacheDir,
                entry.fileName,
            )
            file.takeIf { it.exists() && it.length() > 0L }
        }
    }

    /** Lists all saved AI subtitle files sorted newest-first, pruning orphaned index records. */
    suspend fun listEntries(): List<AiSubtitleEntry> = mutex.withLock {
        withContext(ioDispatcher) {
            if (!cacheDir.exists()) return@withContext emptyList()
            val indexed = readIndexLocked()
            val validIndexed = indexed.filter { entry ->
                val f = File(
                    cacheDir,
                    entry.fileName,
                )
                f.exists() && f.length() > 0L
            }.map { entry ->
                val f = File(
                    cacheDir,
                    entry.fileName,
                )
                entry.copy(sizeBytes = f.length())
            }
            val knownFileNames = validIndexed.map { it.fileName }.toSet()
            val unindexedFiles = cacheDir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".srt") && it.name !in knownFileNames }
                ?.map { file ->
                    AiSubtitleEntry(
                        id = file.nameWithoutExtension,
                        videoUri = "",
                        videoTitle = file.name,
                        fileName = file.name,
                        kind = AiSubtitleKind.TRANSLATED,
                        sizeBytes = file.length(),
                        createdAtMs = file.lastModified(),
                    )
                }.orEmpty()

            val merged = (validIndexed + unindexedFiles).sortedByDescending { it.createdAtMs }
            if (merged.size != indexed.size) {
                writeIndexLocked(merged)
            }
            merged
        }
    }

    /** Reads the raw UTF-8 `.srt` content for a saved subtitle entry (for SAF export/sharing). */
    suspend fun readSubtitleContent(id: String): String? = mutex.withLock {
        withContext(ioDispatcher) {
            if (id.isBlank() || !cacheDir.exists()) return@withContext null
            val entry = readIndexLocked().firstOrNull { it.id == id }
            val file = File(
                cacheDir,
                entry?.fileName ?: "$id.srt",
            )
            if (file.exists() && file.length() > 0L) file.readText(Charsets.UTF_8) else null
        }
    }

    /**
     * Shifts all cue timestamps of the latest saved AI subtitle for [videoUri] by [deltaMs]
     * and persists the updated `.srt` atomically.
     */
    suspend fun shiftLatestForVideo(videoUri: String, deltaMs: Long): File? = mutex.withLock {
        withContext(ioDispatcher) {
            if (videoUri.isBlank() || !cacheDir.exists()) return@withContext null
            val entry = readIndexLocked()
                .filter { it.videoUri == videoUri }
                .maxByOrNull { it.createdAtMs }
                ?: return@withContext null
            val file = File(
                cacheDir,
                entry.fileName,
            )
            if (!file.exists() || file.length() == 0L) return@withContext null
            val cues = SubtitleParser.parse(file.readText(Charsets.UTF_8))
            if (cues.isEmpty()) return@withContext null
            val shifted = SubtitleParser.shiftCues(
                cues,
                deltaMs,
            )
            val updatedSrt = SubtitleParser.formatSrt(shifted)
            val temp = File(
                cacheDir,
                "${file.name}.tmp",
            )
            temp.writeText(
                updatedSrt,
                Charsets.UTF_8,
            )
            if (!temp.renameTo(file)) {
                file.writeText(
                    updatedSrt,
                    Charsets.UTF_8,
                )
                temp.delete()
            }
            file
        }
    }

    /** Deletes one or more saved AI subtitle files by their [AiSubtitleEntry.id]. */
    suspend fun deleteEntries(ids: Set<String>) = mutex.withLock {
        withContext(ioDispatcher) {
            if (ids.isEmpty() || !cacheDir.exists()) return@withContext
            val existing = readIndexLocked()
            val toDelete = existing.filter { it.id in ids }
            toDelete.forEach { entry ->
                runCatching {
                    File(
                        cacheDir,
                        entry.fileName,
                    ).delete()
                }
            }
            // Also delete any unindexed .srt matching the id directly
            ids.forEach { id ->
                runCatching {
                    File(
                        cacheDir,
                        "$id.srt",
                    ).delete()
                }
            }
            val remaining = existing.filterNot { it.id in ids }
            writeIndexLocked(remaining)
        }
    }

    suspend fun clearAll() = mutex.withLock {
        withContext(ioDispatcher) {
            runCatching {
                if (cacheDir.exists()) {
                    cacheDir.listFiles()?.forEach { it.delete() }
                }
            }
        }
    }

    suspend fun totalSizeBytes(): Long = withContext(ioDispatcher) {
        if (!cacheDir.exists()) return@withContext 0L
        cacheDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".srt") }
            ?.sumOf { it.length() }
            ?: 0L
    }

    private fun readIndexLocked(): List<AiSubtitleEntry> {
        if (!indexFile.exists()) return emptyList()
        return runCatching {
            val raw = indexFile.readText(Charsets.UTF_8)
            if (raw.isBlank()) emptyList() else json.decodeFromString<List<AiSubtitleEntry>>(raw)
        }.getOrDefault(emptyList())
    }

    private fun writeIndexLocked(entries: List<AiSubtitleEntry>) {
        runCatching {
            if (!cacheDir.exists()) cacheDir.mkdirs()
            val temp = File(
                cacheDir,
                "$INDEX_FILE_NAME.tmp",
            )
            temp.writeText(
                json.encodeToString(entries),
                Charsets.UTF_8,
            )
            if (!temp.renameTo(indexFile)) {
                indexFile.writeText(
                    json.encodeToString(entries),
                    Charsets.UTF_8,
                )
                temp.delete()
            }
        }
    }

    private fun fileForKey(key: String): File = File(
        cacheDir,
        "${keyHash(key)}.srt",
    )

    private fun keyHash(key: String): String = MessageDigest.getInstance("SHA-256")
        .digest(key.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
        .take(32)

    companion object {
        private const val CACHE_DIR_NAME = "ai_subtitles"
        private const val INDEX_FILE_NAME = "index.json"

        fun createForTesting(cacheDir: File, ioDispatcher: CoroutineDispatcher): AiSubtitleCache =
            AiSubtitleCache(
                cacheDir = cacheDir,
                ioDispatcher = ioDispatcher,
            )
    }
}
