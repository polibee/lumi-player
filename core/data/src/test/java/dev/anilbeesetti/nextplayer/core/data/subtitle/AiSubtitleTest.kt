package dev.anilbeesetti.nextplayer.core.data.subtitle

import dev.anilbeesetti.nextplayer.core.model.AiSubtitleKind
import dev.anilbeesetti.nextplayer.core.model.SubtitleBilingualMode
import dev.anilbeesetti.nextplayer.core.model.SubtitleCue
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AiSubtitleTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun parseSrtAndVttAndFormatBilingual() {
        val vtt = """
            WEBVTT

            00:00:01.200 --> 00:00:03.500
            Hello world

            00:05.000 --> 00:08.100
            Line one
            Line two
        """.trimIndent()

        val cues = SubtitleParser.parse(vtt)
        assertEquals(
            2,
            cues.size,
        )
        assertEquals(
            1200L,
            cues[0].startMs,
        )
        assertEquals(
            3500L,
            cues[0].endMs,
        )
        assertEquals(
            "Hello world",
            cues[0].text,
        )
        assertEquals(
            5000L,
            cues[1].startMs,
        )
        assertEquals(
            "Line one\nLine two",
            cues[1].text,
        )

        val bilingual = SubtitleParser.formatBilingualSrt(
            cues = cues,
            translations = mapOf(1 to "你好世界"),
            mode = SubtitleBilingualMode.BILINGUAL_TOP_TRANSLATED,
        )
        assertTrue(bilingual.contains("00:00:01,200 --> 00:00:03,500\n你好世界\nHello world"))
        // Missing translation for cue 2 gracefully falls back to original text
        assertTrue(bilingual.contains("Line one\nLine two"))
    }

    @Test
    fun shiftAndMergeStitchesChunksWithOffsets() {
        val chunk1 = listOf(
            SubtitleCue(
                1,
                1000L,
                2000L,
                "First",
            ),
        )
        val chunk2 = listOf(
            SubtitleCue(
                1,
                500L,
                1500L,
                "Second",
            ),
        )

        val merged = SubtitleParser.shiftAndMerge(
            listOf(
                0L to chunk1,
                600_000L to chunk2,
            ),
        )
        assertEquals(
            2,
            merged.size,
        )
        assertEquals(
            1,
            merged[0].index,
        )
        assertEquals(
            2,
            merged[1].index,
        )
        assertEquals(
            600_500L,
            merged[1].startMs,
        )
        assertEquals(
            601_500L,
            merged[1].endMs,
        )
    }

    @Test
    fun parseTranslationJsonHandlesMarkdownFences() {
        val raw = """
            ```json
            {"1": "你好", "2": "再见"}
            ```
        """.trimIndent()
        val map = AiSubtitleTranslator.parseTranslationJson(raw)
        assertEquals(
            "你好",
            map[1],
        )
        assertEquals(
            "再见",
            map[2],
        )
    }

    @Test
    fun translatorSendsBearerTokenAndParsesResponse() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val translator = AiSubtitleTranslator(
            okHttpClient = OkHttpClient(),
            ioDispatcher = dispatcher,
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "choices": [
                        {
                          "message": {
                            "content": "{\"1\":\"早上好\"}"
                          }
                        }
                      ]
                    }
                    """.trimIndent(),
                ),
        )

        val baseUrl = server.url("/v1").toString().trimEnd('/')
        val res = translator.translateCues(
            cues = listOf(
                SubtitleCue(
                    1,
                    0L,
                    2000L,
                    "Good morning",
                ),
            ),
            baseUrl = baseUrl,
            apiKey = "sk-test-key",
            model = "deepseek-chat",
            targetLanguage = "Simplified Chinese",
        )
        assertTrue(res.isSuccess)
        assertEquals(
            "早上好",
            res.getOrThrow()[1],
        )

        val recorded = server.takeRequest()
        assertEquals(
            "/v1/chat/completions",
            recorded.path,
        )
        assertEquals(
            "Bearer sk-test-key",
            recorded.getHeader("Authorization"),
        )
    }

    @Test
    fun whisperAsrClientUploadsWavWithBearerTokenAndParsesSrt() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val client = WhisperAsrClient(
            okHttpClient = OkHttpClient(),
            ioDispatcher = dispatcher,
        )
        val tempWav = Files.createTempFile(
            "asr_test",
            ".wav",
        ).toFile()
        tempWav.writeBytes(ByteArray(64))

        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """
                        1
                        00:00:00,500 --> 00:00:02,000
                        こんにちは
                        """.trimIndent(),
                    ),
            )

            val baseUrl = server.url("/openai/v1").toString().trimEnd('/')
            val res = client.transcribeWavToCues(
                wavFile = tempWav,
                baseUrl = baseUrl,
                apiKey = "gsk-secret",
                model = "whisper-large-v3-turbo",
                language = "ja",
            )
            assertTrue(res.isSuccess)
            val cues = res.getOrThrow()
            assertEquals(
                1,
                cues.size,
            )
            assertEquals(
                "こんにちは",
                cues.first().text,
            )

            val recorded = server.takeRequest()
            assertEquals(
                "/openai/v1/audio/transcriptions",
                recorded.path,
            )
            assertEquals(
                "Bearer gsk-secret",
                recorded.getHeader("Authorization"),
            )
        } finally {
            tempWav.delete()
        }
    }

    @Test
    fun whisperAsrClientRetriesTransientHttpFailureAndSucceeds() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val client = WhisperAsrClient(
            okHttpClient = OkHttpClient(),
            ioDispatcher = dispatcher,
        )
        val tempWav = Files.createTempFile(
            "asr_retry_test",
            ".wav",
        ).toFile()
        tempWav.writeBytes(ByteArray(64))

        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(502)
                    .setBody("error code: 502"),
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """
                        1
                        00:00:00,000 --> 00:00:01,000
                        こんにちは
                        """.trimIndent(),
                    ),
            )

            val res = client.transcribeWavToCues(
                wavFile = tempWav,
                baseUrl = server.url("/v1").toString().trimEnd('/'),
                apiKey = "key",
                model = "whisper-1",
            )
            assertTrue(res.isSuccess)
            assertEquals(
                "こんにちは",
                res.getOrThrow().first().text,
            )
            assertEquals(
                2,
                server.requestCount,
            )
        } finally {
            tempWav.delete()
        }
    }

    @Test
    fun whisperAsrClientDoesNotRetryUnauthorized() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val client = WhisperAsrClient(
            okHttpClient = OkHttpClient(),
            ioDispatcher = dispatcher,
        )
        val tempWav = Files.createTempFile(
            "asr_unauthorized_test",
            ".wav",
        ).toFile()
        tempWav.writeBytes(ByteArray(64))

        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(401)
                    .setBody("not authenticated"),
            )

            val res = client.transcribeWavToCues(
                wavFile = tempWav,
                baseUrl = server.url("/v1").toString().trimEnd('/'),
                apiKey = "bad-key",
                model = "whisper-1",
            )
            assertTrue(res.isFailure)
            assertTrue(res.exceptionOrNull()?.message.orEmpty().contains("Unauthorized (401)"))
            assertEquals(
                1,
                server.requestCount,
            )
        } finally {
            tempWav.delete()
        }
    }

    @Test
    fun whisperAsrClientFallsBackToJsonTextAndSplitsSentences() {
        val cues = WhisperAsrClient.parseTranscriptionResponse(
            body = """{"text": "First sentence. Second sentence!"}""",
            fallbackDurationMs = 15_000L,
        )
        assertEquals(
            2,
            cues.size,
        )
        assertEquals(
            "First sentence.",
            cues[0].text,
        )
        assertEquals(
            "Second sentence!",
            cues[1].text,
        )
        assertEquals(
            0L,
            cues[0].startMs,
        )
        assertEquals(
            15_000L,
            cues[1].endMs,
        )
    }

    @Test
    fun aiSubtitleCachePersistsFindsByVideoAndDeletesSelectedEntries() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val tempDir = Files.createTempDirectory("ai_sub_cache_test").toFile()
        try {
            val cache = AiSubtitleCache.createForTesting(
                tempDir,
                dispatcher,
            )
            cache.put(
                key = "k1",
                srtContent = "1\n00:00:00,000 --> 00:00:01,000\nHello\n",
                videoUri = "content://media/video/1",
                videoTitle = "Movie A",
            )
            cache.put(
                key = "k2",
                srtContent = "1\n00:00:00,000 --> 00:00:01,000\nWorld\n",
                videoUri = "content://media/video/2",
                videoTitle = "Movie B",
            )

            val found = cache.findLatestForVideo("content://media/video/1")
            assertTrue(found != null && found.exists())

            val entries = cache.listEntries()
            assertEquals(
                2,
                entries.size,
            )

            cache.deleteEntries(setOf(entries.first { it.videoTitle == "Movie A" }.id))
            assertEquals(
                1,
                cache.listEntries().size,
            )
            assertEquals(
                null,
                cache.findLatestForVideo("content://media/video/1"),
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun shiftCuesAndStyledBilingualFormattingWorkCorrectly() {
        val cues = listOf(
            SubtitleCue(
                1,
                1000L,
                3000L,
                "Hello",
            ),
        )
        val shiftedForward = SubtitleParser.shiftCues(
            cues,
            500L,
        )
        assertEquals(
            1500L,
            shiftedForward.first().startMs,
        )
        assertEquals(
            3500L,
            shiftedForward.first().endMs,
        )

        val shiftedBack = SubtitleParser.shiftCues(
            cues,
            -2000L,
        )
        assertEquals(
            0L,
            shiftedBack.first().startMs,
        )

        val styled = SubtitleParser.formatBilingualSrt(
            cues = cues,
            translations = mapOf(1 to "你好"),
            mode = SubtitleBilingualMode.BILINGUAL_TOP_TRANSLATED,
            styled = true,
        )
        assertTrue(styled.contains("<font color=\"#FFFFFF\">你好</font>"))
        assertTrue(styled.contains("<font color=\"#BDBDBD\">Hello</font>"))
    }

    @Test
    fun whisperAsrClientParsesVerboseJsonSegments() {
        val verboseJson = """
            {
              "text": "こんにちは。お元気ですか？",
              "segments": [
                { "id": 0, "start": 0.5, "end": 2.25, "text": " こんにちは。" },
                { "id": 1, "start": 2.5, "end": 4.8, "text": " お元気ですか？" }
              ]
            }
        """.trimIndent()
        val cues = WhisperAsrClient.parseTranscriptionResponse(
            body = verboseJson,
            fallbackDurationMs = 10_000L,
        )
        assertEquals(
            2,
            cues.size,
        )
        assertEquals(
            500L,
            cues[0].startMs,
        )
        assertEquals(
            2250L,
            cues[0].endMs,
        )
        assertEquals(
            "こんにちは。",
            cues[0].text,
        )
        assertEquals(
            2500L,
            cues[1].startMs,
        )
        assertEquals(
            4800L,
            cues[1].endMs,
        )
        assertEquals(
            "お元気ですか？",
            cues[1].text,
        )
    }

    @Test
    fun whisperAsrClientFallsBackFromVerboseJsonToJsonOn400() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val client = WhisperAsrClient(
            okHttpClient = OkHttpClient(),
            ioDispatcher = dispatcher,
        )
        val tempWav = Files.createTempFile(
            "asr_fallback",
            ".wav",
        ).toFile()
        tempWav.writeBytes(ByteArray(32_044))

        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(400)
                    .setBody(
                        """{"error":{"message":"response_format must be one of json, text"}}""",
                    ),
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"text":"Hello world."}"""),
            )

            val baseUrl = server.url("/openai/v1").toString().trimEnd('/')
            val res = client.transcribeWavToCues(
                wavFile = tempWav,
                baseUrl = baseUrl,
                apiKey = "gsk-secret",
                model = "whisper-large-v3-turbo",
            )
            assertTrue(res.isSuccess)
            assertEquals(
                "Hello world.",
                res.getOrThrow().first().text,
            )
            assertEquals(
                2,
                server.requestCount,
            )
            val firstBody = server.takeRequest().body.readUtf8()
            val secondBody = server.takeRequest().body.readUtf8()
            assertTrue(firstBody.contains("verbose_json"))
            assertTrue(secondBody.contains("name=\"response_format\""))
            assertTrue(secondBody.contains("\r\n\r\njson\r\n"))
        } finally {
            tempWav.delete()
        }
    }

    @Test
    fun aiSubtitleCacheUsesReadableFileNamesAndAvoidsCollisions() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val tempDir = Files.createTempDirectory("ai_sub_readable").toFile()
        try {
            val cache = AiSubtitleCache.createForTesting(
                cacheDir = tempDir,
                ioDispatcher = dispatcher,
            )
            val asrFile = cache.put(
                key = "key-asr",
                srtContent = "1\n00:00:00,000 --> 00:00:02,000\nHello\n",
                videoUri = "content://media/external/video/10",
                videoTitle = "Big Buck Bunny: 2008.mp4",
                kind = AiSubtitleKind.ASR,
            )
            assertEquals(
                "Big Buck Bunny_ 2008.ai-asr.srt",
                asrFile.name,
            )
            assertEquals(
                asrFile.name,
                cache.get("key-asr")?.name,
            )

            val biFile = cache.put(
                key = "key-bi-1",
                srtContent = "1\n00:00:00,000 --> 00:00:02,000\n你好\n",
                videoUri = "content://media/external/video/10",
                videoTitle = "Big Buck Bunny: 2008.mp4",
                kind = AiSubtitleKind.TRANSLATED,
            )
            assertEquals(
                "Big Buck Bunny_ 2008.ai-bilingual.srt",
                biFile.name,
            )

            val biFile2 = cache.put(
                key = "key-bi-2",
                srtContent = "1\n00:00:00,000 --> 00:00:02,000\nBonjour\n",
                videoUri = "content://media/external/video/10",
                videoTitle = "Big Buck Bunny: 2008.mp4",
                kind = AiSubtitleKind.TRANSLATED,
            )
            assertTrue(biFile2.name.startsWith("Big Buck Bunny_ 2008_"))
            assertTrue(biFile2.name.endsWith(".ai-bilingual.srt"))
            assertEquals(
                biFile2.name,
                cache.get("key-bi-2")?.name,
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
