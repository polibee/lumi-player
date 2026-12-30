package dev.anilbeesetti.nextplayer.core.data.subtitle

import android.content.Context
import dev.anilbeesetti.nextplayer.core.common.di.DiQualifiers
import dev.anilbeesetti.nextplayer.core.model.AiSubtitleEntry
import dev.anilbeesetti.nextplayer.core.model.AiSubtitleKind
import java.io.File
import java.net.URLDecoder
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

    suspend fun get(key: String): File? = mutex.withLock {
        withContext(ioDispatcher) {
            if (!cacheDir.exists()) return@withContext null
            val id = keyHash(key)
            val entries = migrateLegacyFileNamesLocked(readIndexLocked())
            val indexedName = entries.firstOrNull { it.id == id }?.fileName
            val candidate = if (!indexedName.isNullOrBlank()) {
                File(
                    cacheDir,
                    indexedName,
                )
            } else {
                fileForKey(key)
            }
            candidate.takeIf { it.exists() && it.length() > 0L }
        }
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
            val existingEntries = readIndexLocked()
            val previousEntry = existingEntries.firstOrNull { it.id == id }
            val otherEntries = existingEntries.filterNot { it.id == id }
            val readableFileName = buildReadableFileName(
                videoTitle = videoTitle,
                videoUri = videoUri,
                kind = kind,
                id = id,
                occupiedNames = otherEntries.map { it.fileName }.toSet(),
            )
            val target = File(
                cacheDir,
                readableFileName,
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
            if (previousEntry != null && previousEntry.fileName != readableFileName) {
                runCatching {
                    File(
                        cacheDir,
                        previousEntry.fileName,
                    ).delete()
                }
            }

            val entries = otherEntries.toMutableList()
            entries.add(
                0,
                AiSubtitleEntry(
                    id = id,
                    videoUri = videoUri,
                    videoTitle = videoTitle.ifBlank {
                        decodeTitleFromUri(videoUri).ifBlank { readableFileName }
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
            val entries = migrateLegacyFileNamesLocked(readIndexLocked())
            val entry = entries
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
            val indexed = migrateLegacyFileNamesLocked(readIndexLocked())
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

    private fun migrateLegacyFileNamesLocked(
        entries: List<AiSubtitleEntry>,
    ): List<AiSubtitleEntry> {
        if (entries.isEmpty()) return entries
        val occupied = entries.map { it.fileName }.toMutableSet()
        var changed = false
        val migrated = entries.map { entry ->
            if (!LEGACY_HASH_FILENAME_REGEX.matches(entry.fileName)) {
                return@map entry
            }
            val oldFile = File(
                cacheDir,
                entry.fileName,
            )
            if (!oldFile.exists() || oldFile.length() == 0L) {
                return@map entry
            }
            occupied.remove(entry.fileName)
            val newName = buildReadableFileName(
                videoTitle = entry.videoTitle,
                videoUri = entry.videoUri,
                kind = entry.kind,
                id = entry.id,
                occupiedNames = occupied,
            )
            val newFile = File(
                cacheDir,
                newName,
            )
            val renamed = if (newName != entry.fileName) {
                oldFile.renameTo(newFile)
            } else {
                false
            }
            if (renamed) {
                occupied.add(newName)
                changed = true
                entry.copy(fileName = newName)
            } else {
                occupied.add(entry.fileName)
                entry
            }
        }
        if (changed) {
            writeIndexLocked(migrated)
        }
        return migrated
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
        private const val MAX_BASE_NAME_CHARS = 48
        private val LEGACY_HASH_FILENAME_REGEX = Regex("""^[0-9a-f]{32}\.srt$""")
        private val ILLEGAL_FILE_CHARS = Regex("""[\\/:*?"<>|\u0000-\u001F]+""")
        private val MULTI_SPACE_REGEX = Regex("""\s+""")
        private val MEDIA_EXTENSION_REGEX = Regex(
            pattern = """\.(mp4|mkv|avi|mov|webm|ts|m4v|flv|wmv|rmvb|mpg|mpeg|srt|vtt|ass|ssa)$""",
            option = RegexOption.IGNORE_CASE,
        )

        internal fun buildReadableFileName(
            videoTitle: String,
            videoUri: String,
            kind: AiSubtitleKind,
            id: String,
            occupiedNames: Set<String> = emptySet(),
        ): String {
            val rawBase = videoTitle.ifBlank { decodeTitleFromUri(videoUri) }
            val withoutExt = MEDIA_EXTENSION_REGEX.replace(
                rawBase.trim(),
                "",
            )
            val sanitized = ILLEGAL_FILE_CHARS.replace(
                withoutExt,
                "_",
            )
                .replace(
                    MULTI_SPACE_REGEX,
                    " ",
                )
                .trim(
                    ' ',
                    '.',
                    '_',
                    '-',
                )
                .take(MAX_BASE_NAME_CHARS)
                .trim(
                    ' ',
                    '.',
                    '_',
                    '-',
                )
                .ifBlank { "subtitle" }

            val tag = when (kind) {
                AiSubtitleKind.ASR -> "ai-asr"
                AiSubtitleKind.TRANSLATED -> "ai-bilingual"
            }
            val preferred = "$sanitized.$tag.srt"
            return if (preferred !in occupiedNames) {
                preferred
            } else {
                "${sanitized}_${id.take(4)}.$tag.srt"
            }
        }

        private fun decodeTitleFromUri(videoUri: String): String {
            val segment = videoUri.substringBefore('?').substringAfterLast('/')
            if (segment.isBlank()) return ""
            return runCatching {
                URLDecoder.decode(
                    segment,
                    Charsets.UTF_8.name(),
                )
            }.getOrDefault(segment)
        }

        fun createForTesting(cacheDir: File, ioDispatcher: CoroutineDispatcher): AiSubtitleCache =
            AiSubtitleCache(
                cacheDir = cacheDir,
                ioDispatcher = ioDispatcher,
            )
    }
}
