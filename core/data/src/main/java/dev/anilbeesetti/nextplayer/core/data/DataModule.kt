package dev.anilbeesetti.nextplayer.core.data

import android.content.Context
import dev.anilbeesetti.nextplayer.core.common.di.DiQualifiers
import dev.anilbeesetti.nextplayer.core.data.metadata.MetadataAuthInterceptor
import dev.anilbeesetti.nextplayer.core.data.metadata.MetadataCoverResolver
import dev.anilbeesetti.nextplayer.core.data.metadata.MetadataRepository
import dev.anilbeesetti.nextplayer.core.data.repository.NetworkConnectionRepository
import dev.anilbeesetti.nextplayer.core.data.repository.PreferencesRepository
import dev.anilbeesetti.nextplayer.core.data.subtitle.AiSubtitleCache
import dev.anilbeesetti.nextplayer.core.database.DatabaseModule
import dev.anilbeesetti.nextplayer.core.datastore.di.DataStoreModule
import dev.anilbeesetti.nextplayer.core.media.MediaModule
import dev.anilbeesetti.nextplayer.core.media.network.NetworkConnectionResolver
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineDispatcher
import okhttp3.OkHttpClient
import org.koin.core.annotation.ComponentScan
import org.koin.core.annotation.Module
import org.koin.core.annotation.Named
import org.koin.core.annotation.Single

@Module(includes = [DatabaseModule::class, DataStoreModule::class, MediaModule::class])
@ComponentScan
class DataModule {
    /** Lets `core:media` resolve a playback uri's connection id without depending on `core:data`. */
    @Single
    fun providesNetworkConnectionResolver(
        repository: NetworkConnectionRepository,
    ): NetworkConnectionResolver = NetworkConnectionResolver { id ->
        repository.getConnection(id = id)
    }

    /**
     * Shared OkHttpClient with [MetadataAuthInterceptor] so both Metadata API calls
     * and Coil cover image loads automatically attach `Authorization: Bearer <token>`
     * when targeting the configured Metadata server.
     */
    @Single
    fun providesOkHttpClient(preferencesRepository: PreferencesRepository): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(MetadataAuthInterceptor(preferencesRepository))
            .connectTimeout(
                15,
                TimeUnit.SECONDS,
            )
            .readTimeout(
                20,
                TimeUnit.SECONDS,
            )
            .writeTimeout(
                15,
                TimeUnit.SECONDS,
            )
            .build()

    @Single
    fun providesMetadataCoverResolver(
        context: Context,
        metadataRepository: MetadataRepository,
        preferencesRepository: PreferencesRepository,
        @Named(DiQualifiers.IO_DISPATCHER) ioDispatcher: CoroutineDispatcher,
    ): MetadataCoverResolver = MetadataCoverResolver(
        context = context,
        metadataRepository = metadataRepository,
        preferencesRepository = preferencesRepository,
        ioDispatcher = ioDispatcher,
    )

    @Single
    fun providesAiSubtitleCache(
        context: Context,
        @Named(DiQualifiers.IO_DISPATCHER) ioDispatcher: CoroutineDispatcher,
    ): AiSubtitleCache = AiSubtitleCache(
        context = context,
        ioDispatcher = ioDispatcher,
    )
}
