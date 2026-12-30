package com.meloa.music.di

import android.app.ActivityManager
import android.content.Context
import androidx.annotation.OptIn
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.work.WorkManager
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.meloa.music.BuildConfig
import com.meloa.music.MeloaMusicApplication
import com.meloa.music.data.database.AlbumArtThemeDao
import com.meloa.music.data.database.EngagementDao
import com.meloa.music.data.database.FavoritesDao
import com.meloa.music.data.database.LyricsDao
import com.meloa.music.data.database.LocalPlaylistDao
import com.meloa.music.data.database.ListenBrainzDao
import com.meloa.music.data.database.AudioBookmarkDao
import com.meloa.music.data.database.MIGRATION_1_2
import com.meloa.music.data.database.MIGRATION_2_3
import com.meloa.music.data.database.MIGRATION_3_4
import com.meloa.music.data.database.MIGRATION_4_5
import com.meloa.music.data.database.MIGRATION_5_6
import com.meloa.music.data.database.MIGRATION_6_7
import com.meloa.music.data.database.MIGRATION_7_8
import com.meloa.music.data.database.MusicDao
import com.meloa.music.data.database.OfflineTrackDao
import com.meloa.music.data.database.MeloaMusicDatabase
import com.meloa.music.data.database.PlaybackEventDao
import com.meloa.music.data.database.SearchHistoryDao
import com.meloa.music.data.database.TransitionDao
import com.meloa.music.data.preferences.UserPreferencesRepository
import com.meloa.music.data.preferences.PlaylistPreferencesRepository
import com.meloa.music.data.preferences.EqualizerDataStore
import com.meloa.music.data.preferences.dataStore
import com.meloa.music.data.preferences.equalizerDataStore
import com.meloa.music.data.media.SongMetadataEditor
import com.meloa.music.data.network.deezer.DeezerApiService
import com.meloa.music.data.network.lyrics.LrcLibApiService
import com.meloa.music.data.network.openrouter.OpenRouterApiService
import com.meloa.music.data.repository.ArtistImageRepository
import com.meloa.music.data.repository.AudioBookmarkRepository
import com.meloa.music.data.repository.AudioBookmarkRepositoryImpl
import com.meloa.music.data.repository.CloudSongLyricsSource
import com.meloa.music.data.repository.LyricsRepository
import com.meloa.music.data.repository.LyricsRepositoryImpl
import com.meloa.music.data.repository.MediaStoreSongRepository
import com.meloa.music.data.repository.MusicRepository
import com.meloa.music.data.repository.MusicRepositoryImpl
import com.meloa.music.data.repository.SongRepository
import com.meloa.music.data.repository.TransitionRepository
import com.meloa.music.data.repository.TransitionRepositoryImpl
import com.meloa.music.data.repository.FolderTreeBuilder
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory


@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Singleton
    @Provides
    fun provideApplication(@ApplicationContext app: Context): MeloaMusicApplication {
        return app as MeloaMusicApplication
    }

    @Singleton
    @Provides
    fun provideGson(): com.google.gson.Gson {
        return com.google.gson.Gson()
    }

    @OptIn(UnstableApi::class)
    @Singleton
    @Provides
    fun provideSessionToken(@ApplicationContext context: Context): androidx.media3.session.SessionToken {
        return androidx.media3.session.SessionToken(
            context,
            android.content.ComponentName(context, com.meloa.music.data.service.MusicService::class.java)
        )
    }

    @Provides
    @Singleton
    fun providePreferencesDataStore(
        @ApplicationContext context: Context
    ): DataStore<Preferences> = context.dataStore

    @Provides
    @Singleton
    @EqualizerDataStore
    fun provideEqualizerPreferencesDataStore(
        @ApplicationContext context: Context
    ): DataStore<Preferences> = context.equalizerDataStore

    @Singleton
    @Provides
    fun provideJson(): Json {
        return Json {
            isLenient = true
            ignoreUnknownKeys = true
            coerceInputValues = true
        }
    }

    @Singleton
    @Provides
    @AppScope
    fun provideAppCoroutineScope(dispatchers: DispatcherProvider): CoroutineScope {
        return CoroutineScope(SupervisorJob() + dispatchers.io)
    }

    @Singleton
    @Provides
    fun provideWorkManager(@ApplicationContext context: Context): WorkManager {
        return WorkManager.getInstance(context)
    }

    @Singleton
    @Provides
    fun provideMeloaMusicDatabase(@ApplicationContext context: Context): MeloaMusicDatabase {
        val builder = Room.databaseBuilder(
            context.applicationContext,
            MeloaMusicDatabase::class.java,
            "meloa_database"
        )
            .addCallback(MeloaMusicDatabase.createRuntimeArtifactsCallback())
            .addMigrations(
                MIGRATION_1_2,
                MIGRATION_2_3,
                MIGRATION_3_4,
                MIGRATION_4_5,
                MIGRATION_5_6,
                MIGRATION_6_7,
                MIGRATION_7_8,
            )
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)

        if (BuildConfig.DEBUG) {
            builder.fallbackToDestructiveMigration(dropAllTables = true)
        }

        return builder.build()
    }

    @Singleton
    @Provides
    fun provideAlbumArtThemeDao(database: MeloaMusicDatabase): AlbumArtThemeDao {
        return database.albumArtThemeDao()
    }

    @Singleton
    @Provides
    fun provideSearchHistoryDao(database: MeloaMusicDatabase): SearchHistoryDao {
        return database.searchHistoryDao()
    }

    @Singleton
    @Provides
    fun provideMusicDao(database: MeloaMusicDatabase): MusicDao {
        return database.musicDao()
    }

    @Singleton
    @Provides
    fun provideTransitionDao(database: MeloaMusicDatabase): TransitionDao {
        return database.transitionDao()
    }

    @Singleton
    @Provides
    fun provideEngagementDao(database: MeloaMusicDatabase): EngagementDao {
        return database.engagementDao()
    }

    @Singleton
    @Provides
    fun provideFavoritesDao(database: MeloaMusicDatabase): FavoritesDao {
        return database.favoritesDao()
    }

    @Singleton
    @Provides
    fun provideLyricsDao(database: MeloaMusicDatabase): LyricsDao {
        return database.lyricsDao()
    }

    @Singleton
    @Provides
    fun provideLocalPlaylistDao(database: MeloaMusicDatabase): LocalPlaylistDao {
        return database.localPlaylistDao()
    }

    @Singleton
    @Provides
    fun provideNavidromeDao(database: MeloaMusicDatabase): com.meloa.music.data.database.NavidromeDao {
        return database.navidromeDao()
    }
    
    @Singleton
    @Provides
    fun provideJellyfinDao(database: MeloaMusicDatabase): com.meloa.music.data.database.JellyfinDao {
        return database.jellyfinDao()
    }

    @Singleton
    @Provides
    fun provideListenBrainzDao(database: MeloaMusicDatabase): ListenBrainzDao {
        return database.listenBrainzDao()
    }

    @Singleton
    @Provides
    fun provideAudioBookmarkDao(database: MeloaMusicDatabase): AudioBookmarkDao {
        return database.audioBookmarkDao()
    }

    @Singleton
    @Provides
    fun provideOfflineTrackDao(database: MeloaMusicDatabase): OfflineTrackDao {
        return database.offlineTrackDao()
    }

    @Singleton
    @Provides
    fun providePlaybackEventDao(database: MeloaMusicDatabase): PlaybackEventDao {
        return database.playbackEventDao()
    }

    @Provides
    @Singleton
    fun provideImageLoader(
        @ApplicationContext context: Context,
        okHttpClient: dagger.Lazy<OkHttpClient>,
        localArtworkCoilFetcherFactory: com.meloa.music.data.image.LocalArtworkCoilFetcher.Factory,
        navidromeCoilFetcherFactory: com.meloa.music.data.image.NavidromeCoilFetcher.Factory,
        jellyfinCoilFetcherFactory: com.meloa.music.data.image.JellyfinCoilFetcher.Factory
    ): ImageLoader {
        val activityManager = context.getSystemService(ActivityManager::class.java)
        val isLowRamDevice = activityManager?.isLowRamDevice == true
        val memoryClassMb = activityManager?.memoryClass ?: 256
        val memoryCacheBytes = when {
            isLowRamDevice -> 16 * 1024 * 1024
            memoryClassMb <= 256 -> 28 * 1024 * 1024
            else -> 40 * 1024 * 1024
        }
        val diskCacheBytes = when {
            isLowRamDevice -> 50L * 1024 * 1024
            memoryClassMb <= 256 -> 80L * 1024 * 1024
            else -> 100L * 1024 * 1024
        }
        return ImageLoader.Builder(context)
            .okHttpClient { okHttpClient.get() }
            .fetcherDispatcher(Dispatchers.IO)
            .decoderDispatcher(Dispatchers.Default)
            .allowHardware(true)
            .allowRgb565(true)
            .components {
                add(com.meloa.music.data.image.SharedCloudArtworkStringMapper(context.packageName))
                add(com.meloa.music.data.image.SharedCloudArtworkUriMapper(context.packageName))
                add(localArtworkCoilFetcherFactory)
                add(navidromeCoilFetcherFactory)
                add(jellyfinCoilFetcherFactory)
            }
            .memoryCache {
                MemoryCache.Builder(context)
                    .maxSizeBytes(memoryCacheBytes)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("image_cache"))
                    .maxSizeBytes(diskCacheBytes)
                    .build()
            }
            .respectCacheHeaders(false)
            .build()
    }

    @Provides
    @Singleton
    fun provideLyricsRepository(
        @ApplicationContext context: Context,
        lrcLibApiService: dagger.Lazy<LrcLibApiService>,
        lyricsDao: LyricsDao,
        okHttpClient: dagger.Lazy<OkHttpClient>,
        userPreferencesRepository: UserPreferencesRepository,
        cloudSongLyrics: CloudSongLyricsSource,
        gson: dagger.Lazy<com.google.gson.Gson>
    ): LyricsRepository {
        return LyricsRepositoryImpl(
            context = context,
            lrcLibApiServiceProvider = lrcLibApiService,
            lyricsDao = lyricsDao,
            okHttpClientProvider = okHttpClient,
            userPreferencesRepository = userPreferencesRepository,
            cloudSongLyrics = cloudSongLyrics,
            gsonProvider = gson
        )
    }

    @Provides
    @Singleton
    fun provideSongRepository(
        @ApplicationContext context: Context,
        mediaStoreObserver: com.meloa.music.data.observer.MediaStoreObserver,
        favoritesDao: FavoritesDao,
        userPreferencesRepository: UserPreferencesRepository,
        musicDao: MusicDao,
        database: MeloaMusicDatabase
    ): SongRepository {
        return MediaStoreSongRepository(
            context = context,
            mediaStoreObserver = mediaStoreObserver,
            favoritesDao = favoritesDao,
            userPreferencesRepository = userPreferencesRepository,
            musicDao = musicDao,
            database = database
        )
    }

    @Provides
    @Singleton
    fun provideFolderTreeBuilder(): FolderTreeBuilder {
        return FolderTreeBuilder()
    }

    @Provides
    @Singleton
    fun provideMusicRepository(
        @ApplicationContext context: Context,
        userPreferencesRepository: UserPreferencesRepository,
        playlistPreferencesRepository: PlaylistPreferencesRepository,
        searchHistoryDao: SearchHistoryDao,
        musicDao: MusicDao,
        database: MeloaMusicDatabase,
        lyricsRepository: LyricsRepository,
        songRepository: SongRepository,
        favoritesDao: FavoritesDao,
        artistImageRepository: ArtistImageRepository,
        folderTreeBuilder: FolderTreeBuilder,
        jellyfinRepository: dagger.Lazy<com.meloa.music.data.jellyfin.JellyfinRepository>,
        navidromeAccounts: dagger.Lazy<com.meloa.music.data.navidrome.NavidromeAccounts>
    ): MusicRepository {
        return MusicRepositoryImpl(
            context = context,
            userPreferencesRepository = userPreferencesRepository,
            playlistPreferencesRepository = playlistPreferencesRepository,
            searchHistoryDao = searchHistoryDao,
            musicDao = musicDao,
            database = database,
            lyricsRepository = lyricsRepository,
            songRepository = songRepository,
            favoritesDao = favoritesDao,
            artistImageRepository = artistImageRepository,
            folderTreeBuilder = folderTreeBuilder,
            jellyfinRepositoryProvider = jellyfinRepository::get,
            navidromeAccountsProvider = navidromeAccounts::get
        )

    }

    @Provides
    @Singleton
    fun provideTransitionRepository(
        transitionRepositoryImpl: TransitionRepositoryImpl
    ): TransitionRepository {
        return transitionRepositoryImpl
    }

    @Provides
    @Singleton
    fun provideAudioBookmarkRepository(
        audioBookmarkRepositoryImpl: AudioBookmarkRepositoryImpl
    ): AudioBookmarkRepository {
        return audioBookmarkRepositoryImpl
    }

    @Singleton
    @Provides
    fun provideSongMetadataEditor(
        @ApplicationContext context: Context,
        musicDao: MusicDao,
        userPreferencesRepository: UserPreferencesRepository
    ): SongMetadataEditor {
        return SongMetadataEditor(context, musicDao, userPreferencesRepository)
    }

    /**
     * Provides a singleton OkHttpClient instance with logging and a User-Agent interceptor.
     * Retry logic with backoff is handled in coroutine-based callers.
     */
    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient {
        val loggingInterceptor = HttpLoggingInterceptor().apply {
            level = if (BuildConfig.DEBUG) {
                HttpLoggingInterceptor.Level.HEADERS
            } else {
                HttpLoggingInterceptor.Level.NONE
            }
            redactHeader("Authorization")
            redactHeader("Proxy-Authorization")
            redactHeader("Cookie")
            redactHeader("Set-Cookie")
            redactHeader("X-Emby-Token")
            redactHeader("X-Emby-Authorization")
            redactHeader("X-MediaBrowser-Token")
        }
        
        val connectionPool = okhttp3.ConnectionPool(
            maxIdleConnections = 5,
            keepAliveDuration = 30,
            timeUnit = java.util.concurrent.TimeUnit.SECONDS
        )
        
        return OkHttpClient.Builder()
            .connectionPool(connectionPool)
            .connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .writeTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .addInterceptor { chain ->
                val originalRequest = chain.request()
                val requestWithUserAgent = originalRequest.newBuilder()
                    .header("User-Agent", "Meloa/1.0 (Android; Music Player)")
                    .build()
                chain.proceed(requestWithUserAgent)
            }
            .addInterceptor(loggingInterceptor)
            .build()
    }

    /**
     * Provides an OkHttpClient instance with timeouts for lyrics searches.
     * Includes DNS resolver, modern TLS, connection pool, and connection retry.
     */
    @Provides
    @Singleton
    @FastOkHttpClient
    fun provideFastOkHttpClient(): OkHttpClient {
        val loggingInterceptor = HttpLoggingInterceptor().apply {
            level = if (BuildConfig.DEBUG) {
                HttpLoggingInterceptor.Level.HEADERS
            } else {
                HttpLoggingInterceptor.Level.NONE
            }
            redactHeader("Authorization")
            redactHeader("Proxy-Authorization")
            redactHeader("Cookie")
            redactHeader("Set-Cookie")
            redactHeader("X-Emby-Token")
            redactHeader("X-Emby-Authorization")
            redactHeader("X-MediaBrowser-Token")
        }
        
        val connectionPool = okhttp3.ConnectionPool(
            maxIdleConnections = 5,
            keepAliveDuration = 30,
            timeUnit = java.util.concurrent.TimeUnit.SECONDS
        )
        
        val dns = okhttp3.Dns { hostname ->
            try {
                okhttp3.Dns.SYSTEM.lookup(hostname)
            } catch (e: Exception) {
                java.net.InetAddress.getAllByName(hostname).toList()
            }
        }

        return OkHttpClient.Builder()
            .dns(dns)
            .connectionPool(connectionPool)
            .protocols(listOf(okhttp3.Protocol.HTTP_1_1))
            .connectionSpecs(listOf(
                okhttp3.ConnectionSpec.MODERN_TLS,
                okhttp3.ConnectionSpec.COMPATIBLE_TLS
            ))
            .connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .writeTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .addInterceptor { chain ->
                val originalRequest = chain.request()
                val requestWithHeaders = originalRequest.newBuilder()
                    .header("User-Agent", "Meloa/1.0 (Android; Music Player)")
                    .header("Accept", "application/json")
                    .build()
                chain.proceed(requestWithHeaders)
            }
            .addInterceptor(loggingInterceptor)
            .build()
    }

    /**
     * Provides a singleton Retrofit instance for the LRCLIB API.
     */
    @Provides
    @Singleton
    fun provideRetrofit(
        @FastOkHttpClient okHttpClient: OkHttpClient,
        gson: com.google.gson.Gson
    ): Retrofit {
        return Retrofit.Builder()
            .baseUrl("https://lrclib.net/")
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()
    }

    /**
     * Provides a singleton instance of the LRCLIB API service.
     */
    @Provides
    @Singleton
    fun provideLrcLibApiService(retrofit: Retrofit): LrcLibApiService {
        return retrofit.create(LrcLibApiService::class.java)
    }

    /**
     * Provides a Retrofit instance for the Deezer API.
     */
    @Provides
    @Singleton
    @DeezerRetrofit
    fun provideDeezerRetrofit(
        okHttpClient: OkHttpClient,
        gson: com.google.gson.Gson
    ): Retrofit {
        return Retrofit.Builder()
            .baseUrl("https://api.deezer.com/")
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()
    }

    /**
     * Provides the Deezer API service.
     */
    @Provides
    @Singleton
    fun provideDeezerApiService(@DeezerRetrofit retrofit: Retrofit): DeezerApiService {
        return retrofit.create(DeezerApiService::class.java)
    }

    /**
     * Provides a Retrofit instance for OpenRouter.
     *
     * The key is an optional build-time value, so a build without one still constructs this
     * cleanly: the request is never sent, because `MixRequestRefiner` checks for the key and for
     * a validated connection before it calls in. Own connection pool rather than the shared
     * client, whose eight-second read timeout is tuned for artwork and would cut a slow model
     * reply short. The authorization header is a per-request one instead of an interceptor, so a
     * key can never leak into a request to any other host.
     */
    @Provides
    @Singleton
    @OpenRouterRetrofit
    fun provideOpenRouterRetrofit(): Retrofit {
        val client = OkHttpClient.Builder()
            .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
            .writeTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
        return Retrofit.Builder()
            .baseUrl("https://openrouter.ai/")
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
    }

    /**
     * Provides the OpenRouter API service.
     */
    @Provides
    @Singleton
    fun provideOpenRouterApiService(@OpenRouterRetrofit retrofit: Retrofit): OpenRouterApiService {
        return retrofit.create(OpenRouterApiService::class.java)
    }

    /**
     * Provides the artist image repository.
     */
    @Provides
    @Singleton
    fun provideArtistImageRepository(
        deezerApiService: dagger.Lazy<DeezerApiService>,
        musicDao: MusicDao,
        userPreferencesRepository: UserPreferencesRepository,
        @ApplicationContext context: Context
    ): ArtistImageRepository {
        return ArtistImageRepository(deezerApiService, musicDao, userPreferencesRepository, context)
    }
}
