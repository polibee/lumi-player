package dev.anilbeesetti.nextplayer.core.data.subtitle

import dev.anilbeesetti.nextplayer.core.model.SubtitleBilingualMode
import dev.anilbeesetti.nextplayer.core.model.SubtitleCue
import java.nio.charset.Charset
import java.util.Locale
import org.mozilla.universalchardet.UniversalDetector

/**
 * Parses `.srt` and `.vtt` subtitle content (with automatic charset detection via
 * `juniversalchardet`) and formats bilingual or merged `.srt` output.
 */
object SubtitleParser {

    private val TIME_RANGE_REGEX = Regex(
        pattern = """(\d{1,2}:\d{2}:\d{2}[,.]\d{1,3}|\d{1,2}:\d{2}[,.]\d{1,3})""" +
            """\s*-->\s*""" +
            """(\d{1,2}:\d{2}:\d{2}[,.]\d{1,3}|\d{1,2}:\d{2}[,.]\d{1,3})""",
    )

    fun decodeBytes(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val detected = runCatching {
            val detector = UniversalDetector(null)
            detector.handleData(
                bytes,
                0,
                bytes.size,
            )
            detector.dataEnd()
            detector.detectedCharset
        }.getOrNull()

        val charset = detected?.let { runCatching { Charset.forName(it) }.getOrNull() }
            ?: Charsets.UTF_8
        return String(
            bytes,
            charset,
        ).removePrefix("\uFEFF")
    }

    fun parse(rawContent: String): List<SubtitleCue> {
        val normalized = rawContent
            .removePrefix("\uFEFF")
            .replace(
                "\r\n",
                "\n",
            )
            .replace(
                '\r',
                '\n',
            )
        val blocks = normalized.split(Regex("""\n{2,}"""))
        val cues = mutableListOf<SubtitleCue>()
        var nextIndex = 1

        for (block in blocks) {
            val lines = block.lines().map { it.trimEnd() }.filter { it.isNotBlank() }
            if (lines.isEmpty()) continue
            if (lines.first().startsWith(
                    "WEBVTT",
                    ignoreCase = true,
                ) ||
                lines.first().startsWith(
                    "NOTE",
                    ignoreCase = true,
                )
            ) {
                continue
            }

            val timeLineIdx = lines.indexOfFirst { TIME_RANGE_REGEX.containsMatchIn(it) }
            if (timeLineIdx < 0) continue

            val match = TIME_RANGE_REGEX.find(lines[timeLineIdx]) ?: continue
            val startMs = parseTimestampMs(match.groupValues[1]) ?: continue
            val endMs = parseTimestampMs(match.groupValues[2]) ?: continue
            val textLines = lines.drop(timeLineIdx + 1)
            if (textLines.isEmpty()) continue

            cues.add(
                SubtitleCue(
                    index = nextIndex++,
                    startMs = startMs,
                    endMs = endMs.coerceAtLeast(startMs),
                    text = textLines.joinToString("\n").trim(),
                ),
            )
        }
        return cues
    }

    fun shiftAndMerge(chunks: List<Pair<Long, List<SubtitleCue>>>): List<SubtitleCue> {
        val merged = mutableListOf<SubtitleCue>()
        var idx = 1
        for ((offsetMs, cues) in chunks) {
            for (cue in cues) {
                if (cue.text.isBlank()) continue
                merged.add(
                    SubtitleCue(
                        index = idx++,
                        startMs = cue.startMs + offsetMs,
                        endMs = cue.endMs + offsetMs,
                        text = cue.text,
                    ),
                )
            }
        }
        return merged
    }

    fun formatSrt(cues: List<SubtitleCue>): String = buildString {
        cues.forEachIndexed { idx, cue ->
            append(idx + 1)
            append('\n')
            append(formatSrtTimestamp(cue.startMs))
            append(" --> ")
            append(formatSrtTimestamp(cue.endMs))
            append('\n')
            append(cue.text)
            append("\n\n")
        }
    }

    fun shiftCues(cues: List<SubtitleCue>, deltaMs: Long): List<SubtitleCue> {
        if (deltaMs == 0L) return cues
        return cues.map { cue ->
            val newStart = (cue.startMs + deltaMs).coerceAtLeast(0L)
            val newEnd = (cue.endMs + deltaMs).coerceAtLeast(newStart + 100L)
            cue.copy(
                startMs = newStart,
                endMs = newEnd,
            )
        }
    }

    fun formatBilingualSrt(
        cues: List<SubtitleCue>,
        translations: Map<Int, String>,
        mode: SubtitleBilingualMode,
        styled: Boolean = false,
    ): String {
        val mergedCues = cues.map { cue ->
            val translated = translations[cue.index]?.trim().orEmpty()
            val combinedText = if (translated.isBlank() || translated == cue.text.trim()) {
                cue.text
            } else {
                val primaryText = if (styled) {
                    "<font color=\"#FFFFFF\">$translated</font>"
                } else {
                    translated
                }
                val secondaryText = if (styled) {
                    "<font color=\"#BDBDBD\">${cue.text}</font>"
                } else {
                    cue.text
                }
                when (mode) {
                    SubtitleBilingualMode.BILINGUAL_TOP_TRANSLATED -> "$primaryText\n$secondaryText"
                    SubtitleBilingualMode.BILINGUAL_TOP_ORIGINAL -> "$secondaryText\n$primaryText"
                    SubtitleBilingualMode.TRANSLATED_ONLY -> primaryText
                }
            }
            cue.copy(text = combinedText)
        }
        return formatSrt(mergedCues)
    }

    fun parseTimestampMs(raw: String): Long? {
        val cleaned = raw.trim().replace(
            ',',
            '.',
        )
        val mainAndMs = cleaned.split('.')
        val timeParts = mainAndMs[0].split(':')
        val ms = mainAndMs.getOrNull(1)?.padEnd(
            3,
            '0',
        )?.take(3)?.toLongOrNull() ?: 0L

        return when (timeParts.size) {
            3 -> {
                val h = timeParts[0].toLongOrNull() ?: return null
                val m = timeParts[1].toLongOrNull() ?: return null
                val s = timeParts[2].toLongOrNull() ?: return null
                ((h * 3600L) + (m * 60L) + s) * 1000L + ms
            }

            2 -> {
                val m = timeParts[0].toLongOrNull() ?: return null
                val s = timeParts[1].toLongOrNull() ?: return null
                ((m * 60L) + s) * 1000L + ms
            }

            else -> null
        }
    }

    fun formatSrtTimestamp(millis: Long): String {
        val safe = millis.coerceAtLeast(0L)
        val hours = safe / 3_600_000L
        val minutes = (safe % 3_600_000L) / 60_000L
        val seconds = (safe % 60_000L) / 1_000L
        val ms = safe % 1_000L
        return String.format(
            Locale.US,
            "%02d:%02d:%02d,%03d",
            hours,
            minutes,
            seconds,
            ms,
        )
    }
}
