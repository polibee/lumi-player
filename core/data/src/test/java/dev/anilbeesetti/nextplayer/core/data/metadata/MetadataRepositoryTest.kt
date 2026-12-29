package dev.anilbeesetti.nextplayer.core.data.metadata

import dev.anilbeesetti.nextplayer.core.data.repository.fake.FakePreferencesRepository
import dev.anilbeesetti.nextplayer.core.model.MetadataProviderConfig
import dev.anilbeesetti.nextplayer.core.model.MetadataProviderType
import dev.anilbeesetti.nextplayer.core.model.MetadataUnauthorizedException
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MetadataRepositoryTest {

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
    fun authInterceptorAttachesBearerTokenOnlyToConfiguredServer() {
        val baseUrl = server.url("/").toString().trimEnd('/')
        val interceptor = MetadataAuthInterceptor(
            serverUrlProvider = { baseUrl },
            tokenProvider = { "my-secret-token" },
        )
        val client = OkHttpClient.Builder().addInterceptor(interceptor).build()

        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        val response = client.newCall(
            Request.Builder().url(server.url("/v1/images/primary/ProviderA/MV-1001")).build(),
        ).execute()
        response.close()

        val recorded = server.takeRequest()
        assertEquals(
            "Bearer my-secret-token",
            recorded.getHeader("Authorization"),
        )
    }

    @Test
    fun authInterceptorMatchesMultipleConfiguredCustomProviders() {
        val baseUrl = server.url("/").toString().trimEnd('/')
        val interceptor = MetadataAuthInterceptor(
            endpointsProvider = {
                listOf(
                    "https://other.example.com" to "other-token",
                    baseUrl to "matched-token",
                )
            },
        )
        val client = OkHttpClient.Builder().addInterceptor(interceptor).build()

        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        val response = client.newCall(
            Request.Builder().url(server.url("/v1/movies/search?q=Inception")).build(),
        ).execute()
        response.close()

        val recorded = server.takeRequest()
        assertEquals(
            "Bearer matched-token",
            recorded.getHeader("Authorization"),
        )
    }

    @Test
    fun authInterceptorDoesNotLeakTokenToDifferentHost() {
        val interceptor = MetadataAuthInterceptor(
            serverUrlProvider = { "https://metadata.example.com" },
            tokenProvider = { "my-secret-token" },
        )
        val client = OkHttpClient.Builder().addInterceptor(interceptor).build()

        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        val response = client.newCall(
            Request.Builder().url(server.url("/other/image.jpg")).build(),
        ).execute()
        response.close()

        val recorded = server.takeRequest()
        assertNull(recorded.getHeader("Authorization"))
    }

    @Test
    fun testConnectionReturnsProvidersWithBearerToken() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefs = FakePreferencesRepository()
        val baseUrl = server.url("/").toString().trimEnd('/')
        val client = OkHttpClient.Builder()
            .addInterceptor(MetadataAuthInterceptor(prefs))
            .build()
        val tmdbClient = TmdbMetadataClient(
            client,
            dispatcher,
        )
        val repository = RemoteMetadataRepository(
            okHttpClient = client,
            preferencesRepository = prefs,
            tmdbClient = tmdbClient,
            ioDispatcher = dispatcher,
        )

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"data":["ProviderA","ProviderB","ProviderC"]}"""),
        )

        val result = repository.testConnection(
            serverUrl = baseUrl,
            token = "top-secret",
        )
        assertTrue(result.isSuccess)
        assertEquals(
            listOf(
                "ProviderA",
                "ProviderB",
                "ProviderC",
            ),
            result.getOrThrow(),
        )

        val recorded = server.takeRequest()
        assertEquals(
            "/v1/providers",
            recorded.path,
        )
        assertEquals(
            "Bearer top-secret",
            recorded.getHeader("Authorization"),
        )
    }

    @Test
    fun testConnectionParsesCategorizedProviderMap() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefs = FakePreferencesRepository()
        val baseUrl = server.url("/").toString().trimEnd('/')
        val client = OkHttpClient.Builder()
            .addInterceptor(MetadataAuthInterceptor(prefs))
            .build()
        val tmdbClient = TmdbMetadataClient(
            client,
            dispatcher,
        )
        val repository = RemoteMetadataRepository(
            okHttpClient = client,
            preferencesRepository = prefs,
            tmdbClient = tmdbClient,
            ioDispatcher = dispatcher,
        )

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "data": {
                        "people_providers": {"CastDB": "https://cast.example.com/"},
                        "movie_providers": {"ProviderA": "https://a.example.com/", "ProviderB": "https://b.example.com/"}
                      }
                    }
                    """.trimIndent(),
                ),
        )

        val result = repository.testConnection(
            serverUrl = baseUrl,
            token = "top-secret",
        )
        assertTrue(result.isSuccess)
        assertEquals(
            setOf(
                "CastDB",
                "ProviderA",
                "ProviderB",
            ),
            result.getOrThrow().toSet(),
        )
    }

    @Test
    fun testConnectionReturnsUnauthorizedOn401() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefs = FakePreferencesRepository()
        val baseUrl = server.url("/").toString().trimEnd('/')
        val client = OkHttpClient.Builder()
            .addInterceptor(MetadataAuthInterceptor(prefs))
            .build()
        val tmdbClient = TmdbMetadataClient(
            client,
            dispatcher,
        )
        val repository = RemoteMetadataRepository(
            okHttpClient = client,
            preferencesRepository = prefs,
            tmdbClient = tmdbClient,
            ioDispatcher = dispatcher,
        )

        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"unauthorized"}"""))

        val result = repository.testConnection(
            serverUrl = baseUrl,
            token = "wrong-token",
        )
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is MetadataUnauthorizedException)
    }

    @Test
    fun searchMoviesAndBuildProxiedImageUrl() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefs = FakePreferencesRepository()
        val baseUrl = server.url("/").toString().trimEnd('/')
        prefs.updateApplicationPreferences {
            it.copy(
                metadataEnabled = true,
                metadataServerUrl = baseUrl,
                metadataToken = "secret-123",
            )
        }
        val client = OkHttpClient.Builder()
            .addInterceptor(MetadataAuthInterceptor(prefs))
            .build()
        val tmdbClient = TmdbMetadataClient(
            client,
            dispatcher,
        )
        val repository = RemoteMetadataRepository(
            okHttpClient = client,
            preferencesRepository = prefs,
            tmdbClient = tmdbClient,
            ioDispatcher = dispatcher,
        )

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "data": [
                        {
                          "id": "MV-1001",
                          "provider": "ProviderA",
                          "number": "MV-1001",
                          "title": "Sample Documentary",
                          "actors": ["Jane Doe"],
                          "thumb_url": "https://cdn.example.com/thumb.jpg",
                          "release_date": "2024-01-15"
                        }
                      ]
                    }
                    """.trimIndent(),
                ),
        )

        val searchResult = repository.searchMovies("MV-1001")
        assertTrue(searchResult.isSuccess)
        val movies = searchResult.getOrThrow()
        assertEquals(
            1,
            movies.size,
        )
        assertEquals(
            "MV-1001",
            movies.first().number,
        )
        assertEquals(
            "ProviderA",
            movies.first().provider,
        )

        val recorded = server.takeRequest()
        assertEquals(
            "Bearer secret-123",
            recorded.getHeader("Authorization"),
        )
        assertTrue(recorded.path!!.startsWith("/v1/movies/search"))

        val imageUrl = repository.buildPrimaryImageUrl(
            provider = "ProviderA",
            id = "MV-1001",
            sourceUrl = "https://cdn.example.com/thumb.jpg",
        )
        assertTrue(imageUrl!!.startsWith("$baseUrl/v1/images/primary/ProviderA/MV-1001"))
        assertTrue(imageUrl.contains("auto=true"))
    }

    @Test
    fun tmdbClientSearchesMoviesWithIncludeAdultFalseAndV3ApiKey() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val baseUrl = server.url("/3").toString().trimEnd('/')
        val tmdbClient = TmdbMetadataClient(
            OkHttpClient(),
            dispatcher,
        )
        val config = MetadataProviderConfig(
            id = "tmdb-1",
            name = "TMDB",
            type = MetadataProviderType.TMDB,
            baseUrl = baseUrl,
            apiKey = "abcdef1234567890abcdef1234567890",
            language = "en-US",
            enabled = true,
        )

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "results": [
                        {
                          "id": 27205,
                          "title": "Inception",
                          "poster_path": "/poster.jpg",
                          "backdrop_path": "/backdrop.jpg",
                          "release_date": "2010-07-16",
                          "vote_average": 8.4
                        }
                      ]
                    }
                    """.trimIndent(),
                ),
        )

        val result = tmdbClient.searchMedia(
            config = config,
            query = "Inception",
            year = 2010,
        )
        assertTrue(result.isSuccess)
        val items = result.getOrThrow()
        assertEquals(
            1,
            items.size,
        )
        assertEquals(
            "Inception",
            items.first().title,
        )
        assertEquals(
            "27205",
            items.first().id,
        )
        assertTrue(items.first().coverUrl.contains("image.tmdb.org"))

        val recorded = server.takeRequest()
        val path = recorded.path.orEmpty()
        assertTrue(path.contains("/search/movie"))
        assertTrue(path.contains("include_adult=false"))
        assertTrue(path.contains("year=2010"))
        assertTrue(path.contains("api_key=abcdef1234567890abcdef1234567890"))
        assertNull(recorded.getHeader("Authorization"))
    }

    @Test
    fun tmdbClientUsesBearerHeaderForV4ReadAccessToken() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val baseUrl = server.url("/3").toString().trimEnd('/')
        val tmdbClient = TmdbMetadataClient(
            OkHttpClient(),
            dispatcher,
        )
        val jwtToken = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ0ZXN0In0.signature"
        val config = MetadataProviderConfig(
            id = "tmdb-2",
            name = "TMDB",
            type = MetadataProviderType.TMDB,
            baseUrl = baseUrl,
            apiKey = jwtToken,
            enabled = true,
        )

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"images":{}}"""))

        val result = tmdbClient.testConnection(config)
        assertTrue(result.isSuccess)
        val recorded = server.takeRequest()
        assertEquals(
            "Bearer $jwtToken",
            recorded.getHeader("Authorization"),
        )
    }

    @Test
    fun extractMediaQueryParsesCleanTitlesAndSkipsCameraRecordings() {
        val inception = MetadataCoverResolver.extractMediaQuery(
            "Inception.2010.1080p.BluRay.x265-GROUP.mkv",
        )
        assertNotNull(inception)
        assertEquals(
            "Inception",
            inception!!.title,
        )
        assertEquals(
            2010,
            inception.year,
        )

        val interstellar = MetadataCoverResolver.extractMediaQuery(
            "/movies/Interstellar (2014) 4K HDR.mp4",
        )
        assertNotNull(interstellar)
        assertEquals(
            "Interstellar",
            interstellar!!.title,
        )
        assertEquals(
            2014,
            interstellar.year,
        )

        // Camera & screen-recording filenames must return null to fall back to local frames.
        assertNull(MetadataCoverResolver.extractMediaQuery("VID_20260101_120000.mp4"))
        assertNull(MetadataCoverResolver.extractMediaQuery("IMG_0012.mov"))
        assertNull(MetadataCoverResolver.extractMediaQuery("Screenrecording_20260101.mp4"))
    }
}
